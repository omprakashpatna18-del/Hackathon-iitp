package com.voiceos.app.data.remote

import com.voiceos.app.BuildConfig
import com.voiceos.app.domain.model.AgentEvent
import com.voiceos.app.domain.model.AgentServerEvent
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.BackendNotification
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.model.CommandRequest
import com.voiceos.app.data.security.PiiSafeDisplay
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class VoiceOsApiClient(
    baseUrl: String,
    apiToken: String = "",
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val baseHttpUrl = normalizedBaseUrl.toHttpUrlOrNull()
        ?: throw IllegalArgumentException("Backend URL is invalid.")
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    private val webSocketClient = httpClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val apiToken = AtomicReference(apiToken)

    init {
        require(baseHttpUrl.scheme == "http" || baseHttpUrl.scheme == "https") {
            "Backend URL must use HTTP or HTTPS."
        }
        require(BuildConfig.DEBUG || baseHttpUrl.isHttps) {
            "Release backend URLs must use HTTPS."
        }
        require(baseHttpUrl.encodedQuery == null && baseHttpUrl.encodedFragment == null) {
            "Backend URL must not contain a query or fragment."
        }
        require(baseHttpUrl.username.isEmpty() && baseHttpUrl.password.isEmpty()) {
            "Backend URL must not contain credentials."
        }
    }

    suspend fun getHealth(): BackendHealth {
        val request = request("/health", includeToken = false).get().build()
        return execute(request) { payload -> json.decodeFromString<BackendHealth>(payload) }
    }

    suspend fun sendCommand(utterance: String): CommandReply {
        val cleanUtterance = utterance.trim()
        if (cleanUtterance.isEmpty() || cleanUtterance.length > MAX_COMMAND_LENGTH) {
            throw IOException("The command is empty or too long.")
        }
        val body = json.encodeToString(CommandRequest(cleanUtterance)).toRequestBody(jsonMediaType)
        val request = request("/command").post(body).build()
        return execute(request) { payload -> json.decodeFromString<CommandReply>(payload) }
    }

    suspend fun confirmAction(): CommandReply = postEmpty("/confirm")

    suspend fun cancelAction(): CommandReply = postEmpty("/cancel")

    fun setApiToken(token: String) {
        apiToken.set(token)
    }

    fun connectNotifications(
        onConnected: () -> Unit,
        onEvent: (AgentServerEvent) -> Unit,
        onError: (String) -> Unit,
    ): WebSocket {
        val eventUrl = baseHttpUrl.newBuilder()
            .addPathSegments("ws/events")
            .build()
        val token = apiToken.get()

        return webSocketClient.newWebSocket(
            Request.Builder()
                .url(eventUrl)
                .apply {
                    if (token.isNotBlank()) {
                        header("Authorization", "Bearer $token")
                    }
                }
                .build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                    onConnected()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.length > MAX_EVENT_LENGTH) {
                        onError("The backend event exceeded the supported size.")
                        webSocket.close(1009, "Backend event too large")
                        return
                    }
                    val parsedEvent = try {
                        parseEvent(text)
                    } catch (error: SerializationException) {
                        onError("The backend sent an unreadable event.")
                        webSocket.close(1003, "Invalid backend event")
                        return
                    }
                    parsedEvent?.let(onEvent)
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    t: Throwable,
                    response: okhttp3.Response?,
                ) {
                    onError("Notification stream disconnected.")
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

    private fun request(path: String, includeToken: Boolean = true): Request.Builder =
        Request.Builder()
            .url(
                baseHttpUrl.newBuilder()
                    .addPathSegments(path.removePrefix("/"))
                    .build(),
            )
            .header("Accept", "application/json")
            .apply {
                val token = apiToken.get()
                if (includeToken && token.isNotBlank()) {
                    header("Authorization", "Bearer $token")
                }
            }

    private suspend fun <T> execute(
        request: Request,
        decode: (String) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        try {
                            if (!response.isSuccessful) {
                                throw IOException("Backend request failed with HTTP ${response.code}.")
                            }
                            val payload = response.body?.string()
                                ?: throw IOException("Backend returned an empty response.")
                            continuation.resume(decode(payload))
                        } catch (error: SerializationException) {
                            continuation.resumeWithException(
                                IOException("Backend returned an invalid response.", error),
                            )
                        } catch (error: IOException) {
                            continuation.resumeWithException(error)
                        }
                    }
                }
            }
        )
    }

    private fun parseEvent(text: String): AgentServerEvent? {
        val event = json.decodeFromString<AgentEvent>(text)
        return when (event.type) {
            "utterance" -> AgentServerEvent.Utterance(
                event.data.stringValue("text")
                    ?: throw SerializationException("Utterance event has no text."),
            )
            "reply", "confirmation_required" -> AgentServerEvent.Reply(
                reply = json.decodeFromJsonElement<CommandReply>(event.data),
                confirmationRequired = event.type == "confirmation_required",
            )
            "notification" -> {
                val summary = event.data.stringValue("brief")
                    ?.takeIf(String::isNotBlank)
                    ?: throw SerializationException("Notification event has no summary.")
                AgentServerEvent.Notification(
                    BackendNotification(
                        id = UUID.randomUUID().toString(),
                        appPackage = event.data.stringValue("app").orEmpty(),
                        redactedSummary = PiiSafeDisplay.notificationSummary(summary),
                        receivedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
            else -> null
        }
    }

    private fun kotlinx.serialization.json.JsonObject.stringValue(key: String): String? =
        (this[key] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull

    private companion object {
        const val MAX_COMMAND_LENGTH = 2_000
        const val MAX_EVENT_LENGTH = 64_000
    }
}
