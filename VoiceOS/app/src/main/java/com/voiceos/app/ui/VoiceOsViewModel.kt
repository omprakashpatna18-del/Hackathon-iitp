package com.voiceos.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.BackendNotification
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.repository.NotificationStreamListener
import com.voiceos.app.domain.repository.VoiceOsRepository
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class VoiceInteractionState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
}

enum class EventStreamState {
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
}

data class VoiceOsUiState(
    val health: BackendHealth? = null,
    val reply: CommandReply? = null,
    val replySequence: Int = 0,
    val voiceState: VoiceInteractionState = VoiceInteractionState.IDLE,
    val draftCommand: String = "",
    val voiceReplyPrefix: String? = null,
    val voiceLaunchRequestId: Int = 0,
    val pendingConfirmation: Boolean = false,
    val pendingConfirmationSinceMillis: Long? = null,
    val notifications: List<BackendNotification> = emptyList(),
    val eventStreamState: EventStreamState = EventStreamState.DISCONNECTED,
    val notificationError: String? = null,
    val isRefreshing: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: String? = null,
)

class VoiceOsViewModel(
    private val repository: VoiceOsRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(VoiceOsUiState())
    val uiState = _uiState.asStateFlow()
    private var notificationStream: AutoCloseable? = null
    private var notificationGeneration = 0

    init {
        refreshHealth()
        connectNotifications()
    }

    fun refreshHealth() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, error = null) }
            try {
                val health = repository.getHealth()
                _uiState.update { current ->
                    updatePendingConfirmation(
                        current.copy(health = health, isRefreshing = false),
                        health.awaitingConfirmation,
                    )
                }
            } catch (error: IOException) {
                requestFailed(error)
            }
        }
    }

    fun updateDraftCommand(command: String) {
        _uiState.update { it.copy(draftCommand = command) }
    }

    fun setVoiceState(voiceState: VoiceInteractionState) {
        _uiState.update { it.copy(voiceState = voiceState) }
    }

    fun onVoiceError(message: String) {
        _uiState.update { it.copy(error = message, voiceState = VoiceInteractionState.IDLE) }
    }

    fun sendCommand(utterance: String) {
        val trimmedUtterance = utterance.trim()
        if (trimmedUtterance.isNotEmpty()) {
            _uiState.update { it.copy(draftCommand = "", voiceReplyPrefix = null) }
            performAction { repository.sendCommand(trimmedUtterance) }
        }
    }

    fun sendRecognizedCommand(utterance: String) {
        val prefix = _uiState.value.voiceReplyPrefix
        val fullCommand = listOfNotNull(prefix, utterance.trim().takeIf(String::isNotEmpty))
            .joinToString(separator = " ")
        _uiState.update { it.copy(draftCommand = "", voiceReplyPrefix = null) }
        sendCommand(fullCommand)
    }

    fun requestVoiceReply(appName: String) {
        val prefix = "Reply to the latest notification from $appName:"
        _uiState.update {
            it.copy(
                draftCommand = prefix,
                voiceReplyPrefix = prefix,
                voiceLaunchRequestId = it.voiceLaunchRequestId + 1,
            )
        }
    }

    fun confirmAction() {
        performAction(repository::confirmAction)
    }

    fun cancelAction() {
        performAction(repository::cancelAction)
    }

    fun connectNotifications() {
        notificationGeneration += 1
        val generation = notificationGeneration
        notificationStream?.close()
        notificationStream = null
        _uiState.update {
            it.copy(
                eventStreamState = EventStreamState.CONNECTING,
                notificationError = null,
            )
        }

        try {
            notificationStream = repository.connectNotifications(
                object : NotificationStreamListener {
                    override fun onConnected() {
                        if (generation == notificationGeneration) {
                            _uiState.update {
                                it.copy(
                                    eventStreamState = EventStreamState.CONNECTED,
                                    notificationError = null,
                                )
                            }
                        }
                    }

                    override fun onNotification(notification: BackendNotification) {
                        if (generation == notificationGeneration) {
                            _uiState.update { state ->
                                state.copy(
                                    notifications = (listOf(notification) + state.notifications)
                                        .take(MAX_NOTIFICATIONS),
                                )
                            }
                        }
                    }

                    override fun onError(message: String) {
                        if (generation == notificationGeneration) {
                            _uiState.update {
                                it.copy(
                                    eventStreamState = EventStreamState.DISCONNECTED,
                                    notificationError = message,
                                )
                            }
                        }
                    }
                },
            )
        } catch (error: IllegalArgumentException) {
            _uiState.update {
                it.copy(
                    eventStreamState = EventStreamState.DISCONNECTED,
                    notificationError = error.message ?: "Notification stream URL is invalid.",
                )
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    override fun onCleared() {
        notificationGeneration += 1
        notificationStream?.close()
        notificationStream = null
        super.onCleared()
    }

    private fun performAction(action: suspend () -> CommandReply) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    error = null,
                    voiceState = VoiceInteractionState.THINKING,
                )
            }
            try {
                val reply = action()
                _uiState.update { current ->
                    val updated = updatePendingConfirmation(
                        current.copy(
                            reply = reply,
                            replySequence = current.replySequence + 1,
                            isSubmitting = false,
                            voiceState = if (reply.spokenText.isBlank()) {
                                VoiceInteractionState.IDLE
                            } else {
                                VoiceInteractionState.THINKING
                            },
                        ),
                        reply.awaitingConfirmation,
                    )
                    updated.copy(
                        health = updated.health?.copy(
                            awaitingConfirmation = reply.awaitingConfirmation,
                        ),
                    )
                }
                refreshHealth()
            } catch (error: IOException) {
                requestFailed(error)
            }
        }
    }

    private fun requestFailed(error: IOException) {
        _uiState.update {
            it.copy(
                isRefreshing = false,
                isSubmitting = false,
                voiceState = VoiceInteractionState.IDLE,
                error = error.message ?: "The backend request failed.",
            )
        }
    }

    private fun updatePendingConfirmation(
        state: VoiceOsUiState,
        isPending: Boolean,
    ): VoiceOsUiState = when {
        isPending && !state.pendingConfirmation -> state.copy(
            pendingConfirmation = true,
            pendingConfirmationSinceMillis = System.currentTimeMillis(),
        )
        !isPending -> state.copy(
            pendingConfirmation = false,
            pendingConfirmationSinceMillis = null,
        )
        else -> state.copy(pendingConfirmation = true)
    }

    private companion object {
        const val MAX_NOTIFICATIONS = 100
    }
}

class VoiceOsViewModelFactory(
    private val repository: VoiceOsRepository,
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass == VoiceOsViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return VoiceOsViewModel(repository) as T
        }
        throw IllegalArgumentException("Unsupported ViewModel type: ${modelClass.name}")
    }
}
