package com.voiceos.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.voiceos.app.Session
import com.voiceos.app.data.AppPreferences
import com.voiceos.app.data.AppState
import com.voiceos.app.data.OrbState
import com.voiceos.app.data.VoiceController
import com.voiceos.app.data.VoiceOsApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class OverlayBubbleService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    companion object {
        private const val CHANNEL_ID = "voiceos_overlay_channel"
        private const val NOTIF_ID = 102
        const val ACTION_EXPAND = "com.voiceos.app.OVERLAY_EXPAND"
        const val EXTRA_AUTO_LISTEN = "com.voiceos.app.EXTRA_AUTO_LISTEN"

        private var expandedState by mutableStateOf(false)

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            ContextCompat.startForegroundService(context, Intent(context, OverlayBubbleService::class.java))
        }

        fun showPopup(context: Context, autoListen: Boolean = true) {
            if (!Settings.canDrawOverlays(context)) return
            expandedState = true
            val intent = Intent(context, OverlayBubbleService::class.java).apply {
                action = ACTION_EXPAND
                putExtra(EXTRA_AUTO_LISTEN, autoListen)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayBubbleService::class.java))
        }
    }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private lateinit var windowManager: WindowManager
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var overlayView: ComposeView
    private lateinit var prefs: AppPreferences
    private lateinit var api: VoiceOsApiClient
    private lateinit var voice: VoiceController
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        prefs = AppPreferences(this)
        api = VoiceOsApiClient(prefs)
        voice = VoiceController(
            context = this,
            onTranscript = { text ->
                AppState.update { it.copy(lastUserText = text, orbState = OrbState.THINKING) }
                scope.launch {
                    api.sendCommand(text).onSuccess { res ->
                        AppState.update {
                            it.copy(
                                lastSpokenText = res.spoken_text,
                                awaitingConfirmation = res.awaiting_confirmation,
                                isPaymentConfirmation = res.is_payment,
                                confirmationPrompt = if (res.awaiting_confirmation) res.spoken_text else "",
                                orbState = if (res.awaiting_confirmation) OrbState.CONFIRM_REQUIRED else OrbState.IDLE
                            )
                        }
                        if (res.awaiting_confirmation) Session.vm?.showConfirmation(res.spoken_text, res.is_payment)
                    }.onFailure {
                        AppState.update { it.copy(lastSpokenText = "Could not reach backend.", orbState = OrbState.ERROR) }
                    }
                }
            },
            onListeningChanged = { listening ->
                AppState.update { it.copy(orbState = if (listening) OrbState.LISTENING else OrbState.IDLE) }
            },
            onSpeakingChanged = { speaking ->
                AppState.update { it.copy(orbState = if (speaking) OrbState.SPEAKING else OrbState.IDLE) }
            },
            onError = { msg -> AppState.update { it.copy(lastSpokenText = msg, orbState = OrbState.ERROR) } },
            enableSpeech = false
        )

        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 140
        }

        overlayView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@OverlayBubbleService)
            setViewTreeSavedStateRegistryOwner(this@OverlayBubbleService)
            setContent {
                val snap by AppState.snapshot.collectAsState()
                AnimatedContent(
                    targetState = expandedState,
                    transitionSpec = {
                        (slideInVertically(
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
                        ) { it / 2 } + scaleIn(initialScale = 0.85f) + fadeIn()) togetherWith fadeOut(tween(150))
                    },
                    label = "airpods_popup"
                ) { isExpanded ->
                    if (isExpanded) {
                        AirPodsPopupCard(
                            state = snap.orbState,
                            statusWord = snap.statusWord,
                            message = if (snap.awaitingConfirmation) snap.confirmationPrompt else snap.lastSpokenText,
                            awaitingConfirmation = snap.awaitingConfirmation,
                            isPayment = snap.isPaymentConfirmation,
                            onSpeak = { voice.startListening(prefs.language) },
                            onConfirm = {
                                scope.launch {
                                    api.confirmAction().onSuccess { res ->
                                        AppState.update {
                                            it.copy(
                                                awaitingConfirmation = false,
                                                lastSpokenText = res.spoken_text,
                                                orbState = OrbState.IDLE
                                            )
                                        }
                                        expandedState = false
                                    }
                                }
                            },
                            onCancel = {
                                scope.launch {
                                    api.cancelAction().onSuccess { res ->
                                        AppState.update {
                                            it.copy(
                                                awaitingConfirmation = false,
                                                lastSpokenText = res.spoken_text,
                                                orbState = OrbState.IDLE
                                            )
                                        }
                                        expandedState = false
                                    }
                                }
                            },
                            onCollapse = { expandedState = false }
                        )
                    } else {
                        FloatingVoiceBubble(
                            state = snap.orbState,
                            onClick = { expandedState = true }
                        )
                    }
                }
            }
        }

        // Allow dragging the collapsed bubble vertically/horizontally
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        overlayView.setOnTouchListener { _, event ->
            if (expandedState) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = layoutParams.x
                    initY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (touchY - event.rawY).toInt()
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) {
                        layoutParams.x = initX + dx
                        layoutParams.y = initY + dy
                        runCatching { windowManager.updateViewLayout(overlayView, layoutParams) }
                        true
                    } else false
                }
                else -> false
            }
        }

        windowManager.addView(overlayView, layoutParams)
        AppState.update { it.copy(overlayVisible = true) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EXPAND) {
            expandedState = true
            val autoListen = intent.getBooleanExtra(EXTRA_AUTO_LISTEN, true)
            if (autoListen) voice.startListening(prefs.language)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        expandedState = false
        AppState.update { it.copy(overlayVisible = false) }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        runCatching { windowManager.removeView(overlayView) }
        voice.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Voice OS Overlay", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("Phone OS Voice Bubble")
        .setContentText("Floating assistant ready over any app")
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setOngoing(true)
        .build()
}

@Composable
private fun FloatingVoiceBubble(state: OrbState, onClick: () -> Unit) {
    val active = state == OrbState.LISTENING || state == OrbState.SPEAKING
    val pulse = remember { Animatable(1f) }
    // Still while idle: an endless animation would redraw over other apps all day.
    LaunchedEffect(active) {
        if (active) pulse.animateTo(1.14f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse))
        else pulse.animateTo(1f, tween(200))
    }
    val colors = orbGradient(state)
    Box(
        modifier = Modifier
            .size(64.dp)
            .graphicsLayer { scaleX = pulse.value; scaleY = pulse.value }
            .clip(CircleShape)
            .background(Brush.radialGradient(colors))
            .border(1.5.dp, Color.White.copy(alpha = 0.4f), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Mic, contentDescription = "Open Voice OS", tint = Color.White, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun AirPodsPopupCard(
    state: OrbState,
    statusWord: String,
    message: String,
    awaitingConfirmation: Boolean,
    isPayment: Boolean,
    onSpeak: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onCollapse: () -> Unit
) {
    val glow = remember { Animatable(1f) }
    val busy = state == OrbState.LISTENING || state == OrbState.SPEAKING || state == OrbState.THINKING
    LaunchedEffect(busy) {
        if (busy) glow.animateTo(1.08f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse))
        else glow.animateTo(1f, tween(200))
    }

    Column(
        modifier = Modifier
            .width(340.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Color(0xF2101522))
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    if (isPayment) listOf(Color(0xFFFF6B6B), Color(0xFFFFB347))
                    else listOf(Color(0xFF4CC9F0).copy(0.6f), Color(0xFF7209B7).copy(0.6f))
                ),
                shape = RoundedCornerShape(30.dp)
            )
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isPayment) Color(0xFFFF6B6B) else Color(0xFF4ADE80))
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isPayment) "PAYMENT GUARD"
                    else if (state == OrbState.THINKING) statusWord.uppercase()
                    else "PHONE OS VOICE",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp
                )
            }
            IconButton(onClick = onCollapse, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Collapse", tint = Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(14.dp))

        // AirPods-style glowing animated orb
        Box(
            modifier = Modifier
                .size(78.dp)
                .graphicsLayer { scaleX = glow.value; scaleY = glow.value }
                .clip(CircleShape)
                .background(Brush.radialGradient(orbGradient(state)))
                .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                .clickable { onSpeak() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPayment) Icons.Rounded.Security else Icons.Rounded.Mic,
                contentDescription = "Speak",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = message,
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(16.dp))

        if (awaitingConfirmation) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Cancel", color = Color(0xFFFCA5A5), fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isPayment) Color(0xFFF59E0B) else Color(0xFF22C55E)
                    )
                ) {
                    Text("Confirm", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Button(
                onClick = onSpeak,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (state == OrbState.LISTENING) "Listening..." else "Tap to Speak", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun orbGradient(state: OrbState): List<Color> = when (state) {
    OrbState.LISTENING -> listOf(Color(0xFF7C5CFF), Color(0xFF22D3EE), Color(0xFF17172B))
    OrbState.THINKING -> listOf(Color(0xFFFF6FB5), Color(0xFF7C5CFF), Color(0xFF0B0B1A))
    OrbState.SPEAKING -> listOf(Color(0xFF22D3EE), Color(0xFF34D399), Color(0xFF0B0B1A))
    OrbState.CONFIRM_REQUIRED -> listOf(Color(0xFFF59E0B), Color(0xFFFB7185), Color(0xFF450A0A))
    OrbState.ERROR -> listOf(Color(0xFFFB7185), Color(0xFF991B1B), Color(0xFF1F0A0A))
    OrbState.IDLE -> listOf(Color(0xFF7C5CFF), Color(0xFF22A7EE), Color(0xFF17172B))
}
