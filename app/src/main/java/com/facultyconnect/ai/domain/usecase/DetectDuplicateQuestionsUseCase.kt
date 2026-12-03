package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.DuplicateMatch
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.EmbeddingSpaces
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.util.VectorUtils
import javax.inject.Inject

/**
 * Detects whether a student's draft question closely matches a previously answered question
 * in Room using cosine similarity (> 0.82 threshold) within a consistent vector space.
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

        val queryEmbedResult = aiRepository.embedText(queryText, isDocument = false)
        val answeredQuestions = questionRepository.getAnsweredQuestionsWithAnswers(courseCode)
            .ifEmpty { questionRepository.getAnsweredQuestionsWithAnswers(null) }

        val needsOfflineQuery = answeredQuestions.any { (q, _) ->
            q.embeddingSpace != queryEmbedResult.space
        }
        val offlineQueryVector = if (needsOfflineQuery) {
            if (queryEmbedResult.space == EmbeddingSpaces.LOCAL_TRIGRAM) {
                queryEmbedResult.vector
            } else {
                aiRepository.embedForSpace(queryText, expectRemote = false, isDocument = false).vector
            }
        } else {
            null
        }

        return answeredQuestions
            .mapNotNull { (question, answer) ->
                val score = when {
                    question.embeddingSpace == queryEmbedResult.space ->
                        VectorUtils.cosineSimilarity(queryEmbedResult.vector, question.embedding)
                    offlineQueryVector != null -> {
                        val offlineQuestionVec = if (question.embeddingSpace == EmbeddingSpaces.LOCAL_TRIGRAM &&
                            question.embedding.isNotEmpty()
                        ) {
                            question.embedding
                        } else {
                            VectorUtils.generateDeterministicEmbedding("${question.title}\n${question.body}")
                        }
                        VectorUtils.cosineSimilarity(offlineQueryVector, offlineQuestionVec)
                    }
                    else -> null
                }
                score?.let {
                    DuplicateMatch(
                        matchedQuestion = question,
                        similarityScore = it,
                        existingAnswer = answer
                    )
                }
            }
            .filter { it.similarityScore > similarityThreshold }
            .maxByOrNull { it.similarityScore }
    }

    companion object {
        const val DEFAULT_SIMILARITY_THRESHOLD = 0.82f
        private const val MIN_QUERY_LENGTH = 8
    }
}
