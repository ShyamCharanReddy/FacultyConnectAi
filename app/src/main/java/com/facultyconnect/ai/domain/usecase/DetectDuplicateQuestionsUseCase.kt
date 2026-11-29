package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.DuplicateMatch
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.util.VectorUtils
import javax.inject.Inject

/**
 * Detects whether a student's draft question closely matches a previously answered question
 * in Room using cosine similarity (> 0.82 threshold).
 */
class DetectDuplicateQuestionsUseCase @Inject constructor(
    private val questionRepository: QuestionRepository,
    private val aiRepository: AiRepository,
    private val seedSynchronizer: SeedSynchronizer
) {
    suspend operator fun invoke(
        title: String,
        body: String,
        courseCode: String = "CS101",
        similarityThreshold: Float = DEFAULT_SIMILARITY_THRESHOLD
    ): DuplicateMatch? {
        val queryText = listOf(title.trim(), body.trim())
            .filter { it.isNotBlank() }
            .joinToString("\n")
        if (queryText.length < MIN_QUERY_LENGTH) return null

        seedSynchronizer.ensureReady()

        val queryEmbedding = aiRepository.embedText(queryText, isDocument = false).vector
        val answeredQuestions = questionRepository.getAnsweredQuestionsWithAnswers(courseCode)
            .ifEmpty { questionRepository.getAnsweredQuestionsWithAnswers(null) }

        return answeredQuestions
            .map { (question, answer) ->
                val score = VectorUtils.cosineSimilarity(queryEmbedding, question.embedding)
                DuplicateMatch(
                    matchedQuestion = question,
                    similarityScore = score,
                    existingAnswer = answer
                )
            }
            .filter { it.similarityScore > similarityThreshold }
            .maxByOrNull { it.similarityScore }
    }

    companion object {
        const val DEFAULT_SIMILARITY_THRESHOLD = 0.82f
        private const val MIN_QUERY_LENGTH = 8
    }
}
