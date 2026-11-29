package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.UserRole
import kotlinx.coroutines.flow.Flow

/**
 * Abstraction for persisting authenticated session identifiers and active role.
 */
interface SessionPreferences {
    val currentUserIdFlow: Flow<String?>
    val userRoleFlow: Flow<UserRole>
    val accessTokenFlow: Flow<String?>
    suspend fun getAccessToken(): String?
    suspend fun getRefreshToken(): String?
    suspend fun saveSession(userId: String, role: UserRole)
    suspend fun saveAuthTokens(accessToken: String?, refreshToken: String?)
    suspend fun clearSession()
}
