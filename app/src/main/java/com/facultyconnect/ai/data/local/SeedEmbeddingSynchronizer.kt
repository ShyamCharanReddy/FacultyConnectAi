package com.facultyconnect.ai.data.local

import com.facultyconnect.ai.BuildConfig
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SessionPreferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ensures pre-seeded CS101 data is present in Room and, when live AI embedding
 * access is available online, upgrades seed embeddings from deterministic fallback vectors to
 * text-embedding-004 vectors so cosine similarity runs in a consistent vector space.
 */
@Singleton
class SeedEmbeddingSynchronizer @Inject constructor(
    private val aiRepository: AiRepository,
    private val lectureRepository: LectureRepository,
    private val questionRepository: QuestionRepository,
    private val preferencesManager: UserPreferencesManager,
    private val sessionPreferences: SessionPreferences?
) : SeedSynchronizer {
    private val syncMutex = Mutex()

    @Volatile
    private var lastFailedAtMs: Long = 0L

    override suspend fun ensureReady() {
        questionRepository.ensureSeeded()
        lectureRepository.ensureSeeded()

        if (!aiRepository.isApiKeyConfigured) return
        if (preferencesManager.isSeedEmbeddingsUpgraded()) return

        // When running purely via Supabase Edge proxy (no direct debug key), wait until authenticated.
        val hasDirectKey = BuildConfig.GEMINI_API_KEY.isNotBlank()
        if (!hasDirectKey && sessionPreferences != null && sessionPreferences.getAccessToken().isNullOrBlank()) {
            return
        }

        val now = System.currentTimeMillis()
        if (lastFailedAtMs > 0L && now - lastFailedAtMs < RETRY_COOLDOWN_MS) return

        syncMutex.withLock {
            if (preferencesManager.isSeedEmbeddingsUpgraded()) return

            var allSucceeded = true
            lectureRepository.upgradeSeedChunkEmbeddingsIfNeeded { text ->
                val vec = aiRepository.tryRemoteEmbedOnly(text, isDocument = true)
                if (vec == null) allSucceeded = false
                vec
            }
            if (allSucceeded) {
                questionRepository.upgradeSeedQuestionEmbeddingsIfNeeded { text ->
                    val vec = aiRepository.tryRemoteEmbedOnly(text, isDocument = true)
                    if (vec == null) allSucceeded = false
                    vec
                }
            }
            if (allSucceeded) {
                preferencesManager.setSeedEmbeddingsUpgraded(true)
                lastFailedAtMs = 0L
            } else {
                lastFailedAtMs = System.currentTimeMillis()
            }
        }
    }

    companion object {
        private const val RETRY_COOLDOWN_MS = 30_000L
    }
}
