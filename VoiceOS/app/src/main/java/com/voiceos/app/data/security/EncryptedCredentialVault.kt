package com.voiceos.app.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.voiceos.app.domain.model.VaultCredential
import com.voiceos.app.domain.repository.CredentialVaultRepository
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class EncryptedCredentialVault(context: Context) : CredentialVaultRepository {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override suspend fun isAvailable(): Boolean = onIo {
        getOrCreateKey()
        true
    }

    override suspend fun listCredentials(): List<VaultCredential> = onIo {
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty()
        ids.map { id ->
            val label = preferences.getString(labelKey(id), null)
                ?: throw IOException("A saved credential label is missing.")
            if (preferences.getString(secretKey(id), null).isNullOrBlank()) {
                throw IOException("An encrypted credential is missing.")
            }
            VaultCredential(id = id, label = label)
        }.sortedBy { it.label.lowercase() }
    }

    override suspend fun saveCredential(label: String, secret: String): Unit = onIo {
        val cleanLabel = validateCredential(label, secret)
        val id = UUID.randomUUID().toString()
        val encryptedSecret = encrypt(id, secret)
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        ids.add(id)
        val saved = preferences.edit()
            .putStringSet(KEY_IDS, ids)
            .putString(labelKey(id), cleanLabel)
            .putString(secretKey(id), encryptedSecret)
            .commit()
        if (!saved) throw IOException("Secure storage could not save the credential.")
    }

    override suspend fun updateCredential(id: String, label: String, secret: String): Unit = onIo {
        val cleanLabel = validateCredential(label, secret)
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty()
        if (id !in ids) throw IOException("Credential not found.")
        val saved = preferences.edit()
            .putString(labelKey(id), cleanLabel)
            .putString(secretKey(id), encrypt(id, secret))
            .commit()
        if (!saved) throw IOException("Secure storage could not update the credential.")
    }

    override suspend fun readSecret(id: String): String = onIo {
        val encoded = preferences.getString(secretKey(id), null)
            ?: throw IOException("Credential not found.")
        decrypt(id, encoded)
    }

    override suspend fun deleteCredential(id: String): Unit = onIo {
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        if (!ids.remove(id)) throw IOException("Credential not found.")
        val saved = preferences.edit()
            .putStringSet(KEY_IDS, ids)
            .remove(labelKey(id))
            .remove(secretKey(id))
            .commit()
        if (!saved) throw IOException("Secure storage could not delete the credential.")
    }

    private fun encrypt(id: String, secret: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(id.toByteArray(StandardCharsets.UTF_8))
        val secretBytes = secret.toByteArray(StandardCharsets.UTF_8)
        val encryptedBytes = try {
            cipher.doFinal(secretBytes)
        } finally {
            secretBytes.fill(0)
        }
        val payload = cipher.iv + encryptedBytes
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(id: String, encoded: String): String {
        val payload = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (error: IllegalArgumentException) {
            throw IOException("Stored credential data is invalid.", error)
        }
        if (payload.size <= GCM_IV_LENGTH_BYTES) {
            throw IOException("Stored credential data is incomplete.")
        }

        val iv = payload.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val encryptedBytes = payload.copyOfRange(GCM_IV_LENGTH_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(id.toByteArray(StandardCharsets.UTF_8))
        val secretBytes = cipher.doFinal(encryptedBytes)
        return try {
            String(secretBytes, StandardCharsets.UTF_8)
        } finally {
            secretBytes.fill(0)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing != null) {
            return existing as? SecretKey ?: throw IOException("The secure storage key is invalid.")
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
            throw IOException("Android Keystore could not complete the secure storage operation.", error)
        }
    }

    private fun labelKey(id: String) = "credential.$id.label"

    private fun secretKey(id: String) = "credential.$id.secret"

    private fun validateCredential(label: String, secret: String): String {
        val cleanLabel = label.trim()
        if (cleanLabel.isEmpty() || cleanLabel.length > MAX_LABEL_LENGTH) {
            throw IOException("Credential labels must contain 1 to $MAX_LABEL_LENGTH characters.")
        }
        if (secret.isEmpty() || secret.length > MAX_SECRET_LENGTH) {
            throw IOException("Credential values must contain 1 to $MAX_SECRET_LENGTH characters.")
        }
        return cleanLabel
    }

    private companion object {
        const val PREFERENCES_NAME = "voice_os_credential_vault"
        const val KEY_IDS = "credential_ids"
        const val KEY_ALIAS = "voice_os_credential_vault_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val MAX_LABEL_LENGTH = 80
        const val MAX_SECRET_LENGTH = 4_096
    }
}
