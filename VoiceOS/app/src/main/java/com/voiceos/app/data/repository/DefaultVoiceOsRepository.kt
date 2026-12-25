package com.voiceos.app.data.repository

import com.voiceos.app.data.remote.VoiceOsApiClient
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.repository.NotificationStreamListener
import com.voiceos.app.domain.repository.VoiceOsRepository

class DefaultVoiceOsRepository(
    private val apiClient: VoiceOsApiClient,
) : VoiceOsRepository {
    override suspend fun getHealth(): BackendHealth = apiClient.getHealth()

    override suspend fun sendCommand(utterance: String): CommandReply =
        apiClient.sendCommand(utterance)

    override suspend fun confirmAction(): CommandReply = apiClient.confirmAction()

    override suspend fun cancelAction(): CommandReply = apiClient.cancelAction()

    override fun connectNotifications(listener: NotificationStreamListener): AutoCloseable {
        val socket = apiClient.connectNotifications(
            onConnected = listener::onConnected,
            onNotification = listener::onNotification,
            onError = listener::onError,
        )
        return AutoCloseable { socket.close(1000, "ViewModel cleared") }
    }
}
