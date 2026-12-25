package com.voiceos.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.repository.VoiceOsRepository
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VoiceOsUiState(
    val health: BackendHealth? = null,
    val reply: CommandReply? = null,
    val isRefreshing: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: String? = null,
)

class VoiceOsViewModel(
    private val repository: VoiceOsRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(VoiceOsUiState())
    val uiState = _uiState.asStateFlow()

    init {
        refreshHealth()
    }

    fun refreshHealth() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, error = null) }
            try {
                val health = repository.getHealth()
                _uiState.update { it.copy(health = health, isRefreshing = false) }
            } catch (error: IOException) {
                requestFailed(error)
            }
        }
    }

    fun sendCommand(utterance: String) {
        val trimmedUtterance = utterance.trim()
        if (trimmedUtterance.isNotEmpty()) {
            performAction { repository.sendCommand(trimmedUtterance) }
        }
    }

    fun confirmAction() {
        performAction(repository::confirmAction)
    }

    fun cancelAction() {
        performAction(repository::cancelAction)
    }

    fun showError(message: String) {
        _uiState.update { it.copy(error = message) }
    }

    private fun performAction(action: suspend () -> CommandReply) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, error = null) }
            try {
                val reply = action()
                _uiState.update { current ->
                    current.copy(
                        reply = reply,
                        isSubmitting = false,
                        health = current.health?.copy(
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
                error = error.message ?: "The backend request failed.",
            )
        }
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
