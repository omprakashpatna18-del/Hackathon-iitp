package com.voiceos.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import com.voiceos.app.service.OverlayBubbleService

/**
 * Lightweight system assistant trampoline triggered by:
 * - Power button hold / bottom-corner swipe (when set as Default Digital Assistant)
 * - Headset / Bluetooth voice button (ACTION_VOICE_COMMAND)
 * - Samsung Modes & Routines / Bixby quick shortcut
 */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Settings.canDrawOverlays(this)) {
            OverlayBubbleService.showPopup(this)
        } else {
            val openApp = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_AUTO_LISTEN, true)
            }
            startActivity(openApp)
        }
        finish()
    }

    companion object {
        const val EXTRA_AUTO_LISTEN = "com.voiceos.app.EXTRA_AUTO_LISTEN"
    }
}
