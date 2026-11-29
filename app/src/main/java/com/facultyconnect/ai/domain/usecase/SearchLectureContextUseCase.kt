package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.repository.AiRepository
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
        precomputedEmbedding: List<Float>? = null
    ): List<ScoredLectureChunk> {
        if (queryText.isBlank() && precomputedEmbedding.isNullOrEmpty()) return emptyList()

        seedSynchronizer.ensureReady()

        val queryEmbedding = precomputedEmbedding
            ?: aiRepository.embedText(queryText, isDocument = false).vector

        return lectureRepository.searchRelevantChunks(
            queryEmbedding = queryEmbedding,
            courseCode = courseCode,
            topK = topK
        )
    }

    companion object {
        const val DEFAULT_TOP_K = 3
    }
}
