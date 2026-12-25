package com.voiceos.app.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.voiceos.app.domain.repository.ApiTokenStore
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class EncryptedApiTokenStore(context: Context) : ApiTokenStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override suspend fun loadToken(): String? = onIo {
        val encoded = preferences.getString(KEY_TOKEN, null) ?: return@onIo null
        decrypt(encoded)
    }

    override suspend fun saveToken(token: String): Unit = onIo {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty() || cleanToken.length > MAX_TOKEN_LENGTH) {
            throw IOException("The backend token is empty or too long.")
        }
        val saved = preferences.edit()
            .putString(KEY_TOKEN, encrypt(cleanToken))
            .commit()
        if (!saved) throw IOException("Secure storage could not save the backend token.")
    }

    override suspend fun clearToken(): Unit = onIo {
        if (!preferences.edit().remove(KEY_TOKEN).commit()) {
            throw IOException("Secure storage could not clear the backend token.")
        }
    }

    private fun encrypt(token: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(TOKEN_AAD)
        val tokenBytes = token.toByteArray(StandardCharsets.UTF_8)
        val encryptedBytes = try {
            cipher.doFinal(tokenBytes)
        } finally {
            tokenBytes.fill(0)
        }
        return Base64.encodeToString(cipher.iv + encryptedBytes, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val payload = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (error: IllegalArgumentException) {
            throw IOException("Stored backend token data is invalid.", error)
        }
        if (payload.size <= GCM_IV_LENGTH_BYTES) {
            throw IOException("Stored backend token data is incomplete.")
        }
        val iv = payload.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val encryptedBytes = payload.copyOfRange(GCM_IV_LENGTH_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv),
        )
        cipher.updateAAD(TOKEN_AAD)
        val tokenBytes = cipher.doFinal(encryptedBytes)
        return try {
            String(tokenBytes, StandardCharsets.UTF_8)
        } finally {
            tokenBytes.fill(0)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing != null) {
            return existing as? SecretKey ?: throw IOException("The backend token key is invalid.")
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private suspend fun <T> onIo(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (error: GeneralSecurityException) {
            throw IOException("Android Keystore could not access the backend token.", error)
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "voice_os_backend_token"
        const val KEY_TOKEN = "encrypted_api_token"
        const val KEY_ALIAS = "voice_os_backend_token_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val MAX_TOKEN_LENGTH = 4_096
        val TOKEN_AAD = "voiceos-backend-token-v1".toByteArray(StandardCharsets.UTF_8)
    }
}
