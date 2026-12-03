package com.facultyconnect.ai.data.repository

import android.content.Context
import androidx.core.net.toUri
import com.facultyconnect.ai.BuildConfig
import com.facultyconnect.ai.data.local.dao.AnnouncementDao
import com.facultyconnect.ai.data.local.dao.AnswerDao
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.dao.QuestionDao
import com.facultyconnect.ai.data.local.dao.StudentQueryLogDao
import com.facultyconnect.ai.data.local.dao.StudyMaterialDao
import com.facultyconnect.ai.data.local.dao.SubjectDao
import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.data.remote.SupabaseAuthApi
import com.facultyconnect.ai.data.remote.SupabaseRestApi
import com.facultyconnect.ai.data.remote.TokenRefreshManager
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthResponseDto
import com.facultyconnect.ai.data.remote.dto.SupabasePublicUserProfileDto
import com.facultyconnect.ai.data.remote.dto.SupabaseRecoverRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseRefreshRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignInRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignUpRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseStudyMaterialDto
import com.facultyconnect.ai.data.remote.dto.toEntity
import com.facultyconnect.ai.data.remote.dto.toSupabaseDto
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.SyncState
import com.facultyconnect.ai.domain.model.SyncStatus
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.util.DocumentBinaryGenerator
import com.facultyconnect.ai.util.DocumentTextExtractor
import com.facultyconnect.ai.util.runSuspendCatching
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Response
import java.io.File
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
    private val tokenRefreshManager: TokenRefreshManager,
    private val subjectDao: SubjectDao,
    private val studyMaterialDao: StudyMaterialDao,
    private val questionDao: QuestionDao,
    private val answerDao: AnswerDao,
    private val folderCommentDao: FolderCommentDao,
    private val announcementDao: AnnouncementDao,
    private val lectureRepository: LectureRepository?,
    private val studentQueryLogDao: StudentQueryLogDao?,
    @param:ApplicationContext private val appContext: Context?
) : SupabaseSyncRepository {

    constructor(
        supabaseUrl: String,
        supabaseAnonKey: String,
        supabaseRestApi: SupabaseRestApi,
        supabaseAuthApi: SupabaseAuthApi,
        sessionPreferences: SessionPreferences,
        subjectDao: SubjectDao,
        studyMaterialDao: StudyMaterialDao,
        questionDao: QuestionDao,
        answerDao: AnswerDao,
        folderCommentDao: FolderCommentDao,
        announcementDao: AnnouncementDao,
        studentQueryLogDao: StudentQueryLogDao? = null
    ) : this(
        supabaseUrl = supabaseUrl,
        supabaseAnonKey = supabaseAnonKey,
        supabaseRestApi = supabaseRestApi,
        supabaseAuthApi = supabaseAuthApi,
        sessionPreferences = sessionPreferences,
        tokenRefreshManager = TokenRefreshManager(supabaseAuthApi, sessionPreferences, supabaseAnonKey),
        subjectDao = subjectDao,
        studyMaterialDao = studyMaterialDao,
        questionDao = questionDao,
        answerDao = answerDao,
        folderCommentDao = folderCommentDao,
        announcementDao = announcementDao,
        lectureRepository = null,
        studentQueryLogDao = studentQueryLogDao,
        appContext = null
    )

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
        tokenRefreshManager = TokenRefreshManager(NoOpSupabaseAuthApi, EmptySessionPreferences, supabaseAnonKey),
        subjectDao = subjectDao,
        studyMaterialDao = studyMaterialDao,
        questionDao = questionDao,
        answerDao = answerDao,
        folderCommentDao = folderCommentDao,
        announcementDao = announcementDao,
        lectureRepository = null,
        studentQueryLogDao = null,
        appContext = null
    )

    private val syncMutex = Mutex()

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

        syncMutex.withLock {
            _syncStatus.value = _syncStatus.value.copy(
                state = SyncState.SYNCING,
                detail = "Syncing subjects, materials, Q&A & notices..."
            )

            try {
                val isFaculty = sessionPreferences.userRoleFlow.first() == UserRole.FACULTY
                val currentUserId = sessionPreferences.currentUserIdFlow.first()

                // 1. Push local entities up (role-gated & ownership-filtered so students never 401/403)
                val localSubjects = subjectDao.getAllSubjects()
                val localMaterials = studyMaterialDao.observeAllMaterials().first()
                val localQuestions = questionDao.getAllQuestions()
                val localAnnouncements = announcementDao.getAllAnnouncements()

                val referencedSubjectCodes = (
                    localMaterials.filter { !it.id.startsWith("seed-") }.map { it.subjectCode } +
                        localQuestions.filter { !it.id.startsWith("seed-") }.map { it.courseCode } +
                        localAnnouncements.filter { !it.id.startsWith("seed-") && it.subjectCode != "ALL" }
                            .map { it.subjectCode }
                    ).toSet()

                val pushedSubjectCodes = if (isFaculty && localSubjects.isNotEmpty()) {
                    val pushable = localSubjects
                        .filter { it.code !in SEED_SUBJECT_CODES || it.code in referencedSubjectCodes }
                        .ifEmpty { localSubjects }
                    executeResponseWithJwtRetry("Upsert subjects") { auth ->
                        supabaseRestApi.upsertSubjects(
                            apiKey = supabaseAnonKey,
                            auth = auth,
                            items = pushable.map { it.toSupabaseDto() }
                        )
                    }
                    pushable.map { it.code }.toSet()
                } else {
                    emptySet()
                }

                val pushedMaterialIds = if (isFaculty) {
                    val pushableMaterials = localMaterials.filter { !it.id.startsWith("seed-") }
                    if (pushableMaterials.isNotEmpty()) {
                        val dtos = pushableMaterials.map { mat ->
                            val existingCloudUrl = mat.localUri?.takeIf { it.startsWith("http") }
                            val uploadedUrl = existingCloudUrl ?: uploadMaterialBinarySafely(mat)
                            mat.toSupabaseDto(storageUrl = uploadedUrl)
                        }
                        executeResponseWithJwtRetry("Upsert study_materials") { auth ->
                            supabaseRestApi.upsertStudyMaterials(supabaseAnonKey, auth, dtos)
                        }
                        pushableMaterials.map { it.id }.toSet()
                    } else {
                        emptySet()
                    }
                } else {
                    emptySet()
                }

                val pushableQuestions = localQuestions.filter {
                    !it.id.startsWith("seed-") &&
                        (isFaculty || (currentUserId != null && it.authorId == currentUserId))
                }
                val pushedQuestionIds = if (pushableQuestions.isNotEmpty()) {
                    executeResponseWithJwtRetry("Upsert questions") { auth ->
                        supabaseRestApi.upsertQuestions(
                            supabaseAnonKey,
                            auth,
                            pushableQuestions.map { it.toSupabaseDto(fallbackAuthorId = currentUserId) }
                        )
                    }
                    pushableQuestions.map { it.id }.toSet()
                } else {
                    emptySet()
                }

                val localAnswers = answerDao.observeAllAnswers().first()
                val pushableAnswers = localAnswers.filter {
                    !it.id.startsWith("seed-") &&
                        (isFaculty || (!it.isApproved && currentUserId != null && it.authorId == currentUserId))
                }
                val pushedAnswerIds = if (pushableAnswers.isNotEmpty()) {
                    executeResponseWithJwtRetry("Upsert answers") { auth ->
                        supabaseRestApi.upsertAnswers(
                            supabaseAnonKey,
                            auth,
                            pushableAnswers.map { it.toSupabaseDto(fallbackAuthorId = currentUserId) }
                        )
                    }
                    pushableAnswers.map { it.id }.toSet()
                } else {
                    emptySet()
                }

                val localFolderComments = localSubjects
                    .flatMap { subject -> folderCommentDao.observeCommentsForSubject(subject.code).first() }
                    .distinctBy { it.id }
                val pushableFolderComments = localFolderComments.filter {
                    !it.id.startsWith("seed-") &&
                        (isFaculty || (currentUserId != null && it.authorId == currentUserId))
                }
                val pushedFolderCommentIds = if (pushableFolderComments.isNotEmpty()) {
                    executeResponseWithJwtRetry("Upsert folder_comments") { auth ->
                        supabaseRestApi.upsertFolderComments(
                            supabaseAnonKey,
                            auth,
                            pushableFolderComments.map { it.toSupabaseDto(fallbackAuthorId = currentUserId) }
                        )
                    }
                    pushableFolderComments.map { it.id }.toSet()
                } else {
                    emptySet()
                }

                val pushableAnnouncements = if (isFaculty) {
                    localAnnouncements.filter { !it.id.startsWith("seed-") }
                } else {
                    emptyList()
                }
                val pushedAnnouncementIds = if (pushableAnnouncements.isNotEmpty()) {
                    executeResponseWithJwtRetry("Upsert announcements") { auth ->
                        supabaseRestApi.upsertAnnouncements(
                            supabaseAnonKey,
                            auth,
                            pushableAnnouncements.map { it.toSupabaseDto() }
                        )
                    }
                    pushableAnnouncements.map { it.id }.toSet()
                } else {
                    emptySet()
                }

                val localAnnouncementComments = announcementDao.getAllComments()
                val pushableAnnouncementComments = localAnnouncementComments.filter {
                    !it.id.startsWith("seed-") &&
                        (isFaculty || (currentUserId != null && it.authorId == currentUserId))
                }
                val pushedAnnouncementCommentIds = if (pushableAnnouncementComments.isNotEmpty()) {
                    executeResponseWithJwtRetry("Upsert announcement_comments") { auth ->
                        supabaseRestApi.upsertAnnouncementComments(
                            supabaseAnonKey,
                            auth,
                            pushableAnnouncementComments.map { it.toSupabaseDto(fallbackAuthorId = currentUserId) }
                        )
                    }
                    pushableAnnouncementComments.map { it.id }.toSet()
                } else {
                    emptySet()
                }

                val localQueryLogs = studentQueryLogDao?.getAllLogs().orEmpty()
                val pushableQueryLogs = localQueryLogs.filter {
                    !it.id.startsWith("seed-") &&
                        (isFaculty || (currentUserId != null && it.authorId == currentUserId))
                }
                if (pushableQueryLogs.isNotEmpty()) {
                    executeResponseWithJwtRetry("Upsert student_query_logs") { auth ->
                        supabaseRestApi.upsertStudentQueryLogs(
                            supabaseAnonKey,
                            auth,
                            pushableQueryLogs.map { it.toSupabaseDto(fallbackAuthorId = currentUserId) }
                        )
                    }
                }

                // 2. Pull remote rows, reconcile remote deletions & merge into local Room SSOT
                val remoteSubjects = executeWithJwtRetry { auth ->
                    supabaseRestApi.fetchSubjects(supabaseAnonKey, auth)
                }
                remoteSubjects.forEach { subjectDao.insertSubject(it.toEntity()) }
                val remoteSubjectCodes = remoteSubjects.map { it.code }.toSet()
                localSubjects
                    .filter {
                        it.code !in SEED_SUBJECT_CODES &&
                            it.code !in pushedSubjectCodes &&
                            it.code !in remoteSubjectCodes
                    }
                    .forEach { subjectDao.deleteSubjectByCode(it.code) }

                val remoteMaterials = executeWithJwtRetry { auth ->
                    supabaseRestApi.fetchStudyMaterials(supabaseAnonKey, auth)
                }
                remoteMaterials.forEach { dto ->
                    val existing = studyMaterialDao.getMaterialById(dto.id)
                    val resolvedBody = if (dto.contentBody.isNotBlank()) {
                        dto.contentBody
                    } else {
                        downloadAndExtractMaterialText(dto) ?: ""
                    }
                    val entity = dto.toEntity(existingLocalUri = existing?.localUri).copy(
                        contentBody = resolvedBody,
                        isDownloaded = existing?.isDownloaded ?: false
                    )
                    studyMaterialDao.insertMaterial(entity)

                    if (lectureRepository != null && resolvedBody.isNotBlank()) {
                        val needsChunking = existing == null ||
                            dto.updatedAt > existing.updatedAt ||
                            lectureRepository.getLectureChunks(dto.subjectCode).none { it.materialId == dto.id }
                        if (needsChunking) {
                            runSuspendCatching {
                                lectureRepository.deleteChunksByMaterialId(dto.id)
                                val folder = FolderCategory.fromStorageKey(dto.folderCategory)
                                lectureRepository.ingestLectureNotes(
                                    courseCode = dto.subjectCode,
                                    lectureTitle = "${folder.displayName} • ${dto.title}",
                                    rawNotes = resolvedBody,
                                    materialId = dto.id
                                )
                            }
                        }
                    }
                }
                val remoteMaterialIds = remoteMaterials.map { it.id }.toSet()
                localMaterials
                    .filter { !it.id.startsWith("seed-") && it.id !in pushedMaterialIds && it.id !in remoteMaterialIds }
                    .forEach { stale ->
                        studyMaterialDao.deleteMaterialById(stale.id)
                        lectureRepository?.deleteChunksByMaterialId(stale.id)
                    }

                val remoteQuestions = executeWithJwtRetry { auth ->
                    supabaseRestApi.fetchQuestions(supabaseAnonKey, auth)
                }
                remoteQuestions.forEach { questionDao.insertQuestion(it.toEntity()) }
                val remoteQuestionIds = remoteQuestions.map { it.id }.toSet()
                localQuestions
                    .filter { !it.id.startsWith("seed-") && it.id !in pushedQuestionIds && it.id !in remoteQuestionIds }
                    .forEach { questionDao.deleteQuestionById(it.id) }
                val knownQuestionIds = (localQuestions.filter { it.id in pushedQuestionIds || it.id.startsWith("seed-") }.map { it.id } + remoteQuestionIds).toSet()

                val remoteAnswers = executeWithJwtRetry { auth ->
                    supabaseRestApi.fetchAnswers(supabaseAnonKey, auth)
                }
                remoteAnswers
                    .filter { it.questionId in knownQuestionIds }
                    .forEach { answerDao.insertAnswer(it.toEntity()) }
                val remoteAnswerIds = remoteAnswers.map { it.id }.toSet()
                localAnswers
                    .filter { !it.id.startsWith("seed-") && it.id !in pushedAnswerIds && it.id !in remoteAnswerIds }
                    .forEach { answerDao.deleteAnswerById(it.id) }

                val remoteFolderComments = executeWithJwtRetry { auth ->
                    supabaseRestApi.fetchFolderComments(supabaseAnonKey, auth)
                }
                remoteFolderComments.forEach { folderCommentDao.insertComment(it.toEntity()) }
                val remoteFolderCommentIds = remoteFolderComments.map { it.id }.toSet()
                localFolderComments
                    .filter { !it.id.startsWith("seed-") && it.id !in pushedFolderCommentIds && it.id !in remoteFolderCommentIds }
                    .forEach { folderCommentDao.deleteCommentById(it.id) }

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
                val remoteAnnouncementIds = remoteAnnouncements.map { it.id }.toSet()
                localAnnouncements
                    .filter { !it.id.startsWith("seed-") && it.id !in pushedAnnouncementIds && it.id !in remoteAnnouncementIds }
                    .forEach { announcementDao.deleteAnnouncementById(it.id) }
                val knownAnnouncementIds =
                    (localAnnouncements.filter { it.id in pushedAnnouncementIds || it.id.startsWith("seed-") }.map { it.id } + remoteAnnouncementIds).toSet()

                val remoteAnnouncementComments = executeWithJwtRetry { auth ->
                    supabaseRestApi.fetchAnnouncementComments(supabaseAnonKey, auth)
                }.filter { it.announcementId in knownAnnouncementIds }
                if (remoteAnnouncementComments.isNotEmpty()) {
                    announcementDao.insertComments(remoteAnnouncementComments.map { it.toEntity() })
                }
                val remoteAnnouncementCommentIds = remoteAnnouncementComments.map { it.id }.toSet()
                localAnnouncementComments
                    .filter { !it.id.startsWith("seed-") && it.id !in pushedAnnouncementCommentIds && it.id !in remoteAnnouncementCommentIds }
                    .forEach { announcementDao.deleteCommentById(it.id) }

                if (isFaculty && studentQueryLogDao != null) {
                    val remoteLogs = executeWithJwtRetry { auth ->
                        supabaseRestApi.fetchStudentQueryLogs(supabaseAnonKey, auth)
                    }
                    if (remoteLogs.isNotEmpty()) {
                        studentQueryLogDao.insertLogs(remoteLogs.map { it.toEntity() })
                    }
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
        deleteRemoteStudyMaterial(id, fileName = null)
    }

    override suspend fun deleteRemoteStudyMaterial(id: String, fileName: String?) {
        val resolvedName = fileName ?: studyMaterialDao.getMaterialById(id)?.fileName
        safePush("Material deleted remotely") { auth ->
            if (!resolvedName.isNullOrBlank()) {
                val safeFileName = resolvedName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                runSuspendCatching {
                    supabaseRestApi.deleteStudyMaterialFile(supabaseAnonKey, auth, "$id/$safeFileName")
                }
            }
            supabaseRestApi.deleteStudyMaterial(supabaseAnonKey, auth, "eq.$id")
        }
    }

    override suspend fun downloadRemoteMaterialBytes(material: StudyMaterial): ByteArray? {
        if (!isConfigured) return null
        val objectPath = extractStorageObjectPath(material.localUri)
            ?: "${material.id}/${material.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
        return withContext(Dispatchers.IO) {
            try {
                val response = executeWithJwtRetry { auth ->
                    supabaseRestApi.downloadStudyMaterialFile(
                        apiKey = supabaseAnonKey,
                        auth = auth,
                        objectPath = objectPath
                    )
                }
                if (response.isSuccessful) response.body()?.bytes() else null
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
        }
    }

    override suspend fun pushQuestion(question: QuestionEntity) {
        if (question.id.startsWith("seed-")) return
        safePush("Question synced") { auth ->
            val uid = sessionPreferences.currentUserIdFlow.first()
            supabaseRestApi.upsertQuestions(
                supabaseAnonKey,
                auth,
                listOf(question.toSupabaseDto(fallbackAuthorId = uid))
            )
        }
    }

    override suspend fun deleteRemoteQuestion(id: String) {
        if (id.startsWith("seed-")) return
        safePush("Question deleted remotely") { auth ->
            supabaseRestApi.deleteQuestion(supabaseAnonKey, auth, "eq.$id")
        }
    }

    override suspend fun pushAnswer(answer: AnswerEntity) {
        if (answer.id.startsWith("seed-")) return
        safePush("Answer synced") { auth ->
            val uid = sessionPreferences.currentUserIdFlow.first()
            supabaseRestApi.upsertAnswers(
                supabaseAnonKey,
                auth,
                listOf(answer.toSupabaseDto(fallbackAuthorId = uid))
            )
        }
    }

    override suspend fun pushFolderComment(comment: FolderCommentEntity) {
        if (comment.id.startsWith("seed-")) return
        safePush("Comment synced") { auth ->
            val uid = sessionPreferences.currentUserIdFlow.first()
            supabaseRestApi.upsertFolderComments(
                supabaseAnonKey,
                auth,
                listOf(comment.toSupabaseDto(fallbackAuthorId = uid))
            )
        }
    }

    override suspend fun deleteRemoteFolderComment(id: String) {
        if (id.startsWith("seed-")) return
        safePush("Comment deleted remotely") { auth ->
            supabaseRestApi.deleteFolderComment(supabaseAnonKey, auth, "eq.$id")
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
        if (comment.id.startsWith("seed-")) return
        safePush("Announcement reply synced") { auth ->
            val uid = sessionPreferences.currentUserIdFlow.first()
            supabaseRestApi.upsertAnnouncementComments(
                supabaseAnonKey,
                auth,
                listOf(comment.toSupabaseDto(fallbackAuthorId = uid))
            )
        }
    }

    override suspend fun pushQueryLog(log: StudentQueryLogEntity) {
        if (log.id.startsWith("seed-")) return
        safePush("Query log synced") { auth ->
            val uid = sessionPreferences.currentUserIdFlow.first()
            supabaseRestApi.upsertStudentQueryLogs(
                supabaseAnonKey,
                auth,
                listOf(log.toSupabaseDto(fallbackAuthorId = uid))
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
            runSuspendCatching {
                if (explicitBearer != null) {
                    val resp = supabaseRestApi.upsertPublicUser(supabaseAnonKey, explicitBearer, listOf(dto))
                    requireSuccess(resp, "Upsert user profile")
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

    private suspend fun tryRefreshAccessToken(failedAuthHeader: String): String? {
        val failedJwt = failedAuthHeader.removePrefix("Bearer ").trim()
        return tokenRefreshManager.refreshAccessToken(failedJwt)
    }

    private suspend fun <T> executeWithJwtRetry(block: suspend (authHeader: String) -> T): T {
        val initialAuth = activeBearerHeader()
        return try {
            block(initialAuth)
        } catch (httpEx: HttpException) {
            if (httpEx.code() == 401 && initialAuth != "Bearer $supabaseAnonKey") {
                val refreshed = tryRefreshAccessToken(initialAuth)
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
            val refreshed = tryRefreshAccessToken(initialAuth)
            if (refreshed != null) {
                response = block("Bearer $refreshed")
            }
        }
        requireSuccess(response, operation)
    }

    private suspend fun downloadAndExtractMaterialText(dto: SupabaseStudyMaterialDto): String? {
        val objectPath = extractStorageObjectPath(dto.storageUrl) ?: return null

        return try {
            val response = executeWithJwtRetry { auth ->
                supabaseRestApi.downloadStudyMaterialFile(
                    apiKey = supabaseAnonKey,
                    auth = auth,
                    objectPath = objectPath
                )
            }
            if (!response.isSuccessful) return null
            response.body()?.byteStream()?.use { stream ->
                DocumentTextExtractor.extractFromStream(
                    inputStream = stream,
                    mimeType = dto.mimeType,
                    fileName = dto.fileName
                )
            }?.takeIf { it.isNotBlank() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private fun extractStorageObjectPath(storageUrl: String?): String? {
        val url = storageUrl?.takeIf { it.isNotBlank() } ?: return null
        return url
            .substringAfter("/storage/v1/object/authenticated/study-materials/", "")
            .ifBlank { url.substringAfter("/storage/v1/object/public/study-materials/", "") }
            .takeIf { it.isNotBlank() }
    }

    private suspend fun uploadMaterialBinarySafely(material: StudyMaterialEntity): String? {
        return try {
            val bytes = readLocalBinaryBytes(material.localUri)
                ?: DocumentBinaryGenerator.generateBytesForMaterial(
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
                val refreshed = tryRefreshAccessToken(authHeader)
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
                "$normalizedSupabaseUrl/storage/v1/object/authenticated/study-materials/$objectPath"
            } else {
                material.localUri?.takeIf { it.startsWith("http") }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            material.localUri?.takeIf { it.startsWith("http") }
        }
    }

    private fun readLocalBinaryBytes(localUri: String?): ByteArray? {
        if (localUri.isNullOrBlank() || localUri.startsWith("http", ignoreCase = true)) return null
        return runCatching {
            when {
                localUri.startsWith("content://", ignoreCase = true) -> {
                    appContext?.contentResolver?.openInputStream(localUri.toUri())?.use { it.readBytes() }
                }
                localUri.startsWith("file://", ignoreCase = true) -> {
                    localUri.toUri().path?.let { File(it) }?.takeIf { it.exists() }?.readBytes()
                }
                else -> {
                    File(localUri).takeIf { it.exists() }?.readBytes()
                }
            }?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private suspend fun safePush(
        successLabel: String,
        block: suspend (authHeader: String) -> Response<Unit>
    ) {
        if (!isConfigured) return
        withContext(Dispatchers.IO) {
            syncMutex.withLock {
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
    }

    private fun requireSuccess(response: Response<Unit>, operation: String) {
        if (!response.isSuccessful) {
            error("$operation failed (HTTP ${response.code()})")
        }
    }

    companion object {
        private val SEED_SUBJECT_CODES = setOf("CS101", "CSE226", "AI301")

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
