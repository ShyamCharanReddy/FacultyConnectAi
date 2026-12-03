package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.EmbeddingSpaces
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import javax.inject.Inject

/**
 * Retrieves the Top-K most relevant lecture chunks for a student query using on-device
 * cosine similarity over Room-persisted lecture embeddings.
 */
class SearchLectureContextUseCase @Inject constructor(
    private val lectureRepository: LectureRepository,
    private val aiRepository: AiRepository,
    private val seedSynchronizer: SeedSynchronizer
) {
    suspend operator fun invoke(
        queryText: String,
        courseCode: String = "CS101",
        topK: Int = DEFAULT_TOP_K,
        precomputedEmbedding: List<Float>? = null,
        precomputedSpace: String? = null
    ): List<ScoredLectureChunk> {
        if (queryText.isBlank() && precomputedEmbedding.isNullOrEmpty()) return emptyList()

        seedSynchronizer.ensureReady()

        val resolvedVector: List<Float>
        val resolvedSpace: String
        if (precomputedEmbedding != null) {
            resolvedVector = precomputedEmbedding
            resolvedSpace = precomputedSpace ?: EmbeddingSpaces.REMOTE_GEMINI
        } else {
            val embedResult = aiRepository.embedText(queryText, isDocument = false)
            resolvedVector = embedResult.vector
            resolvedSpace = embedResult.space
        }

        val offlineFallbackQuery = if (resolvedSpace == EmbeddingSpaces.REMOTE_GEMINI && queryText.isNotBlank()) {
            aiRepository.embedForSpace(queryText, expectRemote = false, isDocument = false).vector
        } else {
            null
        }

        return lectureRepository.searchRelevantChunksInSpace(
            queryEmbedding = resolvedVector,
            querySpace = resolvedSpace,
            fallbackOfflineQueryEmbedding = offlineFallbackQuery,
            courseCode = courseCode,
            topK = topK
        )
    }

    companion object {
        const val DEFAULT_TOP_K = 3
    }
}
