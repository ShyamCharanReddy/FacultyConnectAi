package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.BuildConfig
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
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthResponseDto
import com.facultyconnect.ai.data.remote.dto.SupabasePublicUserProfileDto
import com.facultyconnect.ai.data.remote.dto.SupabaseRecoverRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseRefreshRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignInRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignUpRequest
import com.facultyconnect.ai.data.remote.dto.toEntity
import com.facultyconnect.ai.data.remote.dto.toSupabaseDto
import com.facultyconnect.ai.domain.model.SyncState
import com.facultyconnect.ai.domain.model.SyncStatus
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.util.DocumentBinaryGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class SupabaseSyncRepositoryImpl @Inject constructor(
    @param:Named("supabaseUrl") private val supabaseUrl: String,
    @param:Named("supabaseAnonKey") private val supabaseAnonKey: String,
    private val supabaseRestApi: SupabaseRestApi,
    private val supabaseAuthApi: SupabaseAuthApi,
    private val sessionPreferences: SessionPreferences,
    private val subjectDao: SubjectDao,
    private val studyMaterialDao: StudyMaterialDao,
    private val questionDao: QuestionDao,
    private val answerDao: AnswerDao,
    private val folderCommentDao: FolderCommentDao,
    private val announcementDao: AnnouncementDao
) : SupabaseSyncRepository {

    constructor(
        supabaseUrl: String,
        supabaseAnonKey: String,
        supabaseRestApi: SupabaseRestApi,
        subjectDao: SubjectDao,
        studyMaterialDao: StudyMaterialDao,
        questionDao: QuestionDao,
        answerDao: AnswerDao,
        folderCommentDao: FolderCommentDao,
        announcementDao: AnnouncementDao
    ) : this(
        supabaseUrl = supabaseUrl,
        supabaseAnonKey = supabaseAnonKey,
        supabaseRestApi = supabaseRestApi,
        supabaseAuthApi = NoOpSupabaseAuthApi,
        sessionPreferences = EmptySessionPreferences,
        subjectDao = subjectDao,
        studyMaterialDao = studyMaterialDao,
        questionDao = questionDao,
        answerDao = answerDao,
        folderCommentDao = folderCommentDao,
        announcementDao = announcementDao
    )

    private val normalizedSupabaseUrl: String
        get() = normalizeSupabaseUrl(supabaseUrl)

    override val isConfigured: Boolean
        get() = (normalizedSupabaseUrl.startsWith("https://") ||
            (BuildConfig.DEBUG && normalizedSupabaseUrl.startsWith("http://"))) &&
            supabaseAnonKey.isNotBlank()

    private val _syncStatus = MutableStateFlow(
        if (isConfigured) {
            SyncStatus(
                state = SyncState.CLOUD_SYNCED,
                detail = "Supabase configured — tap pill to sync"
            )
        } else {
            SyncStatus(
                state = SyncState.LOCAL_OFFLINE,
                detail = "Local Room cache active (Supabase keys not set)"
            )
        }
    )
    override val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    override suspend fun syncNow(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            _syncStatus.value = SyncStatus(
                state = SyncState.LOCAL_OFFLINE,
                detail = "Local Room cache active (add SUPABASE_URL & SUPABASE_ANON_KEY in local.properties)"
            )
            return@withContext Result.success(Unit)
        }

        _syncStatus.value = _syncStatus.value.copy(
            state = SyncState.SYNCING,
            detail = "Syncing subjects, materials, Q&A & notices..."
        )

        try {
            // 1. Push local entities up (idempotent merge-duplicates upsert)
            val localSubjects = subjectDao.getAllSubjects()
            if (localSubjects.isNotEmpty()) {
                executeResponseWithJwtRetry("Upsert subjects") { auth ->
                    supabaseRestApi.upsertSubjects(
                        apiKey = supabaseAnonKey,
                        auth = auth,
                        items = localSubjects.map { it.toSupabaseDto() }
                    )
                }
            }

            val localMaterials = studyMaterialDao.observeAllMaterials().first()
            if (localMaterials.isNotEmpty()) {
                val dtos = localMaterials.map { mat ->
                    val uploadedUrl = uploadMaterialBinarySafely(mat)
                    mat.toSupabaseDto(storageUrl = uploadedUrl)
                }
                executeResponseWithJwtRetry("Upsert study_materials") { auth ->
                    supabaseRestApi.upsertStudyMaterials(supabaseAnonKey, auth, dtos)
                }
            }

            val localQuestions = questionDao.getAllQuestions()
            if (localQuestions.isNotEmpty()) {
                executeResponseWithJwtRetry("Upsert questions") { auth ->
                    supabaseRestApi.upsertQuestions(
                        supabaseAnonKey,
                        auth,
                        localQuestions.map { it.toSupabaseDto() }
                    )
                }
            }

            val localAnswers = answerDao.observeAllAnswers().first()
            if (localAnswers.isNotEmpty()) {
                executeResponseWithJwtRetry("Upsert answers") { auth ->
                    supabaseRestApi.upsertAnswers(
                        supabaseAnonKey,
                        auth,
                        localAnswers.map { it.toSupabaseDto() }
                    )
                }
            }

            val localFolderComments = localSubjects
                .flatMap { subject -> folderCommentDao.observeCommentsForSubject(subject.code).first() }
                .distinctBy { it.id }
            if (localFolderComments.isNotEmpty()) {
                executeResponseWithJwtRetry("Upsert folder_comments") { auth ->
                    supabaseRestApi.upsertFolderComments(
                        supabaseAnonKey,
                        auth,
                        localFolderComments.map { it.toSupabaseDto() }
                    )
                }
            }

            val localAnnouncements = announcementDao.getAllAnnouncements()
            if (localAnnouncements.isNotEmpty()) {
                executeResponseWithJwtRetry("Upsert announcements") { auth ->
                    supabaseRestApi.upsertAnnouncements(
                        supabaseAnonKey,
                        auth,
                        localAnnouncements.map { it.toSupabaseDto() }
                    )
                }
            }

            val localAnnouncementComments = announcementDao.getAllComments()
            if (localAnnouncementComments.isNotEmpty()) {
                executeResponseWithJwtRetry("Upsert announcement_comments") { auth ->
                    supabaseRestApi.upsertAnnouncementComments(
                        supabaseAnonKey,
                        auth,
                        localAnnouncementComments.map { it.toSupabaseDto() }
                    )
                }
            }

            // 2. Pull remote rows & merge into local Room SSOT (respecting parent->child FK order)
            val remoteSubjects = executeWithJwtRetry { auth ->
                supabaseRestApi.fetchSubjects(supabaseAnonKey, auth)
            }
            remoteSubjects.forEach { subjectDao.insertSubject(it.toEntity()) }

            val remoteMaterials = executeWithJwtRetry { auth ->
                supabaseRestApi.fetchStudyMaterials(supabaseAnonKey, auth)
            }
            remoteMaterials.forEach { dto ->
                val existing = studyMaterialDao.getMaterialById(dto.id)
                studyMaterialDao.insertMaterial(
                    dto.toEntity().copy(isDownloaded = existing?.isDownloaded ?: false)
                )
            }

            val remoteQuestions = executeWithJwtRetry { auth ->
                supabaseRestApi.fetchQuestions(supabaseAnonKey, auth)
            }
            remoteQuestions.forEach { questionDao.insertQuestion(it.toEntity()) }
            val knownQuestionIds = (localQuestions.map { it.id } + remoteQuestions.map { it.id }).toSet()

            val remoteAnswers = executeWithJwtRetry { auth ->
                supabaseRestApi.fetchAnswers(supabaseAnonKey, auth)
            }
            remoteAnswers
                .filter { it.questionId in knownQuestionIds }
                .forEach { answerDao.insertAnswer(it.toEntity()) }

            val remoteFolderComments = executeWithJwtRetry { auth ->
                supabaseRestApi.fetchFolderComments(supabaseAnonKey, auth)
            }
            remoteFolderComments.forEach { folderCommentDao.insertComment(it.toEntity()) }

            val remoteAnnouncements = executeWithJwtRetry { auth ->
                supabaseRestApi.fetchAnnouncements(supabaseAnonKey, auth)
            }
            val mergedAnnouncements = remoteAnnouncements.map { dto ->
                val existing = announcementDao.getAnnouncementById(dto.id)
                dto.toEntity(existingIsRead = existing?.isReadByStudent ?: false)
            }
            if (mergedAnnouncements.isNotEmpty()) {
                announcementDao.insertAnnouncements(mergedAnnouncements)
            }
            val knownAnnouncementIds =
                (localAnnouncements.map { it.id } + remoteAnnouncements.map { it.id }).toSet()

            val remoteAnnouncementComments = executeWithJwtRetry { auth ->
                supabaseRestApi.fetchAnnouncementComments(supabaseAnonKey, auth)
            }.filter { it.announcementId in knownAnnouncementIds }
            if (remoteAnnouncementComments.isNotEmpty()) {
                announcementDao.insertComments(remoteAnnouncementComments.map { it.toEntity() })
            }

            val now = System.currentTimeMillis()
            _syncStatus.value = SyncStatus(
                state = SyncState.CLOUD_SYNCED,
                detail = "Cloud Synced with Supabase",
                lastSyncedAtMs = now
            )
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            _syncStatus.value = SyncStatus(
                state = SyncState.SYNC_ERROR,
                detail = "Sync offline/failed (${e.message ?: "Network unavailable"})",
                lastSyncedAtMs = _syncStatus.value.lastSyncedAtMs
            )
            Result.failure(e)
        }
    }

    override suspend fun pushSubject(subject: SubjectEntity) {
        safePush("Subject synced") { auth ->
            supabaseRestApi.upsertSubjects(supabaseAnonKey, auth, listOf(subject.toSupabaseDto()))
        }
    }

    override suspend fun deleteRemoteSubject(code: String) {
        safePush("Subject deleted remotely") { auth ->
            supabaseRestApi.deleteSubject(supabaseAnonKey, auth, "eq.$code")
        }
    }

    override suspend fun pushStudyMaterial(material: StudyMaterialEntity) {
        safePush("Material synced") { auth ->
            val storageUrl = uploadMaterialBinarySafely(material)
            supabaseRestApi.upsertStudyMaterials(
                supabaseAnonKey,
                auth,
                listOf(material.toSupabaseDto(storageUrl = storageUrl))
            )
        }
    }

    override suspend fun deleteRemoteStudyMaterial(id: String) {
        safePush("Material deleted remotely") { auth ->
            supabaseRestApi.deleteStudyMaterial(supabaseAnonKey, auth, "eq.$id")
        }
    }

    override suspend fun pushQuestion(question: QuestionEntity) {
        safePush("Question synced") { auth ->
            supabaseRestApi.upsertQuestions(supabaseAnonKey, auth, listOf(question.toSupabaseDto()))
        }
    }

    override suspend fun pushAnswer(answer: AnswerEntity) {
        safePush("Answer synced") { auth ->
            supabaseRestApi.upsertAnswers(supabaseAnonKey, auth, listOf(answer.toSupabaseDto()))
        }
    }

    override suspend fun pushFolderComment(comment: FolderCommentEntity) {
        safePush("Comment synced") { auth ->
            supabaseRestApi.upsertFolderComments(supabaseAnonKey, auth, listOf(comment.toSupabaseDto()))
        }
    }

    override suspend fun pushAnnouncement(announcement: AnnouncementEntity) {
        safePush("Announcement synced") { auth ->
            supabaseRestApi.upsertAnnouncements(
                supabaseAnonKey,
                auth,
                listOf(announcement.toSupabaseDto())
            )
        }
    }

    override suspend fun deleteRemoteAnnouncement(id: String) {
        safePush("Announcement deleted remotely") { auth ->
            supabaseRestApi.deleteAnnouncement(supabaseAnonKey, auth, "eq.$id")
        }
    }

    override suspend fun pushAnnouncementComment(comment: AnnouncementCommentEntity) {
        safePush("Announcement reply synced") { auth ->
            supabaseRestApi.upsertAnnouncementComments(
                supabaseAnonKey,
                auth,
                listOf(comment.toSupabaseDto())
            )
        }
    }

    override suspend fun pushPublicUserProfile(
        id: String,
        fullName: String,
        email: String,
        role: String,
        departmentOrCourse: String,
        createdAt: Long,
        bearerToken: String?
    ) {
        if (!isConfigured) return
        val dto = SupabasePublicUserProfileDto(
            id = id,
            fullName = fullName,
            email = email,
            passwordHash = "supabase_auth",
            role = role,
            departmentOrCourse = departmentOrCourse,
            createdAt = createdAt
        )
        val explicitBearer = bearerToken?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }
        withContext(Dispatchers.IO) {
            runCatching {
                if (explicitBearer != null) {
                    supabaseRestApi.upsertPublicUser(supabaseAnonKey, explicitBearer, listOf(dto))
                } else {
                    executeResponseWithJwtRetry("Upsert user profile") { auth ->
                        supabaseRestApi.upsertPublicUser(supabaseAnonKey, auth, listOf(dto))
                    }
                }
            }
        }
    }

    private suspend fun activeBearerHeader(): String {
        val jwt = sessionPreferences.getAccessToken()?.takeIf { it.isNotBlank() }
        return "Bearer ${jwt ?: supabaseAnonKey}"
    }

    private suspend fun tryRefreshAccessToken(): String? {
        val refreshToken = sessionPreferences.getRefreshToken()?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val response = supabaseAuthApi.refreshToken(
                apiKey = supabaseAnonKey,
                request = SupabaseRefreshRequest(refreshToken = refreshToken)
            )
            if (response.isSuccessful) {
                val body = response.body()
                val newAccess = body?.accessToken?.takeIf { it.isNotBlank() } ?: return@runCatching null
                val newRefresh = body.refreshToken?.takeIf { it.isNotBlank() } ?: refreshToken
                sessionPreferences.saveAuthTokens(newAccess, newRefresh)
                newAccess
            } else {
                null
            }
        }.getOrNull()
    }

    private suspend fun <T> executeWithJwtRetry(block: suspend (authHeader: String) -> T): T {
        val initialAuth = activeBearerHeader()
        return try {
            block(initialAuth)
        } catch (httpEx: HttpException) {
            if (httpEx.code() == 401 && initialAuth != "Bearer $supabaseAnonKey") {
                val refreshed = tryRefreshAccessToken()
                if (refreshed != null) {
                    return block("Bearer $refreshed")
                }
            }
            throw httpEx
        }
    }

    private suspend fun executeResponseWithJwtRetry(
        operation: String,
        block: suspend (authHeader: String) -> Response<Unit>
    ) {
        val initialAuth = activeBearerHeader()
        var response = block(initialAuth)
        if (response.code() == 401 && initialAuth != "Bearer $supabaseAnonKey") {
            val refreshed = tryRefreshAccessToken()
            if (refreshed != null) {
                response = block("Bearer $refreshed")
            }
        }
        requireSuccess(response, operation)
    }

    private suspend fun uploadMaterialBinarySafely(material: StudyMaterialEntity): String? {
        return try {
            val bytes = DocumentBinaryGenerator.generateBytesForMaterial(
                fileExtension = material.fileExtension,
                title = material.title,
                subtitle = "${material.subjectCode} • ${material.folderCategory}",
                bodyText = material.contentBody
            )
            val safeFileName = material.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val objectPath = "${material.id}/$safeFileName"
            val requestBody = bytes.toRequestBody(material.mimeType.toMediaTypeOrNull())
            val authHeader = activeBearerHeader()
            var resp = supabaseRestApi.uploadStudyMaterialFile(
                apiKey = supabaseAnonKey,
                auth = authHeader,
                objectPath = objectPath,
                body = requestBody
            )
            if (resp.code() == 401 && authHeader != "Bearer $supabaseAnonKey") {
                val refreshed = tryRefreshAccessToken()
                if (refreshed != null) {
                    resp = supabaseRestApi.uploadStudyMaterialFile(
                        apiKey = supabaseAnonKey,
                        auth = "Bearer $refreshed",
                        objectPath = objectPath,
                        body = requestBody
                    )
                }
            }
            if (resp.isSuccessful) {
                "$normalizedSupabaseUrl/storage/v1/object/public/study-materials/$objectPath"
            } else {
                null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun safePush(
        successLabel: String,
        block: suspend (authHeader: String) -> Response<Unit>
    ) {
        if (!isConfigured) return
        withContext(Dispatchers.IO) {
            try {
                executeResponseWithJwtRetry(successLabel, block)
                _syncStatus.value = SyncStatus(
                    state = SyncState.CLOUD_SYNCED,
                    detail = successLabel,
                    lastSyncedAtMs = System.currentTimeMillis()
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _syncStatus.value = _syncStatus.value.copy(
                    state = SyncState.SYNC_ERROR,
                    detail = e.message ?: "Queued locally (cloud unreachable)"
                )
            }
        }
    }

    private fun requireSuccess(response: Response<Unit>, operation: String) {
        if (!response.isSuccessful) {
            error("$operation failed (HTTP ${response.code()})")
        }
    }

    companion object {
        fun normalizeSupabaseUrl(rawUrl: String): String =
            rawUrl.trim().trimEnd('/').removeSuffix("/rest/v1").trimEnd('/')

        private object NoOpSupabaseAuthApi : SupabaseAuthApi {
            override suspend fun signUp(apiKey: String, request: SupabaseSignUpRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun signInWithPassword(apiKey: String, request: SupabaseSignInRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun refreshToken(apiKey: String, request: SupabaseRefreshRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun logout(apiKey: String, bearer: String) =
                Response.success(Unit)

            override suspend fun recoverPassword(apiKey: String, request: SupabaseRecoverRequest) =
                Response.success(Unit)
        }

        private object EmptySessionPreferences : SessionPreferences {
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
}
