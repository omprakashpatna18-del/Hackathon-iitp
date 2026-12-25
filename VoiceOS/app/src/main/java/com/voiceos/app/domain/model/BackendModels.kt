package com.voiceos.app.domain.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BackendHealth(
    val status: String = "unknown",
    val device: String = "default",
    @SerialName("adb_connected") val adbConnected: Boolean = false,
    @SerialName("apps_cached") val appsCached: Int = 0,
    @SerialName("awaiting_confirmation") val awaitingConfirmation: Boolean = false,
)

@Serializable
data class CommandReply(
    @SerialName("spoken_text") val spokenText: String = "",
    @SerialName("awaiting_confirmation") val awaitingConfirmation: Boolean = false,
    @SerialName("is_payment") val isPayment: Boolean = false,
    val outcomes: List<String>? = null,
)

@Serializable
data class CommandRequest(
    val utterance: String,
)

@Serializable
data class AgentEvent(
    val type: String,
    val data: JsonObject = JsonObject(emptyMap()),
)

sealed interface AgentServerEvent {
    data class Utterance(val text: String) : AgentServerEvent
    data class Reply(
        val reply: CommandReply,
        val confirmationRequired: Boolean,
    ) : AgentServerEvent
    data class Notification(val notification: BackendNotification) : AgentServerEvent
}

data class BackendNotification(
    val id: String,
    val appPackage: String,
    val redactedSummary: String,
    val receivedAtMillis: Long,
)
