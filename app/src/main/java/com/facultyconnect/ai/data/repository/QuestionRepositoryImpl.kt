package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.AnswerDao
import com.facultyconnect.ai.data.local.dao.QuestionDao
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.data.local.entity.toEntity
import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.EmbeddingSpaces
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QuestionRepositoryImpl @Inject constructor(
    private val questionDao: QuestionDao,
    private val answerDao: AnswerDao,
    private val databaseSeeder: DatabaseSeeder,
    private val supabaseSyncRepository: SupabaseSyncRepository,
    private val sessionPreferences: SessionPreferences
) : QuestionRepository {

    constructor(
        questionDao: QuestionDao,
        answerDao: AnswerDao,
        databaseSeeder: DatabaseSeeder
    ) : this(questionDao, answerDao, databaseSeeder, NoOpSupabaseSyncRepository, EmptyPrefs)

    constructor(
        questionDao: QuestionDao,
        answerDao: AnswerDao,
        databaseSeeder: DatabaseSeeder,
        supabaseSyncRepository: SupabaseSyncRepository
    ) : this(questionDao, answerDao, databaseSeeder, supabaseSyncRepository, EmptyPrefs)

    override fun observeAllQuestions(): Flow<List<Question>> {
        return questionDao.observeAllQuestions().map { list -> list.map { it.toDomain() } }
    }

    override fun observeQuestionsByStatus(status: QuestionStatus): Flow<List<Question>> {
        return questionDao.observeQuestionsByStatus(status).map { list -> list.map { it.toDomain() } }
    }

    override fun observeQuestion(questionId: String): Flow<Question?> {
        return questionDao.observeQuestionById(questionId).map { it?.toDomain() }
    }

    override fun observeAnswersForQuestion(questionId: String): Flow<List<Answer>> {
        return answerDao.observeAnswersForQuestion(questionId).map { list -> list.map { it.toDomain() } }
    }

    override fun observeAllAnswers(): Flow<List<Answer>> {
        return answerDao.observeAllAnswers().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getQuestionById(questionId: String): Question? {
        databaseSeeder.ensureSeeded()
        return questionDao.getQuestionById(questionId)?.toDomain()
    }

    override suspend fun getAnsweredQuestionsWithAnswers(courseCode: String?): List<Pair<Question, Answer?>> {
        databaseSeeder.ensureSeeded()
        val questions = if (courseCode.isNullOrBlank()) {
            questionDao.getAllAnsweredQuestions()
        } else {
            questionDao.getAnsweredQuestionsByCourse(courseCode)
        }
        return questions.map { entity ->
            val answers = answerDao.getAnswersForQuestion(entity.id)
            val bestAnswer = answers.firstOrNull { it.isApproved } ?: answers.firstOrNull()
            entity.toDomain() to bestAnswer?.toDomain()
        }
    }

    override suspend fun saveQuestion(question: Question) {
        databaseSeeder.ensureSeeded()
        val currentUid = sessionPreferences.currentUserIdFlow.first()
        val resolvedQuestion = if (question.authorId == null && currentUid != null) {
            question.copy(authorId = currentUid)
        } else {
            question
        }
        val entity = resolvedQuestion.toEntity()
        questionDao.insertQuestion(entity)
        supabaseSyncRepository.pushQuestion(entity)
    }

    override suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus) {
        questionDao.updateQuestionStatus(questionId, status)
        questionDao.getQuestionById(questionId)?.let { supabaseSyncRepository.pushQuestion(it) }
    }

    override suspend fun saveAnswer(answer: Answer) {
        databaseSeeder.ensureSeeded()
        val currentUid = sessionPreferences.currentUserIdFlow.first()
        val resolvedAnswer = if (answer.authorId == null && currentUid != null) {
            answer.copy(authorId = currentUid)
        } else {
            answer
        }
        val entity = resolvedAnswer.toEntity()
        answerDao.insertAnswer(entity)
        supabaseSyncRepository.pushAnswer(entity)
    }

    override suspend fun approveAnswer(
        answerId: String,
        questionId: String,
        updatedContent: String,
        facultyName: String
    ) {
        databaseSeeder.ensureSeeded()
        val currentUid = sessionPreferences.currentUserIdFlow.first()
        val existing = answerDao.getAnswerById(answerId)
        val savedEntity = if (existing != null) {
            existing.copy(
                content = updatedContent,
                authorName = facultyName,
                authorId = existing.authorId ?: currentUid,
                isApproved = true
            ).also { answerDao.updateAnswer(it) }
        } else {
            AnswerEntity(
                id = answerId,
                questionId = questionId,
                authorName = facultyName,
                authorId = currentUid,
                content = updatedContent,
                createdAt = System.currentTimeMillis(),
                isAiDraft = false,
                isApproved = true,
                citedSources = emptyList()
            ).also { answerDao.insertAnswer(it) }
        }
        questionDao.updateQuestionStatus(questionId, QuestionStatus.RESOLVED)
        supabaseSyncRepository.pushAnswer(savedEntity)
        questionDao.getQuestionById(questionId)?.let { supabaseSyncRepository.pushQuestion(it) }
    }

    override suspend fun ensureSeeded() {
        databaseSeeder.ensureSeeded()
    }

    override suspend fun upgradeSeedQuestionEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) {
        val seedQuestions = questionDao.getAllQuestions().filter { it.id.startsWith("seed-q-") }
        for (q in seedQuestions) {
            val remoteVector = embedFn("${q.title}\n${q.body}") ?: return
            questionDao.updateQuestionEmbedding(q.id, remoteVector, EmbeddingSpaces.REMOTE_GEMINI)
        }
    }

    private companion object EmptyPrefs : SessionPreferences {
        override val currentUserIdFlow: Flow<String?> = flowOf(null)
        override val userRoleFlow: Flow<UserRole> = flowOf(UserRole.STUDENT)
        override val accessTokenFlow: Flow<String?> = flowOf(null)
        override suspend fun getAccessToken(): String? = null
        override suspend fun getRefreshToken(): String? = null
        override suspend fun saveSession(userId: String, role: UserRole) = Unit
        override suspend fun saveAuthTokens(accessToken: String?, refreshToken: String?) = Unit
        override suspend fun clearSession() = Unit
    }
}
