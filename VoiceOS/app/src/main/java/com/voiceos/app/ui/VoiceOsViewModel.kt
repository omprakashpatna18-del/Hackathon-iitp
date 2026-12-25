package com.voiceos.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.voiceos.app.domain.model.AgentServerEvent
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.BackendNotification
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.model.VoiceLanguage
import com.voiceos.app.domain.repository.NotificationStreamListener
import com.voiceos.app.domain.repository.VoiceOsRepository
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    val speechLanguage: VoiceLanguage = VoiceLanguage.ENGLISH,
    val draftCommand: String = "",
    val voiceReplyPrefix: String? = null,
    val voiceLaunchRequestId: Int = 0,
    val pendingConfirmation: Boolean = false,
    val pendingConfirmationSinceMillis: Long? = null,
    val lastBackendUtterance: String? = null,
    val notifications: List<BackendNotification> = emptyList(),
    val eventStreamState: EventStreamState = EventStreamState.DISCONNECTED,
    val notificationError: String? = null,
    val isRefreshing: Boolean = false,
    val isSubmitting: Boolean = false,
    val hasApiToken: Boolean = false,
    val isApiTokenLoading: Boolean = true,
    val isApiTokenSaving: Boolean = false,
    val apiTokenSaveCompletedCount: Int = 0,
    val apiTokenMessage: String? = null,
    val apiTokenError: String? = null,
    val error: String? = null,
)

class VoiceOsViewModel(
    private val repository: VoiceOsRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(VoiceOsUiState())
    val uiState = _uiState.asStateFlow()
    private var notificationStream: AutoCloseable? = null
    private var notificationGeneration = 0
    private var notificationConnectionId = 0
    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null
    private var stableConnectionJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                val token = repository.loadApiToken()
                _uiState.update { it.copy(hasApiToken = !token.isNullOrBlank()) }
            } catch (error: IOException) {
                _uiState.update {
                    it.copy(apiTokenError = error.message ?: "Stored backend token could not be loaded.")
                }
            } finally {
                _uiState.update { it.copy(isApiTokenLoading = false) }
            }
            refreshHealth()
            connectNotifications()
        }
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

    fun setSpeechLanguage(language: VoiceLanguage) {
        _uiState.update { it.copy(speechLanguage = language) }
    }

    fun onVoiceError(message: String) {
        _uiState.update { it.copy(error = message, voiceState = VoiceInteractionState.IDLE) }
    }

    fun onVoiceNotice(message: String) {
        _uiState.update { it.copy(error = message) }
    }

    fun sendCommand(utterance: String) {
        val trimmedUtterance = utterance.trim()
        when {
            trimmedUtterance.isEmpty() -> Unit
            trimmedUtterance.length > MAX_COMMAND_LENGTH -> {
                _uiState.update { it.copy(error = "Commands must be $MAX_COMMAND_LENGTH characters or fewer.") }
            }
            else -> {
                _uiState.update { it.copy(draftCommand = "", voiceReplyPrefix = null) }
                performAction { repository.sendCommand(trimmedUtterance) }
            }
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
        confirmAction(paymentAcknowledged = false)
    }

    fun confirmAction(paymentAcknowledged: Boolean) {
        val current = _uiState.value
        if (!current.pendingConfirmation) {
            _uiState.update { it.copy(error = "There is no pending action to confirm.") }
            return
        }
        if (current.reply?.isPayment == true && !paymentAcknowledged) {
            _uiState.update { it.copy(error = "Review and acknowledge the payment warning before confirming.") }
            return
        }
        performAction(repository::confirmAction)
    }

    fun cancelAction() {
        if (!_uiState.value.pendingConfirmation) {
            _uiState.update { it.copy(error = "There is no pending action to cancel.") }
            return
        }
        performAction(repository::cancelAction)
    }

    fun saveApiToken(token: String) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty() || cleanToken.length > MAX_API_TOKEN_LENGTH) {
            _uiState.update {
                it.copy(apiTokenError = "Token must contain 1 to $MAX_API_TOKEN_LENGTH characters.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isApiTokenSaving = true, apiTokenError = null, apiTokenMessage = null) }
            try {
                repository.saveApiToken(cleanToken)
                _uiState.update {
                    it.copy(
                        hasApiToken = true,
                        isApiTokenSaving = false,
                        apiTokenSaveCompletedCount = it.apiTokenSaveCompletedCount + 1,
                        apiTokenMessage = "Backend token saved encrypted on this device.",
                    )
                }
                reconnectWithUpdatedToken()
            } catch (error: IOException) {
                _uiState.update {
                    it.copy(
                        isApiTokenSaving = false,
                        apiTokenError = error.message ?: "Backend token could not be saved.",
                    )
                }
            }
        }
    }

    fun clearApiToken() {
        viewModelScope.launch {
            _uiState.update { it.copy(isApiTokenSaving = true, apiTokenError = null, apiTokenMessage = null) }
            try {
                repository.clearApiToken()
                _uiState.update {
                    it.copy(
                        hasApiToken = false,
                        isApiTokenSaving = false,
                        apiTokenMessage = "Backend token removed from this device.",
                    )
                }
                reconnectWithUpdatedToken()
            } catch (error: IOException) {
                _uiState.update {
                    it.copy(
                        isApiTokenSaving = false,
                        apiTokenError = error.message ?: "Backend token could not be removed.",
                    )
                }
            }
        }
    }

    fun connectNotifications() {
        notificationGeneration += 1
        val generation = notificationGeneration
        reconnectJob?.cancel()
        reconnectJob = null
        stableConnectionJob?.cancel()
        stableConnectionJob = null
        reconnectAttempt = 0
        notificationConnectionId += 1
        notificationStream?.close()
        notificationStream = null
        _uiState.update {
            it.copy(
                eventStreamState = EventStreamState.CONNECTING,
                notificationError = null,
            )
        }
        openNotificationStream(generation)
    }

    private fun openNotificationStream(generation: Int) {
        if (generation != notificationGeneration) return
        val connectionId = ++notificationConnectionId
        try {
            val stream = repository.connectNotifications(
                object : NotificationStreamListener {
                    override fun onConnected() {
                        viewModelScope.launch {
                            if (isActiveConnection(generation, connectionId)) {
                                _uiState.update {
                                    it.copy(
                                        eventStreamState = EventStreamState.CONNECTED,
                                        notificationError = null,
                                    )
                                }
                                stableConnectionJob?.cancel()
                                stableConnectionJob = viewModelScope.launch {
                                    delay(CONNECTION_STABLE_MILLIS)
                                    if (isActiveConnection(generation, connectionId)) {
                                        reconnectAttempt = 0
                                    }
                                }
                            }
                        }
                    }

                    override fun onEvent(event: AgentServerEvent) {
                        viewModelScope.launch {
                            if (isActiveConnection(generation, connectionId)) {
                                applyBackendEvent(event)
                            }
                        }
                    }

                    override fun onError(message: String) {
                        viewModelScope.launch {
                            if (isActiveConnection(generation, connectionId)) {
                                handleNotificationFailure(generation, connectionId)
                            }
                        }
                    }
                },
            )
            if (isActiveConnection(generation, connectionId)) {
                notificationStream = stream
            } else {
                stream.close()
            }
        } catch (error: IllegalArgumentException) {
            if (isActiveConnection(generation, connectionId)) {
                notificationConnectionId += 1
            }
            _uiState.update {
                it.copy(
                    eventStreamState = EventStreamState.DISCONNECTED,
                    notificationError = "The notification stream URL is invalid.",
                )
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun clearTransientInput() {
        _uiState.update {
            it.copy(
                draftCommand = "",
                voiceReplyPrefix = null,
                lastBackendUtterance = null,
            )
        }
    }

    override fun onCleared() {
        notificationGeneration += 1
        notificationConnectionId += 1
        reconnectJob?.cancel()
        stableConnectionJob?.cancel()
        notificationStream?.close()
        notificationStream = null
        super.onCleared()
    }

    private fun applyBackendEvent(event: AgentServerEvent) {
        when (event) {
            is AgentServerEvent.Utterance -> {
                _uiState.update { it.copy(lastBackendUtterance = event.text) }
            }
            is AgentServerEvent.Reply -> {
                val isPending = event.confirmationRequired || event.reply.awaitingConfirmation
                _uiState.update { current ->
                    val reply = event.reply.copy(awaitingConfirmation = isPending)
                    val updated = updatePendingConfirmation(
                        current.copy(
                            reply = reply,
                            health = current.health?.copy(awaitingConfirmation = isPending),
                            error = null,
                        ),
                        isPending,
                    )
                    updated
                }
            }
            is AgentServerEvent.Notification -> {
                _uiState.update { state ->
                    state.copy(
                        notifications = (listOf(event.notification) + state.notifications)
                            .take(MAX_NOTIFICATIONS),
                    )
                }
            }
        }
    }

    private fun handleNotificationFailure(
        generation: Int,
        connectionId: Int,
    ) {
        if (!isActiveConnection(generation, connectionId)) return
        notificationConnectionId += 1
        stableConnectionJob?.cancel()
        stableConnectionJob = null
        val failedStream = notificationStream
        notificationStream = null
        failedStream?.close()
        _uiState.update {
            it.copy(
                eventStreamState = EventStreamState.DISCONNECTED,
                notificationError = "Notification stream disconnected. Reconnecting automatically.",
            )
        }
        scheduleReconnect(generation)
    }

    private fun scheduleReconnect(generation: Int) {
        if (generation != notificationGeneration) return
        val delayMillis = reconnectDelayMillis(reconnectAttempt)
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(MAX_RECONNECT_ATTEMPT)
        reconnectJob?.cancel()
        reconnectJob = viewModelScope.launch {
            delay(delayMillis)
            if (generation == notificationGeneration) {
                _uiState.update {
                    it.copy(
                        eventStreamState = EventStreamState.CONNECTING,
                        notificationError = null,
                    )
                }
                openNotificationStream(generation)
            }
        }
    }

    private fun isActiveConnection(generation: Int, connectionId: Int): Boolean =
        generation == notificationGeneration && connectionId == notificationConnectionId

    private fun reconnectWithUpdatedToken() {
        connectNotifications()
        refreshHealth()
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
        const val MAX_COMMAND_LENGTH = 2_000
        const val MAX_API_TOKEN_LENGTH = 4_096
        const val MAX_NOTIFICATIONS = 100
        const val CONNECTION_STABLE_MILLIS = 15_000L
        const val MAX_RECONNECT_ATTEMPT = 5

        fun reconnectDelayMillis(attempt: Int): Long =
            (1_000L shl attempt.coerceIn(0, MAX_RECONNECT_ATTEMPT))
                .coerceAtMost(30_000L)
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
