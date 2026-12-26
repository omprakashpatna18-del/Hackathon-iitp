package com.voiceos.app

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.os.Handler
import android.os.Looper
import android.widget.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import androidx.activity.ComponentActivity
import kotlin.math.abs

/** Shows the floating bubble, asking for the overlay permission first if needed. */
fun minimize(activity: ComponentActivity) {
    if (!Settings.canDrawOverlays(activity)) {
        Toast.makeText(activity, "Allow \"Display over other apps\", then tap again", Toast.LENGTH_LONG).show()
        activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${activity.packageName}")))
        return
    }
    activity.startForegroundService(Intent(activity, BubbleService::class.java))
    activity.moveTaskToBack(true)
}

/** Compose needs a lifecycle, which a service window does not have by itself. */
private class OverlayOwner : SavedStateRegistryOwner {
    val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry
    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }
}

class BubbleService : Service() {
    private val windows by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }
    private val main = Handler(Looper.getMainLooper())
    private var root: View? = null
    private var owner: OverlayOwner? = null
    private var expanded = false
    private var wasThinking = false
    private var x = 40
    private var y = 250
    private var status: TextView? = null
    private var statusIcon: ImageView? = null

    private val refresh = object : Runnable {
        override fun run() {
            val thinking = Session.vm?.orb == Orb.THINKING
            if (thinking != wasThinking) {
                wasThinking = thinking
                // Get out of the agent's way while it works, and come back with the reply.
                show(!thinking)
            }
            update()
            main.postDelayed(this, 300)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("bubble", "Floating bubble", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, "bubble")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("TrioAgent is minimized").build()
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, notification)
        if (root == null && Settings.canDrawOverlays(this)) {
            show(false)
            wasThinking = Session.vm?.orb == Orb.THINKING
            main.post(refresh)
        }
        return START_NOT_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(value: String, color: Int, onClick: (() -> Unit)? = null) = TextView(this).apply {
        text = value
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(color)
        if (onClick != null) setOnClickListener { onClick() }
    }

    private fun icon(res: Int, color: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        setColorFilter(color)
        scaleType = ImageView.ScaleType.CENTER
        setOnClickListener { onClick() }
    }

    private fun maximize() {
        // Remove the overlay immediately when returning to the full app. Keeping
        // the service alive leaves a stale minimized window over the main screen.
        remove()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    private fun remove() {
        root?.let { windows.removeView(it) }
        root = null
        owner?.registry?.currentState = Lifecycle.State.DESTROYED
        owner = null
    }

    /** Swaps between the status pill and the compact chat window. */
    private fun show(open: Boolean) {
        val vm = Session.vm ?: return stopSelf()
        remove()
        expanded = open
        val screen = resources.displayMetrics
        val ink = if (vm.dark) 0xFFFFFFFF.toInt() else 0xFF17172B.toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(if (vm.dark) 0xFF17172B.toInt() else 0xFFFFFFFF.toInt()) // fully opaque
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), 0xFF7C5CFF.toInt())
            }
            clipToOutline = true
            elevation = dp(10).toFloat()
        }
        val width = if (open) minOf(dp(330), screen.widthPixels * 82 / 100) else -2
        val height = if (open) minOf(dp(540), screen.heightPixels * 65 / 100) else -2
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        flags = flags or if (open) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val params = WindowManager.LayoutParams(width, height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.START
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        if (Build.VERSION.SDK_INT >= 34) params.setCanPlayMoveAnimation(false)
        if (open) {
            x = x.coerceIn(0, maxOf(0, screen.widthPixels - width))
            y = y.coerceIn(0, maxOf(0, screen.heightPixels - height - dp(48)))
        }
        params.x = x
        params.y = y

        val title = label("TrioAgent", ink).also { status = it }
        if (!open) {
            panel.orientation = LinearLayout.HORIZONTAL
            panel.background = GradientDrawable().apply {
                setColor(if (vm.dark) 0xFF17172B.toInt() else 0xFFFFFFFF.toInt())
                cornerRadius = dp(40).toFloat()
                setStroke(dp(1), 0xFF8B5CF6.toInt())
            }
            panel.setPadding(dp(7), dp(7), dp(16), dp(7))

            val mic = ImageView(this).apply {
                setImageResource(R.drawable.ic_mic)
                imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xFF7C5CFF.toInt(), 0xFF08B9E8.toInt())
                ).apply { shape = GradientDrawable.OVAL }
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(12), dp(12), dp(12), dp(12))
                contentDescription = "TrioAgent microphone"
            }
            panel.addView(mic, LinearLayout.LayoutParams(dp(48), dp(48)))

            title.textSize = 17f
            title.setPadding(dp(12), 0, dp(12), 0)
            title.gravity = Gravity.CENTER_VERTICAL
            panel.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))

            statusIcon = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                imageTintList = android.content.res.ColorStateList.valueOf(0xFFB9A7FF.toInt())
                contentDescription = "TrioAgent status"
            }
            panel.addView(statusIcon, LinearLayout.LayoutParams(dp(24), dp(48)))
            drag(title, panel, params) { show(true) }
            drag(mic, panel, params) { show(true) }
        } else {
            statusIcon = null
            val bar = LinearLayout(this).apply { setPadding(dp(4), 0, dp(4), 0) }
            val size = LinearLayout.LayoutParams(dp(44), dp(48))
            title.text = "TrioAgent"
            title.gravity = Gravity.CENTER_VERTICAL
            title.textSize = 15f
            bar.addView(icon(R.drawable.ic_full, ink) { maximize() }, size)
            bar.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
            bar.addView(icon(R.drawable.ic_minimize, ink) { show(false) }, size)
            bar.addView(icon(R.drawable.ic_close, ink) { stopSelf() }, size)
            drag(title, panel, params) {}
            panel.addView(bar)
            val content = ComposeView(this).apply {
                setContent {
                    VoiceTheme(vm.dark) {
                        androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize().backdrop(MaterialTheme.colorScheme.background).padding(10.dp)) {
                                Home(vm, onMic = {
                                    // Android limits the mic in the background, so go full screen first.
                                    maximize()
                                    Handler(Looper.getMainLooper()).postDelayed({ vm.listen() }, 700)
                                })
                            }
                        }
                    }
                }
            }
            panel.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        owner = OverlayOwner().also {
            panel.setViewTreeLifecycleOwner(it)
            panel.setViewTreeSavedStateRegistryOwner(it)
        }
        windows.addView(panel, params)
        root = panel
        update()
    }

    private fun update() {
        val vm = Session.vm ?: return
        val (image, text) = when {
            expanded -> 0 to "TrioAgent"
            vm.orb == Orb.THINKING -> R.drawable.ic_thinking to "Working"
            vm.orb == Orb.SPEAKING -> R.drawable.ic_volume to "Speaking"
            vm.orb == Orb.LISTENING -> R.drawable.ic_mic to "Listening"
            else -> R.drawable.ic_mic to "TrioAgent"
        }
        val view = status ?: return
        if (view.text.toString() != text) view.text = text
        val iconView = statusIcon
        if (!expanded && iconView != null && iconView.tag != image) {
            iconView.tag = image
            iconView.setImageResource(image)
        }
    }

    /** Moves the window freely; a touch that barely moves counts as a tap. */
    @SuppressLint("ClickableViewAccessibility")
    private fun drag(handle: View, window: View, params: WindowManager.LayoutParams, onTap: () -> Unit) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        var moved = false
        var queued = false
        val move = Runnable {
            queued = false
            if (window.isAttachedToWindow) windows.updateViewLayout(window, params)
        }
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y; downX = e.rawX; downY = e.rawY; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) {
                        val screen = resources.displayMetrics
                        params.x = (startX + dx.toInt()).coerceIn(0, maxOf(0, screen.widthPixels - window.width))
                        params.y = (startY + dy.toInt()).coerceIn(0, maxOf(0, screen.heightPixels - window.height))
                        x = params.x
                        y = params.y
                        // At most one window update per screen frame.
                        if (!queued) {
                            queued = true
                            window.postOnAnimation(move)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) onTap()
            }
            true
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        remove()
    }
}
