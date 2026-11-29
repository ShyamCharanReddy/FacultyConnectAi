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
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QuestionRepositoryImpl @Inject constructor(
    private val questionDao: QuestionDao,
    private val answerDao: AnswerDao,
    private val databaseSeeder: DatabaseSeeder,
    private val supabaseSyncRepository: SupabaseSyncRepository
) : QuestionRepository {

    constructor(
        questionDao: QuestionDao,
        answerDao: AnswerDao,
        databaseSeeder: DatabaseSeeder
    ) : this(questionDao, answerDao, databaseSeeder, NoOpSupabaseSyncRepository)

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
        val entity = question.toEntity()
        questionDao.insertQuestion(entity)
        supabaseSyncRepository.pushQuestion(entity)
    }

    override suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus) {
        questionDao.updateQuestionStatus(questionId, status)
        questionDao.getQuestionById(questionId)?.let { supabaseSyncRepository.pushQuestion(it) }
    }

    override suspend fun saveAnswer(answer: Answer) {
        databaseSeeder.ensureSeeded()
        val entity = answer.toEntity()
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
        val existing = answerDao.getAnswerById(answerId)
        val savedEntity = if (existing != null) {
            existing.copy(
                content = updatedContent,
                authorName = facultyName,
                isApproved = true
            ).also { answerDao.updateAnswer(it) }
        } else {
            AnswerEntity(
                id = answerId,
                questionId = questionId,
                authorName = facultyName,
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
            questionDao.updateQuestionEmbedding(q.id, remoteVector)
        }
    }
}
