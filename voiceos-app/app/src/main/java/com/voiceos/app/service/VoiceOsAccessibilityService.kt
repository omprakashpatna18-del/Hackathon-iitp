package com.voiceos.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class VoiceOsAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: VoiceOsAccessibilityService? = null

        // Edge-Side PII Masking (Zero-Knowledge Mobile Automation):
        // Redact sensitive values directly on-device before any UI tree leaves the phone.
        private val CARD_RE = Regex("""\b(?:\d[ -]*?){13,16}\b""")
        private val AADHAAR_RE = Regex("""\b\d{4}[ -]\d{4}[ -]\d{4}\b""")
        private val PAN_RE = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
        private val UPI_RE = Regex("""\b[a-zA-Z0-9._-]{2,64}@[a-zA-Z]{2,32}\b""")
        private val EMAIL_RE = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
        private val OTP_RE = Regex("""(?i)\b(otp|pin|cvv|mpin|code)\s*[:=-]?\s*(\d{4,8})\b""")
        private val PHONE_RE = Regex("""(?:\+?91[\s-]?)?\b[6-9]\d{9}\b""")

        private fun redactEdgePii(raw: String): String {
            if (raw.isBlank()) return raw
            var s = raw
            s = OTP_RE.replace(s) { "${it.groupValues[1]}: [REDACTED_OTP]" }
            s = AADHAAR_RE.replace(s, "[REDACTED_AADHAAR]")
            s = PAN_RE.replace(s, "[REDACTED_PAN]")
            s = CARD_RE.replace(s, "[REDACTED_CARD]")
            s = EMAIL_RE.replace(s, "[REDACTED_EMAIL]")
            s = UPI_RE.replace(s, "[REDACTED_UPI]")
            s = PHONE_RE.replace(s, "[REDACTED_PHONE]")
            return s
        }
    }

    private val nodeCache = ConcurrentHashMap<String, AccessibilityNodeInfo>()
    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Foreground app transitions are lightweight and read on demand via get_screen
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        nodeCache.clear()
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    suspend fun captureScreenState(requestId: String, includeScreenshot: Boolean): JsonObject {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        nodeCache.clear()

        val uiArray = buildJsonArray {
            if (root != null) {
                val nodes = mutableListOf<AccessibilityNodeInfo>()
                collectNodes(root, nodes, limit = 150)
                nodes.forEachIndexed { idx, node ->
                    val nodeId = "n$idx"
                    nodeCache[nodeId] = node
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    val isPwd = node.isPassword
                    val text = if (isPwd) "***" else redactEdgePii(node.text?.toString().orEmpty())
                    val desc = if (isPwd) "***" else redactEdgePii(node.contentDescription?.toString().orEmpty())
                    add(buildJsonObject {
                        put("node_id", nodeId)
                        put("text", text)
                        put("desc", desc)
                        put("is_password", isPwd)
                        put("clickable", node.isClickable)
                        put("bounds", buildJsonArray {
                            add(kotlinx.serialization.json.JsonPrimitive(rect.left))
                            add(kotlinx.serialization.json.JsonPrimitive(rect.top))
                            add(kotlinx.serialization.json.JsonPrimitive(rect.right))
                            add(kotlinx.serialization.json.JsonPrimitive(rect.bottom))
                        })
                    })
                }
            }
        }

        var isSecure = false
        var screenshotB64: String? = null

        if (includeScreenshot && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val (sec, b64) = takeCompressedScreenshot()
            isSecure = sec
            screenshotB64 = b64
        }

        return buildJsonObject {
            put("type", "screen_state")
            put("request_id", requestId)
            put("package", pkg)
            put("is_secure", isSecure)
            if (screenshotB64 != null) put("screenshot_b64", screenshotB64)
            put("ui_tree", uiArray)
        }
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        out: MutableList<AccessibilityNodeInfo>,
        limit: Int
    ) {
        if (out.size >= limit) return
        val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()
        if (hasText || node.isClickable || node.isEditable || node.isPassword) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            if (out.size >= limit) break
            node.getChild(i)?.let { collectNodes(it, out, limit) }
        }
    }

    private suspend fun takeCompressedScreenshot(): Pair<Boolean, String?> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false to null
        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            try {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(
                                    screenshot.hardwareBuffer,
                                    screenshot.colorSpace
                                )
                                val soft = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                screenshot.hardwareBuffer.close()
                                if (soft == null) {
                                    cont.resume(false to null)
                                    return
                                }
                                val targetW = 720
                                val scale = if (soft.width > targetW) targetW.toFloat() / soft.width else 1f
                                val scaled = if (scale < 1f) {
                                    Bitmap.createScaledBitmap(soft, targetW, (soft.height * scale).toInt(), true)
                                } else soft
                                val baos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 60, baos)
                                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                cont.resume(false to b64)
                            } catch (e: Exception) {
                                cont.resume(false to null)
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            // Error 3 = ERROR_TAKE_SCREENSHOT_INVALID_WINDOW / FLAG_SECURE on many OEMs
                            cont.resume((errorCode == 3 || errorCode == 4) to null)
                        }
                    }
                )
            } catch (e: Exception) {
                cont.resume(false to null)
            }
        }
    }

    fun performTap(x: Int?, y: Int?, nodeId: String?): Pair<Boolean, String?> {
        if (!nodeId.isNullOrBlank()) {
            val node = nodeCache[nodeId]
            if (node != null) {
                runCatching {
                    if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true to null
                }
            }
        }
        if (x == null || y == null) return false to "Missing tap coordinates"
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        val ok = dispatchGesture(gesture, null, null)
        return ok to if (ok) null else "dispatchGesture failed"
    }

    fun performSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Pair<Boolean, String?> {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(100, 2000)))
            .build()
        val ok = dispatchGesture(gesture, null, null)
        return ok to if (ok) null else "Swipe gesture failed"
    }

    fun performInputText(text: String, nodeId: String?): Pair<Boolean, String?> {
        val target = (if (!nodeId.isNullOrBlank()) nodeCache[nodeId] else null)
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false to "No editable input field found"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return ok to if (ok) null else "ACTION_SET_TEXT failed"
    }

    fun launchApp(pkg: String): Pair<Boolean, String?> = runCatching {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
            ?: return false to "App not installed: $pkg"
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        true to null
    }.getOrElse { false to (it.message ?: "Launch failed") }

    fun openUri(uri: String, pkg: String?): Pair<Boolean, String?> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!pkg.isNullOrBlank()) setPackage(pkg)
        }
        startActivity(intent)
        true to null
    }.getOrElse { false to (it.message ?: "Failed to open URI") }

    fun runGlobal(name: String): Pair<Boolean, String?> {
        val action = when (name.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            else -> return false to "Unknown global action: $name"
        }
        val ok = performGlobalAction(action)
        return ok to if (ok) null else "Global action failed"
    }
}
