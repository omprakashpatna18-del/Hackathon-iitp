package com.voiceos.app.domain.repository

import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.AgentServerEvent
import com.voiceos.app.domain.model.CommandReply

interface VoiceOsRepository {
    suspend fun loadApiToken(): String?
    suspend fun saveApiToken(token: String)
    suspend fun clearApiToken()
    suspend fun getHealth(): BackendHealth
    suspend fun sendCommand(utterance: String): CommandReply
    suspend fun confirmAction(): CommandReply
    suspend fun cancelAction(): CommandReply
    fun connectNotifications(listener: NotificationStreamListener): AutoCloseable
}

interface NotificationStreamListener {
    fun onConnected()
    fun onEvent(event: AgentServerEvent)
    fun onError(message: String)
}
