package com.voiceos.app.domain.repository

import com.voiceos.app.domain.model.VaultCredential

interface CredentialVaultRepository {
    suspend fun isAvailable(): Boolean
    suspend fun listCredentials(): List<VaultCredential>
    suspend fun saveCredential(label: String, secret: String)
    suspend fun updateCredential(id: String, label: String, secret: String)
    suspend fun readSecret(id: String): String
    suspend fun deleteCredential(id: String)
}
