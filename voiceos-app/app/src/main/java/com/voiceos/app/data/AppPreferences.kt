package com.voiceos.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "voiceos_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrElse {
        context.getSharedPreferences("voiceos_fallback_prefs", Context.MODE_PRIVATE)
    }

    var backendUrl: String
        get() = prefs.getString("backend_url", "http://127.0.0.1:8000") ?: "http://127.0.0.1:8000"
        set(value) = prefs.edit().putString("backend_url", value.trim().trimEnd('/')).apply()

    var authToken: String
        get() = prefs.getString("auth_token", "") ?: ""
        set(value) = prefs.edit().putString("auth_token", value.trim()).apply()

    var language: String
        get() = prefs.getString("language", "Hinglish") ?: "Hinglish"
        set(value) = prefs.edit().putString("language", value).apply()

    var quietHours: Boolean
        get() = prefs.getBoolean("quiet_hours", true)
        set(value) = prefs.edit().putBoolean("quiet_hours", value).apply()

    var autoPowerSaver: Boolean
        get() = prefs.getBoolean("auto_power_saver", true)
        set(value) = prefs.edit().putBoolean("auto_power_saver", value).apply()

    var emergencyContact: String
        get() = prefs.getString("emergency_contact", "") ?: ""
        set(value) = prefs.edit().putString("emergency_contact", value.trim()).apply()

    var homeAlias: String
        get() = prefs.getString("home_alias", "") ?: ""
        set(value) = prefs.edit().putString("home_alias", value.trim()).apply()

    var momAlias: String
        get() = prefs.getString("mom_alias", "") ?: ""
        set(value) = prefs.edit().putString("mom_alias", value.trim()).apply()
}
