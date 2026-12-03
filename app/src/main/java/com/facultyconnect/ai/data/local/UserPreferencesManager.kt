package com.facultyconnect.ai.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.EmbeddingCache
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.util.TokenCipher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "faculty_connect_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * Manages persisted auth session, active user role, selected course, and query embedding cache in DataStore.
 */
@Singleton
class UserPreferencesManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) : SessionPreferences, EmbeddingCache {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val LOGGED_IN_USER_ID = stringPreferencesKey("logged_in_user_id")
        val USER_ROLE = stringPreferencesKey("user_role")
        val SELECTED_COURSE = stringPreferencesKey("selected_course")
        val EMBEDDING_CACHE = stringPreferencesKey("embedding_cache_json")
        val SEED_EMBEDDINGS_UPGRADED = booleanPreferencesKey("seed_embeddings_upgraded")
        val ACCESS_TOKEN = stringPreferencesKey("supabase_access_token")
        val REFRESH_TOKEN = stringPreferencesKey("supabase_refresh_token")
        val QUIZ_MASTERY = stringPreferencesKey("quiz_mastery_json")
    }

    private val safeDataFlow: Flow<Preferences> = context.dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    override val currentUserIdFlow: Flow<String?> = safeDataFlow.map { prefs ->
        prefs[Keys.LOGGED_IN_USER_ID]
    }

    override val userRoleFlow: Flow<UserRole> = safeDataFlow.map { prefs ->
        val raw = prefs[Keys.USER_ROLE] ?: UserRole.STUDENT.name
        UserRole.entries.firstOrNull { it.name == raw } ?: UserRole.STUDENT
    }

    override val accessTokenFlow: Flow<String?> = safeDataFlow.map { prefs ->
        TokenCipher.decrypt(prefs[Keys.ACCESS_TOKEN])
    }

    val selectedCourseFlow: Flow<String> = safeDataFlow.map { prefs ->
        prefs[Keys.SELECTED_COURSE] ?: DEFAULT_COURSE_CODE
    }

    override suspend fun getAccessToken(): String? =
        TokenCipher.decrypt(safeDataFlow.first()[Keys.ACCESS_TOKEN])

    override suspend fun getRefreshToken(): String? =
        TokenCipher.decrypt(safeDataFlow.first()[Keys.REFRESH_TOKEN])

    override suspend fun saveSession(userId: String, role: UserRole) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOGGED_IN_USER_ID] = userId
            prefs[Keys.USER_ROLE] = role.name
        }
    }

    override suspend fun saveAuthTokens(accessToken: String?, refreshToken: String?) {
        context.dataStore.edit { prefs ->
            if (accessToken.isNullOrBlank()) {
                prefs.remove(Keys.ACCESS_TOKEN)
            } else {
                prefs[Keys.ACCESS_TOKEN] = TokenCipher.encrypt(accessToken)
            }
            if (refreshToken.isNullOrBlank()) {
                prefs.remove(Keys.REFRESH_TOKEN)
            } else {
                prefs[Keys.REFRESH_TOKEN] = TokenCipher.encrypt(refreshToken)
            }
        }
    }

    override suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.LOGGED_IN_USER_ID)
            prefs.remove(Keys.USER_ROLE)
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
        }
    }

    suspend fun clearAllUserPreferences() {
        context.dataStore.edit { prefs ->
            prefs.clear()
        }
    }

    suspend fun setSelectedCourse(courseCode: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SELECTED_COURSE] = courseCode
        }
    }

    suspend fun isSeedEmbeddingsUpgraded(): Boolean {
        return safeDataFlow.first()[Keys.SEED_EMBEDDINGS_UPGRADED] ?: false
    }

    suspend fun setSeedEmbeddingsUpgraded(upgraded: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SEED_EMBEDDINGS_UPGRADED] = upgraded
        }
    }

    override suspend fun getCachedEmbeddings(): Map<String, List<Float>> {
        val raw = safeDataFlow.first()[Keys.EMBEDDING_CACHE].orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, List<Float>>>(raw)
        }.getOrDefault(emptyMap())
    }

    override suspend fun cacheEmbedding(cacheKey: String, embedding: List<Float>) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.EMBEDDING_CACHE]?.let { raw ->
                runCatching { json.decodeFromString<Map<String, List<Float>>>(raw) }.getOrNull()
            } ?: emptyMap()

            val updated = LinkedHashMap<String, List<Float>>(current)
            updated.remove(cacheKey)
            updated[cacheKey] = embedding
            // Keep cache bounded so DataStore stays lightweight on device.
            while (updated.size > MAX_CACHED_QUERIES) {
                val oldestKey = updated.keys.firstOrNull() ?: break
                updated.remove(oldestKey)
            }
            prefs[Keys.EMBEDDING_CACHE] = json.encodeToString(updated)
        }
    }

    val quizMasteryFlow: Flow<Map<String, Int>> = safeDataFlow.map { prefs ->
        val raw = prefs[Keys.QUIZ_MASTERY].orEmpty()
        if (raw.isBlank()) {
            emptyMap()
        } else {
            runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrDefault(emptyMap())
        }
    }

    suspend fun recordQuizBestScore(
        subjectCode: String,
        folderCategory: FolderCategory,
        score: Int
    ) {
        val cleanSubject = subjectCode.trim().uppercase()
        if (cleanSubject.isBlank() || score < 0) return
        val key = quizMasteryKey(cleanSubject, folderCategory)
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.QUIZ_MASTERY]?.let { raw ->
                runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrNull()
            } ?: emptyMap()
            val prev = current[key] ?: -1
            if (score > prev) {
                prefs[Keys.QUIZ_MASTERY] = json.encodeToString(current + (key to score))
            }
        }
    }

    companion object {
        const val DEFAULT_COURSE_CODE = ""
        private const val MAX_CACHED_QUERIES = 40

        fun quizMasteryKey(subjectCode: String, folderCategory: FolderCategory): String =
            "${subjectCode.trim().uppercase()}:${folderCategory.name}"
    }
}
