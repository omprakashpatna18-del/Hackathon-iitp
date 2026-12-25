package com.voiceos.app.data.repository

import com.voiceos.app.data.remote.VoiceOsApiClient
import com.voiceos.app.domain.repository.ApiTokenStore
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.repository.NotificationStreamListener
import com.voiceos.app.domain.repository.VoiceOsRepository

class DefaultVoiceOsRepository(
    private val apiClient: VoiceOsApiClient,
    private val apiTokenStore: ApiTokenStore,
) : VoiceOsRepository {
    override suspend fun loadApiToken(): String? =
        apiTokenStore.loadToken().also { apiClient.setApiToken(it.orEmpty()) }

    override suspend fun saveApiToken(token: String) {
        apiTokenStore.saveToken(token)
        apiClient.setApiToken(token)
    }

    override suspend fun clearApiToken() {
        apiTokenStore.clearToken()
        apiClient.setApiToken("")
    }

    override suspend fun getHealth(): BackendHealth = apiClient.getHealth()

    override suspend fun sendCommand(utterance: String): CommandReply =
        apiClient.sendCommand(utterance)

    override suspend fun confirmAction(): CommandReply = apiClient.confirmAction()

    override suspend fun cancelAction(): CommandReply = apiClient.cancelAction()

    override fun connectNotifications(listener: NotificationStreamListener): AutoCloseable {
        val socket = apiClient.connectNotifications(
            onConnected = listener::onConnected,
            onEvent = listener::onEvent,
            onError = listener::onError,
        )
        return AutoCloseable { socket.close(1000, "ViewModel cleared") }
    }
}
