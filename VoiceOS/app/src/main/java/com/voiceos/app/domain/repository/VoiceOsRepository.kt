package com.voiceos.app.domain.repository

import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.BackendNotification
import com.voiceos.app.domain.model.CommandReply

interface VoiceOsRepository {
    suspend fun getHealth(): BackendHealth
    suspend fun sendCommand(utterance: String): CommandReply
    suspend fun confirmAction(): CommandReply
    suspend fun cancelAction(): CommandReply
    fun connectNotifications(listener: NotificationStreamListener): AutoCloseable
}

interface NotificationStreamListener {
    fun onConnected()
    fun onNotification(notification: BackendNotification)
    fun onError(message: String)
}
