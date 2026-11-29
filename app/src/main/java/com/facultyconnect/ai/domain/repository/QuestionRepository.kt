package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import kotlinx.coroutines.flow.Flow

interface QuestionRepository {
    fun observeAllQuestions(): Flow<List<Question>>
    fun observeQuestionsByStatus(status: QuestionStatus): Flow<List<Question>>
    fun observeQuestion(questionId: String): Flow<Question?>
    fun observeAnswersForQuestion(questionId: String): Flow<List<Answer>>
    fun observeAllAnswers(): Flow<List<Answer>>
    suspend fun getQuestionById(questionId: String): Question?
    suspend fun getAnsweredQuestionsWithAnswers(courseCode: String? = null): List<Pair<Question, Answer?>>
    suspend fun saveQuestion(question: Question)
    suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus)
    suspend fun saveAnswer(answer: Answer)
    suspend fun approveAnswer(
        answerId: String,
        questionId: String,
        updatedContent: String,
        facultyName: String
    )
    suspend fun ensureSeeded()
    suspend fun upgradeSeedQuestionEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?)
}
