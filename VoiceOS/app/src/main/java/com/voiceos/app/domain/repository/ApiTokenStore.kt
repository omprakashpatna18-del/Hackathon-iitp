package com.voiceos.app.domain.repository

interface ApiTokenStore {
    suspend fun loadToken(): String?
    suspend fun saveToken(token: String)
    suspend fun clearToken()
}
