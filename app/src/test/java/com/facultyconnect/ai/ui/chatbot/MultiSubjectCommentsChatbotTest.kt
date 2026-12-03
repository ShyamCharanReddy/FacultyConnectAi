package com.facultyconnect.ai.ui.chatbot

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.AnnouncementDao
import com.facultyconnect.ai.data.local.dao.AnswerDao
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.dao.LectureChunkDao
import com.facultyconnect.ai.data.local.dao.QuestionDao
import com.facultyconnect.ai.data.local.dao.StudentQueryLogDao
import com.facultyconnect.ai.data.local.dao.StudyMaterialDao
import com.facultyconnect.ai.data.local.dao.SubjectDao
import com.facultyconnect.ai.data.local.dao.UserDao
import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.LectureChunkEntity
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.data.local.entity.UserEntity
import com.facultyconnect.ai.data.repository.FolderCommentRepositoryImpl
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.StudentQueryLog
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.model.User
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.EmbeddingResult
import com.facultyconnect.ai.domain.repository.GeneratedTextResult
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.usecase.SearchLectureContextUseCase
import com.facultyconnect.ai.util.VectorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MultiSubjectCommentsChatbotTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `FolderCommentRepositoryImpl stores emoji and image comments per subject folder and supports delete`() = runTest {
        val commentDao = FakeFolderCommentDao()
        val repo = FolderCommentRepositoryImpl(commentDao, createNoOpSeeder())

        val created = repo.addComment(
            subjectCode = "CS101",
            folderCategory = "UNIT_2",
            authorName = "Aarav Verma",
            authorRole = UserRole.STUDENT,
            messageText = "AVL LR rotation makes sense now! 💡👍",
            imageUri = "/data/user/0/com.facultyconnect.ai/files/comment_images/img_1.jpg"
        ).getOrThrow()

        val comments = repo.observeComments("CS101", "UNIT_2").first()
        assertEquals(1, comments.size)
        assertEquals("AVL LR rotation makes sense now! 💡👍", comments.first().messageText)
        assertEquals(UserRole.STUDENT, comments.first().authorRole)
        assertTrue(comments.first().imageUri?.endsWith("img_1.jpg") == true)

        repo.deleteComment(created.id)
        assertTrue(repo.observeComments("CS101", "UNIT_2").first().isEmpty())
    }

    @Test
    fun `FloatingAiChatbotViewModel retrieves grounded chunks, logs query for struggle report, and clears chat`() = runTest {
        val subjectRepo = FakeSubjectRepository(
            listOf(
                Subject("CS101", "Data Structures"),
                Subject("CSE226", "Android App Deployment")
            )
        )
        val lectureRepo = FakeLectureRepo(
            listOf(
                LectureChunk(
                    id = "c1",
                    courseCode = "CSE226",
                    lectureTitle = "Unit 1 • Unit1_Compose_State.pptx",
                    content = "State hoisting moves state to the caller.",
                    embedding = VectorUtils.generateDeterministicEmbedding("State hoisting moves state to the caller.")
                )
            )
        )
        val aiRepo = FakeChatAiRepo()
        val logRepo = RecordingQueryLogRepository()
        val authRepo = FakeAuthRepo(
            User("u1", "Aarav Verma", "student@facultyconnect.edu", UserRole.STUDENT)
        )
        val sync = object : SeedSynchronizer {
            override suspend fun ensureReady() = Unit
        }
        val searchUseCase = SearchLectureContextUseCase(lectureRepo, aiRepo, sync)

        val viewModel = FloatingAiChatbotViewModel(
            subjectRepository = subjectRepo,
            searchLectureContextUseCase = searchUseCase,
            aiRepository = aiRepo,
            queryLogRepository = logRepo,
            authRepository = authRepo,
            seedSynchronizer = sync
        )

        viewModel.selectSubjectFilter("CSE226")
        viewModel.sendMessage("Explain state hoisting in Unit 1 slides")

        val state = viewModel.uiState.first { it.messages.size >= 3 }
        assertEquals(3, state.messages.size)
        assertTrue(state.messages.last().citedSources.any { it.contains("CSE226") })

        assertEquals(1, logRepo.recordedLogs.size)
        assertEquals("CSE226", logRepo.recordedLogs.first().subjectCode)
        assertEquals("Aarav Verma", logRepo.recordedLogs.first().studentName)

        viewModel.clearChat()
        val cleared = viewModel.uiState.first { it.messages.size == 1 }
        assertEquals("welcome", cleared.messages.first().id)
    }

    private fun createNoOpSeeder(): DatabaseSeeder = DatabaseSeeder(
        lectureChunkDao = object : LectureChunkDao {
            override fun observeAllChunks(): Flow<List<LectureChunkEntity>> = flowOf(emptyList())
            override fun observeChunksByCourse(courseCode: String): Flow<List<LectureChunkEntity>> = flowOf(emptyList())
            override suspend fun getAllChunks(): List<LectureChunkEntity> = emptyList()
            override suspend fun getChunksByCourse(courseCode: String): List<LectureChunkEntity> = emptyList()
            override suspend fun insertChunk(chunk: LectureChunkEntity) = Unit
            override suspend fun insertChunks(chunks: List<LectureChunkEntity>) = Unit
            override suspend fun updateChunkEmbedding(chunkId: String, embedding: List<Float>, embeddingSpace: String) = Unit
            override suspend fun deleteChunksByMaterialId(materialId: String) = Unit
            override suspend fun deleteChunksByCourse(courseCode: String) = Unit
            override suspend fun countChunks(): Int = 1
        },
        questionDao = object : QuestionDao {
            override fun observeAllQuestions(): Flow<List<QuestionEntity>> = flowOf(emptyList())
            override fun observeQuestionsByStatus(status: QuestionStatus): Flow<List<QuestionEntity>> = flowOf(emptyList())
            override fun observeQuestionById(id: String): Flow<QuestionEntity?> = flowOf(null)
            override suspend fun getQuestionById(id: String): QuestionEntity? = null
            override suspend fun getAllQuestions(): List<QuestionEntity> = emptyList()
            override suspend fun getAnsweredQuestionsByCourse(courseCode: String): List<QuestionEntity> = emptyList()
            override suspend fun getAllAnsweredQuestions(): List<QuestionEntity> = emptyList()
            override suspend fun insertQuestion(question: QuestionEntity) = Unit
            override suspend fun insertQuestions(questions: List<QuestionEntity>) = Unit
            override suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus) = Unit
            override suspend fun updateQuestionEmbedding(questionId: String, embedding: List<Float>, embeddingSpace: String) = Unit
            override suspend fun deleteQuestionById(questionId: String) = Unit
            override suspend fun countQuestions(): Int = 1
        },
        answerDao = object : AnswerDao {
            override fun observeAnswersForQuestion(questionId: String): Flow<List<AnswerEntity>> = flowOf(emptyList())
            override fun observeAllAnswers(): Flow<List<AnswerEntity>> = flowOf(emptyList())
            override suspend fun getAnswersForQuestion(questionId: String): List<AnswerEntity> = emptyList()
            override suspend fun getAnswerById(id: String): AnswerEntity? = null
            override suspend fun insertAnswer(answer: AnswerEntity) = Unit
            override suspend fun insertAnswers(answers: List<AnswerEntity>) = Unit
            override suspend fun updateAnswer(answer: AnswerEntity) = Unit
            override suspend fun deleteAnswerById(answerId: String) = Unit
            override suspend fun countAnswers(): Int = 1
        },
        userDao = object : UserDao {
            override suspend fun insertUser(user: UserEntity): Long = 1L
            override suspend fun upsertUser(user: UserEntity): Long = 1L
            override suspend fun insertUsers(users: List<UserEntity>) = Unit
            override suspend fun getUserByEmail(email: String): UserEntity? = null
            override suspend fun getUserById(id: String): UserEntity? = null
            override fun observeUserById(id: String): Flow<UserEntity?> = flowOf(null)
            override suspend fun countUsers(): Int = 1
        },
        subjectDao = object : SubjectDao {
            override fun observeAllSubjects(): Flow<List<SubjectEntity>> = flowOf(emptyList())
            override suspend fun getAllSubjects(): List<SubjectEntity> = emptyList()
            override suspend fun getSubjectByCode(code: String): SubjectEntity? = null
            override suspend fun insertSubject(subject: SubjectEntity) = Unit
            override suspend fun insertSubjects(subjects: List<SubjectEntity>) = Unit
            override suspend fun deleteSubjectByCode(code: String) = Unit
            override suspend fun countSubjects(): Int = 1
        },
        studyMaterialDao = object : StudyMaterialDao {
            override fun observeAllMaterials(): Flow<List<StudyMaterialEntity>> = flowOf(emptyList())
            override fun observeMaterialsBySubject(subjectCode: String): Flow<List<StudyMaterialEntity>> = flowOf(emptyList())
            override fun observeMaterialsBySubjectAndFolder(subjectCode: String, folderCategory: String): Flow<List<StudyMaterialEntity>> = flowOf(emptyList())
            override suspend fun getMaterialsBySubject(subjectCode: String): List<StudyMaterialEntity> = emptyList()
            override suspend fun getMaterialsBySubjectAndFolder(subjectCode: String, folderCategory: String): List<StudyMaterialEntity> = emptyList()
            override suspend fun getMaterialById(id: String): StudyMaterialEntity? = null
            override suspend fun insertMaterial(material: StudyMaterialEntity) = Unit
            override suspend fun insertMaterials(materials: List<StudyMaterialEntity>) = Unit
            override suspend fun updateMaterial(material: StudyMaterialEntity) = Unit
            override suspend fun deleteMaterialById(id: String) = Unit
            override suspend fun deleteMaterialsBySubject(subjectCode: String) = Unit
            override suspend fun updateDownloadedState(materialId: String, downloaded: Boolean) = Unit
            override suspend fun countMaterials(): Int = 1
        },
        folderCommentDao = object : FolderCommentDao {
            override fun observeComments(subjectCode: String, folderCategory: String): Flow<List<FolderCommentEntity>> = flowOf(emptyList())
            override fun observeCommentsForSubject(subjectCode: String): Flow<List<FolderCommentEntity>> = flowOf(emptyList())
            override suspend fun insertComment(comment: FolderCommentEntity) = Unit
            override suspend fun insertComments(comments: List<FolderCommentEntity>) = Unit
            override suspend fun deleteCommentById(commentId: String) = Unit
            override suspend fun deleteCommentsBySubject(subjectCode: String) = Unit
            override suspend fun countComments(): Int = 1
        },
        studentQueryLogDao = object : StudentQueryLogDao {
            override fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLogEntity>> = flowOf(emptyList())
            override suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLogEntity> = emptyList()
            override suspend fun getAllLogs(): List<StudentQueryLogEntity> = emptyList()
            override suspend fun insertLog(log: StudentQueryLogEntity) = Unit
            override suspend fun insertLogs(logs: List<StudentQueryLogEntity>) = Unit
            override suspend fun countLogs(): Int = 1
        },
        announcementDao = object : AnnouncementDao {
            override suspend fun countAnnouncements(): Int = 1
            override fun observeUnreadCount(): Flow<Int> = flowOf(0)
            override fun observeAllAnnouncements(): Flow<List<AnnouncementEntity>> = flowOf(emptyList())
            override fun observeAnnouncementsBySubject(subjectCode: String): Flow<List<AnnouncementEntity>> = flowOf(emptyList())
            override suspend fun getAnnouncementById(id: String): AnnouncementEntity? = null
            override suspend fun getAllAnnouncements(): List<AnnouncementEntity> = emptyList()
            override suspend fun insertAnnouncement(announcement: AnnouncementEntity) = Unit
            override suspend fun insertAnnouncements(announcements: List<AnnouncementEntity>) = Unit
            override suspend fun deleteAnnouncementById(announcementId: String) = Unit
            override suspend fun markAsRead(announcementId: String) = Unit
            override suspend fun markAllAsRead() = Unit
            override fun observeAllComments(): Flow<List<AnnouncementCommentEntity>> = flowOf(emptyList())
            override suspend fun getCommentsForAnnouncement(announcementId: String): List<AnnouncementCommentEntity> = emptyList()
            override suspend fun getAllComments(): List<AnnouncementCommentEntity> = emptyList()
            override suspend fun insertComment(comment: AnnouncementCommentEntity) = Unit
            override suspend fun insertComments(comments: List<AnnouncementCommentEntity>) = Unit
            override suspend fun deleteCommentById(commentId: String) = Unit
        }
    )

    private class FakeFolderCommentDao : FolderCommentDao {
        private val items = MutableStateFlow<List<FolderCommentEntity>>(emptyList())

        override fun observeComments(subjectCode: String, folderCategory: String): Flow<List<FolderCommentEntity>> =
            items.map { list -> list.filter { it.subjectCode == subjectCode && it.folderCategory == folderCategory } }

        override fun observeCommentsForSubject(subjectCode: String): Flow<List<FolderCommentEntity>> =
            items.map { list -> list.filter { it.subjectCode == subjectCode } }

        override suspend fun insertComment(comment: FolderCommentEntity) {
            items.value = items.value + comment
        }

        override suspend fun insertComments(comments: List<FolderCommentEntity>) {
            items.value = items.value + comments
        }

        override suspend fun deleteCommentById(commentId: String) {
            items.value = items.value.filterNot { it.id == commentId }
        }

        override suspend fun deleteCommentsBySubject(subjectCode: String) {
            items.value = items.value.filterNot { it.subjectCode == subjectCode }
        }

        override suspend fun countComments(): Int = items.value.size
    }

    private class FakeSubjectRepository(initial: List<Subject>) : SubjectRepository {
        private val flow = MutableStateFlow(initial)
        override fun observeAllSubjects(): Flow<List<Subject>> = flow
        override suspend fun getAllSubjects(): List<Subject> = flow.value
        override suspend fun createSubject(code: String, name: String, description: String, createdBy: String): Result<Subject> =
            Result.success(Subject(code, name, description, createdBy))
        override suspend fun deleteSubject(code: String): Result<Unit> = Result.success(Unit)
        override suspend fun ensureSeeded() = Unit
    }

    private class FakeLectureRepo(private val items: List<LectureChunk>) : LectureRepository {
        override fun observeLectureChunks(courseCode: String?): Flow<List<LectureChunk>> = flowOf(items)
        override suspend fun getLectureChunks(courseCode: String?): List<LectureChunk> = items
        override suspend fun ingestLectureNotes(courseCode: String, lectureTitle: String, rawNotes: String, materialId: String?): List<LectureChunk> = emptyList()
        override suspend fun deleteChunksByMaterialId(materialId: String) = Unit
        override suspend fun deleteChunksByCourse(courseCode: String) = Unit
        override suspend fun searchRelevantChunks(queryEmbedding: List<Float>, courseCode: String, topK: Int): List<ScoredLectureChunk> =
            items.filter { courseCode.isBlank() || it.courseCode == courseCode }
                .map { ScoredLectureChunk(it, VectorUtils.cosineSimilarity(queryEmbedding, it.embedding)) }
                .sortedByDescending { it.score }
                .take(topK)
        override suspend fun ensureSeeded() = Unit
        override suspend fun upgradeSeedChunkEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) = Unit
    }

    private class FakeChatAiRepo : AiRepository {
        override val isApiKeyConfigured: Boolean = false
        override suspend fun embedText(text: String, isDocument: Boolean): EmbeddingResult =
            EmbeddingResult(VectorUtils.generateDeterministicEmbedding(text), false)
        override suspend fun tryRemoteEmbedOnly(text: String, isDocument: Boolean): List<Float>? = null
        override suspend fun generateAcademicFirstDraft(questionTitle: String, questionBody: String, lectureChunks: List<LectureChunk>): Result<GeneratedTextResult> =
            Result.success(GeneratedTextResult("Grounded reply: ${lectureChunks.firstOrNull()?.content.orEmpty()}", false))
        override suspend fun refineFacultyDraft(questionTitle: String, questionBody: String, currentDraft: String, instruction: String, lectureChunks: List<LectureChunk>): Result<GeneratedTextResult> =
            Result.success(GeneratedTextResult(currentDraft, false))
        override suspend fun generateStruggleReportAnalysis(systemPrompt: String, analyticsPrompt: String): Result<GeneratedTextResult> =
            Result.success(GeneratedTextResult("", false))
    }

    private class RecordingQueryLogRepository : QueryLogRepository {
        val recordedLogs = mutableListOf<StudentQueryLog>()
        override fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLog>> = flowOf(emptyList())
        override suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLog> = recordedLogs
        override suspend fun getAllLogs(): List<StudentQueryLog> = recordedLogs
        override suspend fun logQuery(
            subjectCode: String,
            studentName: String,
            queryText: String,
            matchedLectureTitle: String?,
            similarityScore: Float,
            isQuestionSubmission: Boolean
        ) {
            recordedLogs.add(
                StudentQueryLog(
                    id = "log-${recordedLogs.size + 1}",
                    subjectCode = subjectCode,
                    studentName = studentName,
                    queryText = queryText,
                    matchedLectureTitle = matchedLectureTitle,
                    similarityScore = similarityScore,
                    isQuestionSubmission = isQuestionSubmission
                )
            )
        }
    }

    private class FakeAuthRepo(private val user: User) : AuthRepository {
        override val currentUserIdFlow: Flow<String?> = flowOf(user.id)
        override val currentUserFlow: Flow<User?> = flowOf(user)
        override suspend fun register(
            fullName: String,
            email: String,
            password: String,
            role: UserRole,
            departmentOrCourse: String,
            facultyInviteCode: String
        ): Result<User> = Result.success(user)
        override suspend fun login(email: String, password: String): Result<User> = Result.success(user)
        override suspend fun sendPasswordReset(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun logout() = Unit
        override suspend fun deleteAccount(): Result<Unit> = Result.success(Unit)
    }
}
