package com.voiceos.app.data.remote

import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.model.CommandRequest
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class VoiceOsApiClient(
    baseUrl: String,
    private val apiToken: String = "",
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val httpClient = OkHttpClient()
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
