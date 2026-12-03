package com.facultyconnect.ai.data.remote

import com.facultyconnect.ai.data.remote.dto.SupabaseRefreshRequest
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.WorkspaceCleaner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Serializes Supabase JWT refresh attempts under a single Mutex so concurrent
 * HTTP 401 responses never race on single-use refresh token rotation.
 */
@Singleton
class TokenRefreshManager @Inject constructor(
    private val supabaseAuthApi: SupabaseAuthApi,
    private val sessionPreferences: SessionPreferences,
    @param:Named("supabaseAnonKey") private val supabaseAnonKey: String,
    private val workspaceCleaner: WorkspaceCleaner?
) {
    constructor(
        supabaseAuthApi: SupabaseAuthApi,
        sessionPreferences: SessionPreferences,
        supabaseAnonKey: String
    ) : this(supabaseAuthApi, sessionPreferences, supabaseAnonKey, null)

    private val refreshMutex = Mutex()

    suspend fun refreshAccessToken(failedAccessToken: String? = null): String? = refreshMutex.withLock {
        val currentToken = sessionPreferences.getAccessToken()?.takeIf { it.isNotBlank() }
        if (!failedAccessToken.isNullOrBlank() &&
            currentToken != null &&
            currentToken != failedAccessToken
        ) {
            return@withLock currentToken
        }

        val refreshToken = sessionPreferences.getRefreshToken()?.takeIf { it.isNotBlank() }
            ?: return@withLock null
        if (supabaseAnonKey.isBlank()) return@withLock null

        return@withLock try {
            val response = supabaseAuthApi.refreshToken(
                apiKey = supabaseAnonKey,
                request = SupabaseRefreshRequest(refreshToken = refreshToken)
            )
            if (response.isSuccessful) {
                val body = response.body()
                val newAccess = body?.accessToken?.takeIf { it.isNotBlank() }
                if (newAccess != null) {
                    val newRefresh = body.refreshToken?.takeIf { it.isNotBlank() } ?: refreshToken
                    sessionPreferences.saveAuthTokens(newAccess, newRefresh)
                    newAccess
                } else {
                    null
                }
            } else {
                if (response.code() in listOf(400, 401, 403)) {
                    workspaceCleaner?.clearOnLogout()
                    sessionPreferences.clearSession()
                }
                null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }
}
