package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.dao.AnnouncementDao
import com.facultyconnect.ai.data.local.dao.AnswerDao
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.dao.QuestionDao
import com.facultyconnect.ai.data.local.dao.StudyMaterialDao
import com.facultyconnect.ai.data.local.dao.SubjectDao
import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.data.remote.SupabaseAuthApi
import com.facultyconnect.ai.data.remote.SupabaseRestApi
import com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementCommentDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAnswerDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthResponseDto
import com.facultyconnect.ai.data.remote.dto.SupabaseFolderCommentDto
import com.facultyconnect.ai.data.remote.dto.SupabasePublicUserProfileDto
import com.facultyconnect.ai.data.remote.dto.SupabaseQuestionDto
import com.facultyconnect.ai.data.remote.dto.SupabaseRecoverRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseRefreshRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignInRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignUpRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseStudyMaterialDto
import com.facultyconnect.ai.data.remote.dto.SupabaseSubjectDto
import com.facultyconnect.ai.data.remote.dto.SupabaseVerifyInviteRequest
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.SyncState
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.SessionPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class SupabaseSyncRepositoryImplTest {

    @Test
    fun `blank supabase config stays in Local Offline Mode without hitting network`() = runTest {
        val fakeApi = FakeSupabaseRestApi()
        val repo = SupabaseSyncRepositoryImpl(
            supabaseUrl = "",
            supabaseAnonKey = "",
            supabaseRestApi = fakeApi,
            subjectDao = FakeSubjectDao(),
            studyMaterialDao = EmptyStudyMaterialDao(),
            questionDao = EmptyQuestionDao(),
            answerDao = EmptyAnswerDao(),
            folderCommentDao = EmptyFolderCommentDao(),
            announcementDao = FakeAnnouncementDao()
        )

        assertFalse(repo.isConfigured)
        assertEquals(SyncState.LOCAL_OFFLINE, repo.syncStatus.value.state)

        val result = repo.syncNow()
        assertTrue(result.isSuccess)
        assertEquals(SyncState.LOCAL_OFFLINE, repo.syncStatus.value.state)
        assertEquals(0, fakeApi.fetchSubjectsCalls)
    }

    @Test
    fun `configured supabase syncs local and remote subjects and announcements cleanly`() = runTest {
        val fakeApi = FakeSupabaseRestApi().apply {
            remoteSubjects += SupabaseSubjectDto(
                code = "SYS404",
                name = "Distributed Systems",
                description = "Consensus & Raft",
                createdBy = "Prof. Sharma",
                createdAt = 1_000L
            )
            remoteAnnouncements += SupabaseAnnouncementDto(
                id = "rem-ann-1",
                subjectCode = "SYS404",
                title = "Raft Lab Published",
                body = "Review leader election slides.",
                priority = "ASSIGNMENT",
                isPinned = true,
                allowStudentComments = true,
                authorName = "Prof. Sharma",
                createdAt = 2_000L
            )
        }
        val subjectDao = FakeSubjectDao().apply {
            items += SubjectEntity("CS101", "DSA", "Core DSA", "Prof. Sharma", 500L)
        }
        val announcementDao = FakeAnnouncementDao()

        val repo = SupabaseSyncRepositoryImpl(
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "anon-secret-key",
            supabaseRestApi = fakeApi,
            subjectDao = subjectDao,
            studyMaterialDao = EmptyStudyMaterialDao(),
            questionDao = EmptyQuestionDao(),
            answerDao = EmptyAnswerDao(),
            folderCommentDao = EmptyFolderCommentDao(),
            announcementDao = announcementDao
        )

        assertTrue(repo.isConfigured)
        val result = repo.syncNow()
        assertTrue(result.isSuccess)
        assertEquals(SyncState.CLOUD_SYNCED, repo.syncStatus.value.state)
        assertTrue(subjectDao.getAllSubjects().any { it.code == "SYS404" })
        assertTrue(announcementDao.getAllAnnouncements().any { it.id == "rem-ann-1" })
        assertTrue(fakeApi.pushedSubjectCodes.contains("CS101"))
    }

    @Test
    fun `http 403 error on upsert surfaces SyncState SYNC_ERROR instead of false success`() = runTest {
        val fakeApi = FakeSupabaseRestApi().apply {
            upsertSubjectsResponse = Response.error(
                403,
                "{\"message\":\"permission denied\"}".toResponseBody("application/json".toMediaType())
            )
        }
        val subjectDao = FakeSubjectDao().apply {
            items += SubjectEntity("CS101", "DSA", "Core DSA", "Prof. Sharma", 500L)
        }
        val repo = SupabaseSyncRepositoryImpl(
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "anon-secret-key",
            supabaseRestApi = fakeApi,
            subjectDao = subjectDao,
            studyMaterialDao = EmptyStudyMaterialDao(),
            questionDao = EmptyQuestionDao(),
            answerDao = EmptyAnswerDao(),
            folderCommentDao = EmptyFolderCommentDao(),
            announcementDao = FakeAnnouncementDao()
        )

        val result = repo.syncNow()
        assertTrue(result.isFailure)
        assertEquals(SyncState.SYNC_ERROR, repo.syncStatus.value.state)
    }

    @Test
    fun `normalizeSupabaseUrl strips trailing slashes and rest v1 suffix cleanly`() {
        assertEquals(
            "https://demo.supabase.co",
            SupabaseSyncRepositoryImpl.normalizeSupabaseUrl(" https://demo.supabase.co/rest/v1/ ")
        )
        assertEquals(
            "https://demo.supabase.co",
            SupabaseSyncRepositoryImpl.normalizeSupabaseUrl("https://demo.supabase.co/rest/v1")
        )
        assertEquals(
            "https://demo.supabase.co",
            SupabaseSyncRepositoryImpl.normalizeSupabaseUrl("https://demo.supabase.co///")
        )
    }

    @Test
    fun `expired user JWT receives 401, silently refreshes token, and retries sync successfully`() = runTest {
        val fakeApi = FakeSupabaseRestApi().apply {
            rejectAuthHeader = "Bearer expired-jwt"
        }
        val subjectDao = FakeSubjectDao().apply {
            items += SubjectEntity("CS101", "DSA", "Core DSA", "Prof. Sharma", 500L)
        }
        val sessionPrefs = InMemorySessionPreferences().apply {
            saveAuthTokens("expired-jwt", "refresh-tok-1")
        }
        val fakeAuthApi = RefreshingAuthApi()

        val repo = SupabaseSyncRepositoryImpl(
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo",
            supabaseRestApi = fakeApi,
            supabaseAuthApi = fakeAuthApi,
            sessionPreferences = sessionPrefs,
            subjectDao = subjectDao,
            studyMaterialDao = EmptyStudyMaterialDao(),
            questionDao = EmptyQuestionDao(),
            answerDao = EmptyAnswerDao(),
            folderCommentDao = EmptyFolderCommentDao(),
            announcementDao = FakeAnnouncementDao()
        )

        val result = repo.syncNow()
        assertTrue(result.isSuccess)
        assertEquals(SyncState.CLOUD_SYNCED, repo.syncStatus.value.state)
        assertEquals("fresh-jwt-2", sessionPrefs.getAccessToken())
        assertEquals("Bearer fresh-jwt-2", fakeApi.lastUpsertAuthHeader)
    }

    private class FakeSupabaseRestApi : SupabaseRestApi {
        var fetchSubjectsCalls = 0
        val pushedSubjectCodes = mutableListOf<String>()
        val remoteSubjects = mutableListOf<SupabaseSubjectDto>()
        val remoteAnnouncements = mutableListOf<SupabaseAnnouncementDto>()
        var upsertSubjectsResponse: Response<Unit> = Response.success(Unit)
        var rejectAuthHeader: String? = null
        var lastUpsertAuthHeader: String? = null

        override suspend fun fetchPublicUser(apiKey: String, auth: String, idFilter: String, select: String) =
            emptyList<SupabasePublicUserProfileDto>()

        override suspend fun upsertPublicUser(apiKey: String, auth: String, items: List<SupabasePublicUserProfileDto>) =
            Response.success(Unit)

        override suspend fun verifyFacultyInvite(apiKey: String, auth: String, request: SupabaseVerifyInviteRequest) =
            Response.success(false)

        override suspend fun fetchSubjects(apiKey: String, auth: String, select: String): List<SupabaseSubjectDto> {
            fetchSubjectsCalls++
            return remoteSubjects
        }

        override suspend fun upsertSubjects(apiKey: String, auth: String, items: List<SupabaseSubjectDto>): Response<Unit> {
            lastUpsertAuthHeader = auth
            if (rejectAuthHeader != null && auth == rejectAuthHeader) {
                return Response.error(
                    401,
                    "{\"message\":\"JWT expired\"}".toResponseBody("application/json".toMediaType())
                )
            }
            pushedSubjectCodes += items.map { it.code }
            return upsertSubjectsResponse
        }

        override suspend fun deleteSubject(apiKey: String, auth: String, codeFilter: String) = Response.success(Unit)
        override suspend fun fetchStudyMaterials(apiKey: String, auth: String, select: String) = emptyList<SupabaseStudyMaterialDto>()
        override suspend fun upsertStudyMaterials(apiKey: String, auth: String, items: List<SupabaseStudyMaterialDto>) = Response.success(Unit)
        override suspend fun deleteStudyMaterial(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
        override suspend fun uploadStudyMaterialFile(apiKey: String, auth: String, objectPath: String, body: RequestBody) = Response.success(Unit)
        override suspend fun fetchQuestions(apiKey: String, auth: String, select: String) = emptyList<SupabaseQuestionDto>()
        override suspend fun upsertQuestions(apiKey: String, auth: String, items: List<SupabaseQuestionDto>) = Response.success(Unit)
        override suspend fun fetchAnswers(apiKey: String, auth: String, select: String) = emptyList<SupabaseAnswerDto>()
        override suspend fun upsertAnswers(apiKey: String, auth: String, items: List<SupabaseAnswerDto>) = Response.success(Unit)
        override suspend fun fetchFolderComments(apiKey: String, auth: String, select: String) = emptyList<SupabaseFolderCommentDto>()
        override suspend fun upsertFolderComments(apiKey: String, auth: String, items: List<SupabaseFolderCommentDto>) = Response.success(Unit)
        override suspend fun fetchAnnouncements(apiKey: String, auth: String, select: String) = remoteAnnouncements
        override suspend fun upsertAnnouncements(apiKey: String, auth: String, items: List<SupabaseAnnouncementDto>) = Response.success(Unit)
        override suspend fun deleteAnnouncement(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
        override suspend fun fetchAnnouncementComments(apiKey: String, auth: String, select: String) = emptyList<SupabaseAnnouncementCommentDto>()
        override suspend fun upsertAnnouncementComments(apiKey: String, auth: String, items: List<SupabaseAnnouncementCommentDto>) = Response.success(Unit)
    }

    private class FakeSubjectDao : SubjectDao {
        val items = mutableListOf<SubjectEntity>()
        override fun observeAllSubjects(): Flow<List<SubjectEntity>> = flowOf(items)
        override suspend fun getAllSubjects(): List<SubjectEntity> = items.toList()
        override suspend fun getSubjectByCode(code: String): SubjectEntity? = items.firstOrNull { it.code == code }
        override suspend fun insertSubject(subject: SubjectEntity) {
            items.removeAll { it.code == subject.code }
            items.add(subject)
        }
        override suspend fun insertSubjects(subjects: List<SubjectEntity>) {
            subjects.forEach { insertSubject(it) }
        }
        override suspend fun deleteSubjectByCode(code: String) {
            items.removeAll { it.code == code }
        }
        override suspend fun countSubjects(): Int = items.size
    }

    private class EmptyStudyMaterialDao : StudyMaterialDao {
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
        override suspend fun countMaterials(): Int = 0
    }

    private class EmptyQuestionDao : QuestionDao {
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
        override suspend fun updateQuestionEmbedding(questionId: String, embedding: List<Float>) = Unit
        override suspend fun countQuestions(): Int = 0
    }

    private class EmptyAnswerDao : AnswerDao {
        override fun observeAnswersForQuestion(questionId: String): Flow<List<AnswerEntity>> = flowOf(emptyList())
        override fun observeAllAnswers(): Flow<List<AnswerEntity>> = flowOf(emptyList())
        override suspend fun getAnswersForQuestion(questionId: String): List<AnswerEntity> = emptyList()
        override suspend fun getAnswerById(id: String): AnswerEntity? = null
        override suspend fun insertAnswer(answer: AnswerEntity) = Unit
        override suspend fun insertAnswers(answers: List<AnswerEntity>) = Unit
        override suspend fun updateAnswer(answer: AnswerEntity) = Unit
        override suspend fun countAnswers(): Int = 0
    }

    private class EmptyFolderCommentDao : FolderCommentDao {
        override fun observeComments(subjectCode: String, folderCategory: String): Flow<List<FolderCommentEntity>> = flowOf(emptyList())
        override fun observeCommentsForSubject(subjectCode: String): Flow<List<FolderCommentEntity>> = flowOf(emptyList())
        override suspend fun insertComment(comment: FolderCommentEntity) = Unit
        override suspend fun insertComments(comments: List<FolderCommentEntity>) = Unit
        override suspend fun deleteCommentById(commentId: String) = Unit
        override suspend fun deleteCommentsBySubject(subjectCode: String) = Unit
        override suspend fun countComments(): Int = 0
    }

    private class FakeAnnouncementDao : AnnouncementDao {
        private val items = MutableStateFlow<List<AnnouncementEntity>>(emptyList())
        private val comments = MutableStateFlow<List<AnnouncementCommentEntity>>(emptyList())
        override suspend fun countAnnouncements(): Int = items.value.size
        override fun observeUnreadCount(): Flow<Int> = flowOf(0)
        override fun observeAllAnnouncements(): Flow<List<AnnouncementEntity>> = items
        override fun observeAnnouncementsBySubject(subjectCode: String): Flow<List<AnnouncementEntity>> = items
        override suspend fun getAnnouncementById(id: String): AnnouncementEntity? = items.value.firstOrNull { it.id == id }
        override suspend fun getAllAnnouncements(): List<AnnouncementEntity> = items.value
        override suspend fun insertAnnouncement(announcement: AnnouncementEntity) {
            items.value = items.value.filterNot { it.id == announcement.id } + announcement
        }
        override suspend fun insertAnnouncements(announcements: List<AnnouncementEntity>) {
            announcements.forEach { insertAnnouncement(it) }
        }
        override suspend fun deleteAnnouncementById(announcementId: String) {
            items.value = items.value.filterNot { it.id == announcementId }
        }
        override suspend fun markAsRead(announcementId: String) = Unit
        override suspend fun markAllAsRead() = Unit
        override fun observeAllComments(): Flow<List<AnnouncementCommentEntity>> = comments
        override suspend fun getCommentsForAnnouncement(announcementId: String): List<AnnouncementCommentEntity> = emptyList()
        override suspend fun getAllComments(): List<AnnouncementCommentEntity> = comments.value
        override suspend fun insertComment(comment: AnnouncementCommentEntity) {
            comments.value = comments.value.filterNot { it.id == comment.id } + comment
        }
        override suspend fun insertComments(comments: List<AnnouncementCommentEntity>) {
            comments.forEach { insertComment(it) }
        }
    }

    private class RefreshingAuthApi : SupabaseAuthApi {
        override suspend fun signUp(apiKey: String, request: SupabaseSignUpRequest) =
            Response.success(SupabaseAuthResponseDto())

        override suspend fun signInWithPassword(apiKey: String, request: SupabaseSignInRequest) =
            Response.success(SupabaseAuthResponseDto())

        override suspend fun refreshToken(apiKey: String, request: SupabaseRefreshRequest) =
            Response.success(SupabaseAuthResponseDto(accessToken = "fresh-jwt-2", refreshToken = "refresh-tok-2"))

        override suspend fun logout(apiKey: String, bearer: String) = Response.success(Unit)
        override suspend fun recoverPassword(apiKey: String, request: SupabaseRecoverRequest) = Response.success(Unit)
    }

    private class InMemorySessionPreferences : SessionPreferences {
        private val userId = MutableStateFlow<String?>(null)
        private val role = MutableStateFlow(UserRole.STUDENT)
        private val access = MutableStateFlow<String?>(null)
        private val refresh = MutableStateFlow<String?>(null)
        override val currentUserIdFlow: Flow<String?> = userId
        override val userRoleFlow: Flow<UserRole> = role
        override val accessTokenFlow: Flow<String?> = access
        override suspend fun getAccessToken(): String? = access.value
        override suspend fun getRefreshToken(): String? = refresh.value
        override suspend fun saveSession(userId: String, role: UserRole) {
            this.userId.value = userId
            this.role.value = role
        }
        override suspend fun saveAuthTokens(accessToken: String?, refreshToken: String?) {
            this.access.value = accessToken
            this.refresh.value = refreshToken
        }
        override suspend fun clearSession() {
            userId.value = null
            access.value = null
            refresh.value = null
        }
    }
}
