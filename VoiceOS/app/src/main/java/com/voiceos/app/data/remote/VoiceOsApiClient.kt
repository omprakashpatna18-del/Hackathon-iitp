package com.voiceos.app.data.remote

import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.AgentEvent
import com.voiceos.app.domain.model.BackendNotification
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.model.CommandRequest
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class VoiceOsApiClient(
    baseUrl: String,
    private val apiToken: String = "",
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    init {
        require(normalizedBaseUrl.startsWith("http://") || normalizedBaseUrl.startsWith("https://")) {
            "Backend URL must use HTTP or HTTPS."
        }
    }

    suspend fun getHealth(): BackendHealth {
        val request = request("/health").get().build()
        return execute(request) { payload -> json.decodeFromString<BackendHealth>(payload) }
    }

    suspend fun sendCommand(utterance: String): CommandReply {
        val body = json.encodeToString(CommandRequest(utterance)).toRequestBody(jsonMediaType)
        val request = request("/command").post(body).build()
        return execute(request) { payload -> json.decodeFromString<CommandReply>(payload) }
    }

    suspend fun confirmAction(): CommandReply = postEmpty("/confirm")

    suspend fun cancelAction(): CommandReply = postEmpty("/cancel")

    fun connectNotifications(
        onConnected: () -> Unit,
        onNotification: (BackendNotification) -> Unit,
        onError: (String) -> Unit,
    ): WebSocket {
        val baseUrl = normalizedBaseUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Backend URL is invalid.")
        val eventUrl = baseUrl.newBuilder()
            .scheme(if (baseUrl.isHttps) "wss" else "ws")
            .addPathSegments("ws/events")
            .apply {
                if (apiToken.isNotBlank()) {
                    addQueryParameter("token", apiToken)
                }
            }
            .build()

        return httpClient.newWebSocket(
            Request.Builder().url(eventUrl).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                    onConnected()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val event = try {
                        json.decodeFromString<AgentEvent>(text)
                    } catch (error: SerializationException) {
                        onError("The backend sent an unreadable event.")
                        return
                    }
                    if (event.type != "notification") return

                    val summary = (event.data["brief"] as? JsonPrimitive)?.contentOrNull
                    val appPackage = (event.data["app"] as? JsonPrimitive)?.contentOrNull
                    if (summary.isNullOrBlank()) {
                        onError("The backend sent a notification without a redacted summary.")
                        return
                    }
                    onNotification(
                        BackendNotification(
                            id = UUID.randomUUID().toString(),
                            appPackage = appPackage.orEmpty(),
                            redactedSummary = summary,
                            receivedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    t: Throwable,
                    response: okhttp3.Response?,
                ) {
                    onError(t.message ?: "Notification stream disconnected.")
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onError("Notification stream disconnected.")
                }
            },
        )
    }

    private suspend fun postEmpty(path: String): CommandReply {
        val request = request(path).post(ByteArray(0).toRequestBody()).build()
        return execute(request) { payload -> json.decodeFromString<CommandReply>(payload) }
    }

    private fun request(path: String): Request.Builder =
        Request.Builder()
            .url("$normalizedBaseUrl$path")
            .header("Accept", "application/json")
            .apply {
                if (apiToken.isNotBlank()) {
                    header("Authorization", "Bearer $apiToken")
                }
            }

    private suspend fun <T> execute(
        request: Request,
        decode: (String) -> T,
    ): T = withContext(Dispatchers.IO) {
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Backend request failed with HTTP ${response.code}.")
            }
            val payload = response.body?.string()
                ?: throw IOException("Backend returned an empty response.")
            try {
                decode(payload)
            } catch (error: SerializationException) {
                throw IOException("Backend returned an invalid response.", error)
            }
        }
    }
}
