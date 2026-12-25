package com.voiceos.app.ui.security

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.voiceos.app.domain.model.VaultCredential
import com.voiceos.app.domain.repository.CredentialVaultRepository
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CredentialVaultUiState(
    val credentials: List<VaultCredential> = emptyList(),
    val revealedSecrets: Map<String, String> = emptyMap(),
    val secureStorageAvailable: Boolean? = null,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val revealingId: String? = null,
    val saveCompletedCount: Int = 0,
    val message: String? = null,
    val error: String? = null,
)

class CredentialVaultViewModel(
    private val repository: CredentialVaultRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(CredentialVaultUiState())
    val uiState = _uiState.asStateFlow()
    private var revealGeneration = 0

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val available = repository.isAvailable()
                val credentials = repository.listCredentials()
                _uiState.update {
                    it.copy(
                        credentials = credentials,
                        secureStorageAvailable = available,
                        isLoading = false,
                    )
                }
            } catch (error: IOException) {
                _uiState.update {
                    it.copy(
                        secureStorageAvailable = false,
                        isLoading = false,
                        error = error.message ?: "Secure storage is unavailable.",
                    )
                }
            }
        }
    }

    fun saveCredential(label: String, secret: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            try {
                repository.saveCredential(label, secret)
                val credentials = repository.listCredentials()
                _uiState.update {
                    it.copy(
                        credentials = credentials,
                        secureStorageAvailable = true,
                        isSaving = false,
                        saveCompletedCount = it.saveCompletedCount + 1,
                        message = "Credential saved to encrypted local storage.",
                    )
                }
            } catch (error: IOException) {
                _uiState.update {
                    it.copy(
                        secureStorageAvailable = false,
                        isSaving = false,
                        error = error.message ?: "Secure storage could not save the credential.",
                    )
                }
            }
        }
    }

    fun toggleSecretVisibility(id: String) {
        if (_uiState.value.revealedSecrets.containsKey(id)) {
            revealGeneration += 1
            _uiState.update {
                it.copy(revealedSecrets = it.revealedSecrets - id, error = null)
            }
            return
        }

        revealGeneration += 1
        val requestGeneration = revealGeneration
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    revealedSecrets = emptyMap(),
                    revealingId = id,
                    error = null,
                )
            }
            try {
                val secret = repository.readSecret(id)
                _uiState.update {
                    if (requestGeneration == revealGeneration) {
                        it.copy(
                            revealedSecrets = it.revealedSecrets + (id to secret),
                            revealingId = null,
                        )
                    } else {
                        it.copy(revealingId = null)
                    }
                }
            } catch (error: IOException) {
                if (requestGeneration == revealGeneration) {
                    _uiState.update {
                        it.copy(
                            secureStorageAvailable = false,
                            revealingId = null,
                            error = error.message ?: "Credential could not be decrypted.",
                        )
                    }
                }
            }
        }
    }

    fun deleteCredential(id: String) {
        revealGeneration += 1
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    error = null,
                    message = null,
                    revealingId = null,
                    revealedSecrets = it.revealedSecrets - id,
                )
            }
            try {
                repository.deleteCredential(id)
                _uiState.update {
                    it.copy(
                        credentials = it.credentials.filterNot { credential -> credential.id == id },
                        revealedSecrets = it.revealedSecrets - id,
                        revealingId = null,
                        message = "Credential removed from local storage.",
                    )
                }
            } catch (error: IOException) {
                _uiState.update {
                    it.copy(error = error.message ?: "Credential could not be removed.")
                }
            }
        }
    }

    fun hideRevealedSecrets() {
        revealGeneration += 1
        _uiState.update { it.copy(revealedSecrets = emptyMap()) }
    }

}

class CredentialVaultViewModelFactory(
    private val repository: CredentialVaultRepository,
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass == CredentialVaultViewModel::class.java) {
            @Suppress("UNCHECKED_CAST")
            return CredentialVaultViewModel(repository) as T
        }
        throw IllegalArgumentException("Unsupported ViewModel type: ${modelClass.name}")
    }
}
