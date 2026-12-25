package com.voiceos.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.voiceos.app.MainActivity
import com.voiceos.app.Session
import com.voiceos.app.data.AppPreferences
import com.voiceos.app.data.AppState
import com.voiceos.app.data.InsightDto
import com.voiceos.app.data.OrbState
import com.voiceos.app.data.TaskPlanDto
import com.voiceos.app.data.VoiceController
import com.voiceos.app.data.VoiceOsApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class VoiceOsForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "voiceos_bridge_channel"
        private const val NOTIF_ID = 101

        @Volatile
        lateinit var appContext: Context

        @Volatile
        private var deviceWs: WebSocket? = null

        fun sendDeviceJson(json: String) {
            deviceWs?.send(json)
        }

        fun start(context: Context) {
            val intent = Intent(context, VoiceOsForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VoiceOsForegroundService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: AppPreferences
    private lateinit var api: VoiceOsApiClient
    private lateinit var voice: VoiceController
    private val json = Json { ignoreUnknownKeys = true }

    private var eventsWs: WebSocket? = null
    private var lastBatteryLevel = -1
    private var lastBatteryCharging = false
    private var lastSpokenPulseMs = 0L
    private var lastSpokenPulseWord = ""
    private var reconnectDelayMs = 2000L
    @Volatile
    private var isDestroyed = false
    private var batteryReceiver: BroadcastReceiver? = null
    private var calendarObserver: ContentObserver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var telephonyCallback: Any? = null

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        prefs = AppPreferences(this)
        api = VoiceOsApiClient(prefs)
        voice = VoiceController(
            context = this,
            onTranscript = { text -> scope.launch { api.sendCommand(text) } },
            onListeningChanged = { listening ->
                AppState.update { it.copy(orbState = if (listening) OrbState.LISTENING else OrbState.IDLE) }
            },
            onSpeakingChanged = { speaking ->
                AppState.update { it.copy(orbState = if (speaking) OrbState.SPEAKING else OrbState.IDLE) }
            },
            onError = {},
            enableRecognition = false
        )

        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Voice OS is active"))

        connectDeviceWebSocket()
        connectEventsWebSocket()
        registerOsObservers()
        startHeartbeatLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isDestroyed = true
        unregisterOsObservers()
        deviceWs?.close(1000, "Service stopped")
        eventsWs?.close(1000, "Service stopped")
        deviceWs = null
        eventsWs = null
        voice.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun startHeartbeatLoop() {
        scope.launch {
            while (true) {
                delay(15_000L)
                deviceWs?.send("""{"type":"ping"}""")
            }
        }
    }

    private fun connectDeviceWebSocket() {
        deviceWs?.cancel()
        deviceWs = api.openDeviceWebSocket(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectDelayMs = 2000L
                AppState.update { it.copy(remoteWsConnected = true, backendConnected = true, executionMode = "remote_ws") }
                sendDeviceHello(webSocket)
                sendCalendarSync()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch { handleDeviceCommand(webSocket, text) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scheduleDeviceReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scheduleDeviceReconnect()
            }
        })
    }

    private fun scheduleDeviceReconnect() {
        AppState.update { it.copy(remoteWsConnected = false) }
        if (isDestroyed) return
        val wait = reconnectDelayMs
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(30_000L)
        scope.launch {
            delay(wait)
            if (!isDestroyed) connectDeviceWebSocket()
        }
    }

    private fun connectEventsWebSocket() {
        eventsWs?.cancel()
        eventsWs = api.openEventsWebSocket(object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                AppState.update { it.copy(backendConnected = true) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleEventBroadcast(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                AppState.update { it.copy(backendConnected = false) }
                if (!isDestroyed) scope.launch { delay(5000L); if (!isDestroyed) connectEventsWebSocket() }
            }
        })
    }

    private fun sendDeviceHello(ws: WebSocket) {
        // Only enumerate apps with launcher activities. This is sufficient for app
        // launching and avoids the broad QUERY_ALL_PACKAGES permission.
        val pkgs = runCatching {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.distinct()
        }.getOrDefault(emptyList())

        val msg = buildJsonObject {
            put("type", "device_hello")
            put("device_name", Build.MODEL)
            put("android_sdk", Build.VERSION.SDK_INT)
            put("installed_packages", buildJsonArray {
                pkgs.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            })
        }
        ws.send(msg.toString())
    }

    private fun handleEventBroadcast(raw: String) {
        runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            val type = root["type"]?.jsonPrimitive?.content ?: return
            val data = root["data"]?.jsonObject ?: return

            when (type) {
                "device_status" -> {
                    val connected = data["connected"]?.jsonPrimitive?.booleanOrNull ?: false
                    val mode = data["mode"]?.jsonPrimitive?.content ?: "offline"
                    AppState.update { it.copy(remoteWsConnected = connected, executionMode = mode) }
                }
                "utterance" -> {
                    val text = data["text"]?.jsonPrimitive?.content.orEmpty()
                    AppState.update { it.copy(lastUserText = text, orbState = OrbState.THINKING) }
                }
                "reply" -> {
                    val spoken = data["spoken_text"]?.jsonPrimitive?.content.orEmpty()
                    AppState.update {
                        it.copy(
                            lastSpokenText = spoken,
                            awaitingConfirmation = false,
                            orbState = OrbState.IDLE
                        )
                    }
                    voice.speak(spoken, prefs.language)
                }
                "confirmation_required" -> {
                    val spoken = data["spoken_text"]?.jsonPrimitive?.content.orEmpty()
                    val isPay = data["is_payment"]?.jsonPrimitive?.booleanOrNull ?: false
                    AppState.update {
                        it.copy(
                            awaitingConfirmation = true,
                            confirmationPrompt = spoken,
                            isPaymentConfirmation = isPay,
                            lastSpokenText = spoken,
                            orbState = OrbState.CONFIRM_REQUIRED
                        )
                    }
                    Session.vm?.showConfirmation(spoken, isPay)
                    voice.speak(spoken, prefs.language)
                }
                "proactive_insight" -> {
                    val insight = json.decodeFromString<InsightDto>(data.toString())
                    AppState.addOrUpdateInsight(insight)
                    if (insight.urgency == "critical" || insight.urgency == "actionable") {
                        AppState.update { it.copy(lastSpokenText = insight.spoken_brief) }
                        voice.speak(insight.spoken_brief, prefs.language)
                    }
                }
                "auto_action_executed" -> {
                    val summary = data["summary"]?.jsonPrimitive?.content.orEmpty()
                    if (summary.isNotBlank()) {
                        AppState.update { it.copy(lastSpokenText = summary) }
                        voice.speak(summary, prefs.language)
                    }
                }
                "plan_update" -> {
                    val plan = json.decodeFromString<TaskPlanDto>(data.toString())
                    AppState.update { it.copy(activePlan = plan) }
                }
                "status_pulse" -> {
                    val word = data["word"]?.jsonPrimitive?.content ?: "Working"
                    val detail = data["detail"]?.jsonPrimitive?.content.orEmpty()
                    AppState.update { it.copy(statusWord = word, statusDetail = detail) }
                    val now = System.currentTimeMillis()
                    val normalized = word.lowercase()
                    // Only speak important milestone transitions — never spam repetitive 1-word logs.
                    val importantWords = setOf(
                        "paused", "resuming", "stopped", "confirming", "comparing", "failed", "error"
                    )
                    if (
                        normalized in importantWords &&
                        !AppState.snapshot.value.awaitingConfirmation &&
                        normalized != lastSpokenPulseWord &&
                        (now - lastSpokenPulseMs) >= 15_000L
                    ) {
                        lastSpokenPulseMs = now
                        lastSpokenPulseWord = normalized
                        voice.speak(word, prefs.language)
                    } else if (normalized == "done" || normalized == "idle") {
                        lastSpokenPulseWord = ""
                    }
                }
            }
        }
    }

    private suspend fun handleDeviceCommand(ws: WebSocket, raw: String) {
        val cmd = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val type = cmd["type"]?.jsonPrimitive?.content ?: return
        val reqId = cmd["request_id"]?.jsonPrimitive?.content.orEmpty()
        if (type == "pong") return

        val a11y = VoiceOsAccessibilityService.instance
        if (type == "get_screen") {
            val includeShot = cmd["include_screenshot"]?.jsonPrimitive?.booleanOrNull ?: true
            val state = if (a11y != null) {
                a11y.captureScreenState(reqId, includeShot)
            } else {
                buildJsonObject {
                    put("type", "screen_state")
                    put("request_id", reqId)
                    put("package", "")
                    put("is_secure", false)
                    put("ui_tree", buildJsonArray {})
                }
            }
            ws.send(state.toString())
            return
        }

        val (ok, err) = when (type) {
            "tap" -> a11y?.performTap(
                cmd["x"]?.jsonPrimitive?.intOrNull,
                cmd["y"]?.jsonPrimitive?.intOrNull,
                cmd["node_id"]?.jsonPrimitive?.content
            ) ?: (false to "AccessibilityService not enabled")
            "swipe" -> a11y?.performSwipe(
                cmd["x1"]?.jsonPrimitive?.intOrNull ?: 500,
                cmd["y1"]?.jsonPrimitive?.intOrNull ?: 1500,
                cmd["x2"]?.jsonPrimitive?.intOrNull ?: 500,
                cmd["y2"]?.jsonPrimitive?.intOrNull ?: 500,
                (cmd["duration_ms"]?.jsonPrimitive?.intOrNull ?: 350).toLong()
            ) ?: (false to "AccessibilityService not enabled")
            "input_text" -> a11y?.performInputText(
                cmd["text"]?.jsonPrimitive?.content.orEmpty(),
                cmd["node_id"]?.jsonPrimitive?.content
            ) ?: (false to "AccessibilityService not enabled")
            "launch_app" -> a11y?.launchApp(cmd["package"]?.jsonPrimitive?.content.orEmpty())
                ?: (false to "AccessibilityService not enabled")
            "open_uri" -> a11y?.openUri(
                cmd["uri"]?.jsonPrimitive?.content.orEmpty(),
                cmd["package"]?.jsonPrimitive?.content
            ) ?: (false to "AccessibilityService not enabled")
            "global_action" -> a11y?.runGlobal(cmd["name"]?.jsonPrimitive?.content.orEmpty())
                ?: (false to "AccessibilityService not enabled")
            "reply_notification" -> VoiceOsNotificationListener.sendInlineReply(
                cmd["notification_key"]?.jsonPrimitive?.content.orEmpty(),
                cmd["text"]?.jsonPrimitive?.content.orEmpty()
            )
            "sync_calendar" -> {
                sendCalendarSync()
                true to null
            }
            "answer_call" -> handleAnswerCall()
            "reject_call" -> handleRejectCall()
            "stop_alarm" -> handleAlarmAction(AlarmClock.ACTION_DISMISS_ALARM, cmd["label"]?.jsonPrimitive?.content.orEmpty())
            "snooze_alarm" -> handleAlarmAction(
                AlarmClock.ACTION_SNOOZE_ALARM,
                cmd["label"]?.jsonPrimitive?.content.orEmpty(),
                cmd["minutes"]?.jsonPrimitive?.intOrNull ?: 10
            )
            "set_system_setting" -> handleSystemSetting(
                cmd["setting"]?.jsonPrimitive?.content.orEmpty(),
                cmd["value"]?.jsonPrimitive?.content.orEmpty()
            )
            "request_user_input" -> {
                val msg = cmd["message"]?.jsonPrimitive?.content.orEmpty()
                AppState.update {
                    it.copy(
                        awaitingConfirmation = true,
                        isPaymentConfirmation = true,
                        confirmationPrompt = msg,
                        lastSpokenText = msg,
                        orbState = OrbState.CONFIRM_REQUIRED
                    )
                }
                Session.vm?.showConfirmation(msg, true)
                voice.speak(msg, prefs.language)
                true to null
            }
            else -> false to "Unsupported command: $type"
        }

        val reply = buildJsonObject {
            put("type", "action_result")
            put("request_id", reqId)
            put("ok", ok)
            if (err != null) put("error", err)
        }
        ws.send(reply.toString())
    }

    @SuppressLint("MissingPermission")
    private fun handleAnswerCall(): Pair<Boolean, String?> = runCatching {
        voice.stopSpeaking()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            return false to "ANSWER_PHONE_CALLS permission missing"
        }
        val telecom = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        telecom.acceptRingingCall()
        true to null
    }.getOrElse { false to (it.message ?: "acceptRingingCall failed") }

    @SuppressLint("MissingPermission")
    private fun handleRejectCall(): Pair<Boolean, String?> = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false to "Requires Android 9+"
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            return false to "ANSWER_PHONE_CALLS permission missing"
        }
        val telecom = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        telecom.endCall()
        true to null
    }.getOrElse { false to (it.message ?: "endCall failed") }

    private fun handleAlarmAction(action: String, label: String, minutes: Int = 10): Pair<Boolean, String?> = runCatching {
        val intent = Intent(action).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_ALL)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            if (action == AlarmClock.ACTION_SNOOZE_ALARM) {
                putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, minutes.coerceIn(1, 60))
            }
        }
        startActivity(intent)
        true to null
    }.getOrElse { false to (it.message ?: "Alarm action failed") }

    private fun handleSystemSetting(setting: String, value: String): Pair<Boolean, String?> = runCatching {
        when (setting.lowercase()) {
            "flashlight" -> {
                val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val camId = cm.cameraIdList.firstOrNull() ?: return false to "No flashlight"
                cm.setTorchMode(camId, value.equals("on", true) || value.equals("true", true))
                true to null
            }
            "volume" -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = value.toIntOrNull()?.coerceIn(0, max) ?: (max / 2)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                true to null
            }
            "dnd" -> {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (!nm.isNotificationPolicyAccessGranted) {
                    return false to "Do Not Disturb access not granted"
                }
                val enable = value.equals("on", true) || value.equals("true", true)
                nm.setInterruptionFilter(
                    if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    else NotificationManager.INTERRUPTION_FILTER_ALL
                )
                true to null
            }
            "brightness" -> {
                if (!Settings.System.canWrite(this)) {
                    return false to "Modify system settings permission missing"
                }
                val level = value.toIntOrNull()?.coerceIn(0, 255) ?: 128
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, level)
                true to null
            }
            else -> false to "Unsupported setting: $setting"
        }
    }.getOrElse { false to (it.message ?: "Setting update failed") }

    private fun registerOsObservers() {
        // 1. Battery receiver
        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                intent ?: return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val pct = if (scale > 0) (level * 100) / scale else level
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL

                AppState.update { it.copy(batteryLevel = pct, batteryCharging = charging) }

                val changedEnough = lastBatteryLevel == -1 ||
                    kotlin.math.abs(pct - lastBatteryLevel) >= 5 ||
                    (pct <= 15 && lastBatteryLevel > 15) ||
                    (pct >= 100 && lastBatteryLevel < 100) ||
                    charging != lastBatteryCharging
                if (changedEnough) {
                    lastBatteryLevel = pct
                    lastBatteryCharging = charging
                    val evt = buildJsonObject {
                        put("type", "os_event")
                        put("event_type", "battery")
                        put("source", "android.os.battery")
                        put("timestamp", System.currentTimeMillis() / 1000.0)
                        put("metadata", buildJsonObject {
                            put("level", pct)
                            put("charging", charging)
                        })
                    }
                    sendDeviceJson(evt.toString())
                }
            }
        }
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        // 2. Network callback
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network)
                val transport = when {
                    caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
                    caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "cellular"
                    else -> "other"
                }
                AppState.update { it.copy(networkStatus = transport) }
                sendNetworkEvent(true, transport)
            }

            override fun onLost(network: Network) {
                AppState.update { it.copy(networkStatus = "offline") }
                sendNetworkEvent(false, "none")
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(networkCallback!!) }

        // 3. Calendar ContentObserver
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            calendarObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = sendCalendarSync()
            }
            contentResolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, calendarObserver!!)
        }

        // 4. Call state listener (API 31+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        ) {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    val label = when (state) {
                        TelephonyManager.CALL_STATE_RINGING -> "ringing"
                        TelephonyManager.CALL_STATE_OFFHOOK -> "offhook"
                        else -> "idle"
                    }
                    val evt = buildJsonObject {
                        put("type", "os_event")
                        put("event_type", "call_state")
                        put("source", "telephony")
                        put("timestamp", System.currentTimeMillis() / 1000.0)
                        put("metadata", buildJsonObject { put("state", label) })
                    }
                    sendDeviceJson(evt.toString())
                }
            }
            telephonyCallback = cb
            runCatching { tm.registerTelephonyCallback(mainExecutor, cb) }
        }
    }

    private fun sendNetworkEvent(connected: Boolean, transport: String) {
        val evt = buildJsonObject {
            put("type", "os_event")
            put("event_type", "network")
            put("source", "connectivity")
            put("timestamp", System.currentTimeMillis() / 1000.0)
            put("metadata", buildJsonObject {
                put("connected", connected)
                put("transport", transport)
            })
        }
        sendDeviceJson(evt.toString())
    }

    private fun sendCalendarSync() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return
        scope.launch {
            runCatching {
                val nowMs = System.currentTimeMillis()
                val endMs = nowMs + 24 * 60 * 60 * 1000L
                val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                    .appendPath(nowMs.toString())
                    .appendPath(endMs.toString())
                    .build()
                val projection = arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.EVENT_LOCATION
                )
                val items = mutableListOf<JsonObject>()
                contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                    while (c.moveToNext() && items.size < 20) {
                        items.add(buildJsonObject {
                            put("event_id", c.getString(0).orEmpty())
                            put("title", c.getString(1).orEmpty())
                            put("start_ts", c.getLong(2) / 1000.0)
                            put("end_ts", c.getLong(3) / 1000.0)
                            put("location", c.getString(4).orEmpty())
                        })
                    }
                }
                val evt = buildJsonObject {
                    put("type", "os_event")
                    put("event_type", "calendar_sync")
                    put("source", "com.google.android.calendar")
                    put("timestamp", nowMs / 1000.0)
                    put("metadata", buildJsonObject {
                        put("events", buildJsonArray { items.forEach { add(it) } })
                    })
                }
                sendDeviceJson(evt.toString())
            }
        }
    }

    private fun unregisterOsObservers() {
        batteryReceiver?.let { runCatching { unregisterReceiver(it) } }
        calendarObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        networkCallback?.let {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            runCatching { cm.unregisterNetworkCallback(it) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && telephonyCallback is TelephonyCallback) {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            runCatching { tm.unregisterTelephonyCallback(telephonyCallback as TelephonyCallback) }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Phone OS Voice Bridge",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Phone OS Voice")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}
