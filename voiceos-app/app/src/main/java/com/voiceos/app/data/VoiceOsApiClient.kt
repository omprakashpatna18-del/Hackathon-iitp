package com.voiceos.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

class VoiceOsApiClient(private val prefs: AppPreferences) {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private fun baseUrl(): String = prefs.backendUrl.trimEnd('/')

    private fun wsBaseUrl(): String = baseUrl()
        .replaceFirst("https://", "wss://")
        .replaceFirst("http://", "ws://")

    private fun Request.Builder.withAuth(): Request.Builder = apply {
        val tok = prefs.authToken
        if (tok.isNotBlank()) addHeader("Authorization", "Bearer $tok")
    }

    private fun withTokenQuery(url: String): String {
        val tok = prefs.authToken
        return if (tok.isNotBlank()) "$url?token=$tok" else url
    }

    suspend fun health(): Result<HealthResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/health").withAuth().get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<HealthResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun sendCommand(utterance: String): Result<CommandResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val body = json.encodeToString(CommandRequest(utterance)).toRequestBody(jsonMedia)
            val req = Request.Builder().url("${baseUrl()}/command").withAuth().post(body).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<CommandResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun confirmAction(): Result<CommandResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/confirm").withAuth().post("".toRequestBody(null)).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<CommandResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun cancelAction(): Result<CommandResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/cancel").withAuth().post("".toRequestBody(null)).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<CommandResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun getInsights(): Result<List<InsightDto>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/insights?limit=30").withAuth().get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<InsightsResponse>(resp.body?.string().orEmpty()).insights
            }
        }
    }

    suspend fun approveInsight(id: String): Result<ApproveResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/insights/$id/approve").withAuth().post("".toRequestBody(null)).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<ApproveResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun dismissInsight(id: String): Result<ApproveResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/insights/$id/dismiss").withAuth().post("".toRequestBody(null)).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<ApproveResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun getContext(): Result<ContextResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/context").withAuth().get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<ContextResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun savePreferences(map: Map<String, String>): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = json.encodeToString(PreferencesRequest(map)).toRequestBody(jsonMedia)
            val req = Request.Builder().url("${baseUrl()}/preferences").withAuth().put(body).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
            }
        }
    }

    suspend fun getMemory(): Result<MemoryResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/memory?pairs=5").withAuth().get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                json.decodeFromString<MemoryResponse>(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun clearMemory(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl()}/memory").withAuth().delete().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
            }
        }
    }

    fun openDeviceWebSocket(listener: WebSocketListener): WebSocket {
        val url = withTokenQuery("${wsBaseUrl()}/ws/device")
        return httpClient.newWebSocket(Request.Builder().url(url).build(), listener)
    }

    fun openEventsWebSocket(listener: WebSocketListener): WebSocket {
        val url = withTokenQuery("${wsBaseUrl()}/ws/events")
        return httpClient.newWebSocket(Request.Builder().url(url).build(), listener)
    }
}
