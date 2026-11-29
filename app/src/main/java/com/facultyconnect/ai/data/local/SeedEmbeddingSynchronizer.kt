package com.facultyconnect.ai.data.local

import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ensures pre-seeded CS101 data is present in Room and, when a valid GEMINI_API_KEY
 * is available online, upgrades seed embeddings from deterministic fallback vectors to
 * text-embedding-004 vectors so cosine similarity runs in a consistent vector space.
 */
@Singleton
class SeedEmbeddingSynchronizer @Inject constructor(
    private val aiRepository: AiRepository,
    private val lectureRepository: LectureRepository,
    private val questionRepository: QuestionRepository,
    private val preferencesManager: UserPreferencesManager
) : SeedSynchronizer {
    private val syncMutex = Mutex()

    @Volatile
    private var lastAttemptFailedOffline = false

    override suspend fun ensureReady() {
        questionRepository.ensureSeeded()
        lectureRepository.ensureSeeded()

        if (!aiRepository.isApiKeyConfigured || lastAttemptFailedOffline) return
        if (preferencesManager.isSeedEmbeddingsUpgraded()) return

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
            } else {
                lastAttemptFailedOffline = true
            }
        }
    }
}
