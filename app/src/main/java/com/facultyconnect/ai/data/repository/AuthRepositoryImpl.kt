package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.BuildConfig
import com.facultyconnect.ai.data.local.dao.UserDao
import com.facultyconnect.ai.data.local.entity.UserEntity
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.data.remote.SupabaseAccountApi
import com.facultyconnect.ai.data.remote.SupabaseAuthApi
import com.facultyconnect.ai.data.remote.SupabaseRestApi
import com.facultyconnect.ai.data.remote.TokenRefreshManager
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthRegisterRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthResponseDto
import com.facultyconnect.ai.data.remote.dto.SupabaseRecoverRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseRefreshRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignInRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignUpRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseUserMetadataDto
import com.facultyconnect.ai.data.remote.dto.SupabaseVerifyInviteRequest
import com.facultyconnect.ai.domain.model.User
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.EmailConfirmationPendingException
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.domain.repository.WorkspaceCleaner
import com.facultyconnect.ai.util.PasswordHasher
import com.facultyconnect.ai.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val userDao: UserDao,
    private val sessionPreferences: SessionPreferences,
    private val seedSynchronizer: SeedSynchronizer,
    private val supabaseAuthApi: SupabaseAuthApi,
    private val supabaseRestApi: SupabaseRestApi,
    private val supabaseAccountApi: SupabaseAccountApi,
    private val tokenRefreshManager: TokenRefreshManager,
    private val supabaseSyncRepository: SupabaseSyncRepository,
    private val workspaceCleaner: WorkspaceCleaner,
    @param:Named("supabaseUrl") private val supabaseUrl: String,
    @param:Named("supabaseAnonKey") private val supabaseAnonKey: String,
    @param:Named("facultyInviteCode") private val configuredInviteCode: String
) : AuthRepository {

    constructor(
        userDao: UserDao,
        sessionPreferences: SessionPreferences,
        seedSynchronizer: SeedSynchronizer,
        supabaseAuthApi: SupabaseAuthApi,
        supabaseRestApi: SupabaseRestApi,
        supabaseSyncRepository: SupabaseSyncRepository,
        supabaseUrl: String,
        supabaseAnonKey: String,
        configuredInviteCode: String,
        supabaseAccountApi: SupabaseAccountApi = NoOpAccountApi
    ) : this(
        userDao = userDao,
        sessionPreferences = sessionPreferences,
        seedSynchronizer = seedSynchronizer,
        supabaseAuthApi = supabaseAuthApi,
        supabaseRestApi = supabaseRestApi,
        supabaseAccountApi = supabaseAccountApi,
        tokenRefreshManager = TokenRefreshManager(supabaseAuthApi, sessionPreferences, supabaseAnonKey),
        supabaseSyncRepository = supabaseSyncRepository,
        workspaceCleaner = NoOpWorkspaceCleaner,
        supabaseUrl = supabaseUrl,
        supabaseAnonKey = supabaseAnonKey,
        configuredInviteCode = configuredInviteCode
    )

    constructor(
        userDao: UserDao,
        sessionPreferences: SessionPreferences,
        seedSynchronizer: SeedSynchronizer,
        configuredInviteCode: String = "FACULTY-2026"
    ) : this(
        userDao = userDao,
        sessionPreferences = sessionPreferences,
        seedSynchronizer = seedSynchronizer,
        supabaseAuthApi = NoOpAuthApi,
        supabaseRestApi = NoOpRestApi,
        supabaseAccountApi = NoOpAccountApi,
        tokenRefreshManager = TokenRefreshManager(NoOpAuthApi, sessionPreferences, ""),
        supabaseSyncRepository = NoOpSupabaseSyncRepository,
        workspaceCleaner = NoOpWorkspaceCleaner,
        supabaseUrl = "",
        supabaseAnonKey = "",
        configuredInviteCode = configuredInviteCode
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val normalizedSupabaseUrl: String
        get() = SupabaseSyncRepositoryImpl.normalizeSupabaseUrl(supabaseUrl)

    private val isSupabaseAuthEnabled: Boolean
        get() = (normalizedSupabaseUrl.startsWith("https://") ||
            (BuildConfig.DEBUG && normalizedSupabaseUrl.startsWith("http://"))) &&
            supabaseAnonKey.isNotBlank()

    override val currentUserIdFlow: Flow<String?> = sessionPreferences.currentUserIdFlow

    @OptIn(ExperimentalCoroutinesApi::class)
    override val currentUserFlow: Flow<User?> = sessionPreferences.currentUserIdFlow
        .flatMapLatest { userId ->
            if (userId.isNullOrBlank()) {
                flowOf(null)
            } else {
                userDao.observeUserById(userId).map { it?.toDomain() }
            }
        }

    override suspend fun register(
        fullName: String,
        email: String,
        password: String,
        role: UserRole,
        departmentOrCourse: String,
        facultyInviteCode: String
    ): Result<User> = runSuspendCatching {
        seedSynchronizer.ensureReady()

        val cleanName = fullName.trim()
        val cleanEmail = email.trim().lowercase()
        val cleanCourse = departmentOrCourse.trim().uppercase().ifBlank { "GENERAL" }
        val cleanInvite = facultyInviteCode.trim()

        require(cleanName.isNotBlank()) { "Full name is required." }
        require(EMAIL_REGEX.matches(cleanEmail)) { "Enter a valid institutional email address." }
        require(password.length >= MIN_PASSWORD_LENGTH) {
            "Password must be at least $MIN_PASSWORD_LENGTH characters."
        }

        if (role == UserRole.FACULTY) {
            if (cleanInvite.isBlank()) {
                throw IllegalArgumentException(
                    "Valid institutional Faculty Invite Code required for Faculty registration."
                )
            }
            if (!isSupabaseAuthEnabled && !verifyFacultyEligibility(cleanInvite)) {
                throw IllegalArgumentException(
                    "Valid institutional Faculty Invite Code required for Faculty registration."
                )
            }
        }

        if (isSupabaseAuthEnabled) {
            try {
                val response = supabaseAccountApi.register(
                    apiKey = supabaseAnonKey,
                    request = SupabaseAuthRegisterRequest(
                        email = cleanEmail,
                        password = password,
                        fullName = cleanName,
                        role = role.name,
                        departmentOrCourse = cleanCourse,
                        facultyInviteCode = cleanInvite.takeIf { role == UserRole.FACULTY && it.isNotBlank() }
                    )
                )

                if (!response.isSuccessful) {
                    throw IllegalStateException(
                        extractAuthError(response, "Unable to create Supabase account.")
                    )
                }

                var authBody = response.body()
                    ?: throw IllegalStateException("Empty sign-up response from Supabase.")
                var remoteUser = authBody.resolvedUser()
                var accessToken = authBody.accessToken?.takeIf { it.isNotBlank() }
                if (accessToken == null) {
                    val signInResp = supabaseAuthApi.signInWithPassword(
                        apiKey = supabaseAnonKey,
                        request = SupabaseSignInRequest(email = cleanEmail, password = password)
                    )
                    if (signInResp.isSuccessful) {
                        signInResp.body()?.let { signedIn ->
                            authBody = signedIn
                            remoteUser = signedIn.resolvedUser() ?: remoteUser
                            accessToken = signedIn.accessToken?.takeIf { it.isNotBlank() }
                        }
                    }
                }
                val finalAccessToken = accessToken
                    ?: throw EmailConfirmationPendingException(
                        "Account created! Please check your email to confirm your address before signing in."
                    )
                val userId = remoteUser?.id ?: "user-${UUID.randomUUID()}"

                val verifiedRoleName = remoteUser?.appMetadata?.role
                    ?: remoteUser?.userMetadata?.role
                    ?: role.name
                val verifiedRole = UserRole.entries.firstOrNull {
                    it.name.equals(verifiedRoleName, ignoreCase = true)
                } ?: UserRole.STUDENT

                val entity = UserEntity(
                    id = userId,
                    fullName = cleanName,
                    email = cleanEmail,
                    passwordHash = PasswordHasher.hashPassword(password),
                    role = verifiedRole.name,
                    departmentOrCourse = cleanCourse,
                    createdAt = System.currentTimeMillis()
                )
                userDao.upsertUser(entity)

                sessionPreferences.saveAuthTokens(finalAccessToken, authBody.refreshToken)
                sessionPreferences.saveSession(entity.id, verifiedRole)
                supabaseSyncRepository.pushPublicUserProfile(
                    id = entity.id,
                    fullName = entity.fullName,
                    email = entity.email,
                    role = entity.role,
                    departmentOrCourse = entity.departmentOrCourse,
                    createdAt = entity.createdAt,
                    bearerToken = finalAccessToken
                )
                runSuspendCatching { supabaseSyncRepository.syncNow() }
                return@runSuspendCatching entity.toDomain()
            } catch (ce: CancellationException) {
                throw ce
            } catch (se: SerializationException) {
                throw IllegalStateException("Unexpected network response — check your connection.", se)
            } catch (io: IOException) {
                throw IllegalStateException("Internet connection required to create a cloud account.", io)
            }
        }

        if (userDao.getUserByEmail(cleanEmail) != null) {
            throw IllegalStateException("An account with this email already exists.")
        }

        val entity = UserEntity(
            id = "user-${UUID.randomUUID()}",
            fullName = cleanName,
            email = cleanEmail,
            passwordHash = PasswordHasher.hashPassword(password),
            role = role.name,
            departmentOrCourse = cleanCourse,
            createdAt = System.currentTimeMillis()
        )
        try {
            userDao.insertUser(entity)
        } catch (ex: Exception) {
            if (userDao.getUserByEmail(cleanEmail) != null) {
                throw IllegalStateException("An account with this email already exists.", ex)
            }
            throw ex
        }

        val domainUser = entity.toDomain()
        sessionPreferences.saveSession(domainUser.id, domainUser.role)
        domainUser
    }

    override suspend fun login(
        email: String,
        password: String
    ): Result<User> = runSuspendCatching {
        seedSynchronizer.ensureReady()

        val cleanEmail = email.trim().lowercase()
        require(EMAIL_REGEX.matches(cleanEmail)) { "Enter a valid email address." }
        require(password.isNotEmpty()) { "Password is required." }

        if (isSupabaseAuthEnabled) {
            try {
                val response = supabaseAuthApi.signInWithPassword(
                    apiKey = supabaseAnonKey,
                    request = SupabaseSignInRequest(email = cleanEmail, password = password)
                )

                if (!response.isSuccessful) {
                    val errorMsg = extractAuthError(response, "Invalid email or password.")
                    throw IllegalArgumentException(errorMsg)
                }

                val authBody = response.body()
                    ?: throw IllegalStateException("Empty sign-in response from Supabase.")
                val accessToken = authBody.accessToken?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Missing access token in Supabase response.")
                val remoteUser = authBody.resolvedUser()
                    ?: throw IllegalStateException("Missing user profile in Supabase response.")

                val metadata = remoteUser.userMetadata
                val publicProfile = runSuspendCatching {
                    supabaseRestApi.fetchPublicUser(
                        apiKey = supabaseAnonKey,
                        auth = "Bearer $accessToken",
                        idFilter = "eq.${remoteUser.id}"
                    ).firstOrNull()
                }.getOrNull()

                val resolvedRoleName = remoteUser.appMetadata?.role
                    ?: metadata?.role
                    ?: publicProfile?.role
                    ?: UserRole.STUDENT.name
                val resolvedRole = UserRole.entries.firstOrNull {
                    it.name.equals(resolvedRoleName, ignoreCase = true)
                } ?: UserRole.STUDENT

                val resolvedName = metadata?.fullName?.takeIf { it.isNotBlank() }
                    ?: publicProfile?.fullName?.takeIf { it.isNotBlank() }
                    ?: cleanEmail.substringBefore('@')
                val resolvedCourse = metadata?.departmentOrCourse?.takeIf { it.isNotBlank() }
                    ?: publicProfile?.departmentOrCourse?.takeIf { it.isNotBlank() }
                    ?: "GENERAL"

                val entity = UserEntity(
                    id = remoteUser.id,
                    fullName = resolvedName,
                    email = remoteUser.email?.trim()?.lowercase() ?: cleanEmail,
                    passwordHash = PasswordHasher.hashPassword(password),
                    role = resolvedRole.name,
                    departmentOrCourse = resolvedCourse,
                    createdAt = publicProfile?.createdAt ?: System.currentTimeMillis()
                )
                userDao.upsertUser(entity)
                sessionPreferences.saveAuthTokens(accessToken, authBody.refreshToken)
                sessionPreferences.saveSession(entity.id, resolvedRole)

                supabaseSyncRepository.pushPublicUserProfile(
                    id = entity.id,
                    fullName = entity.fullName,
                    email = entity.email,
                    role = entity.role,
                    departmentOrCourse = entity.departmentOrCourse,
                    createdAt = entity.createdAt,
                    bearerToken = accessToken
                )
                runSuspendCatching { supabaseSyncRepository.syncNow() }
                return@runSuspendCatching entity.toDomain()
            } catch (ce: CancellationException) {
                throw ce
            } catch (se: SerializationException) {
                throw IllegalStateException("Unexpected network response — check your connection.", se)
            } catch (_: IOException) {
                // Network offline -> fall back cleanly to local Room credential verification
            }
        }

        val entity = userDao.getUserByEmail(cleanEmail)
            ?: throw IllegalArgumentException("Invalid email or password.")

        if (!PasswordHasher.verifyPassword(password, entity.passwordHash)) {
            throw IllegalArgumentException("Invalid email or password.")
        }

        val domainUser = entity.toDomain()
        sessionPreferences.saveSession(domainUser.id, domainUser.role)
        domainUser
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> = runSuspendCatching {
        val cleanEmail = email.trim().lowercase()
        require(EMAIL_REGEX.matches(cleanEmail)) { "Enter your registered email address first." }
        if (!isSupabaseAuthEnabled) {
            throw IllegalStateException("Password reset requires Supabase Cloud configuration.")
        }
        val response = supabaseAuthApi.recoverPassword(
            apiKey = supabaseAnonKey,
            request = SupabaseRecoverRequest(email = cleanEmail)
        )
        if (!response.isSuccessful) {
            val rawErr = runSuspendCatching { response.errorBody()?.string() }.getOrNull().orEmpty()
            val parsed = parseErrorJson(rawErr)
            throw IllegalStateException(parsed ?: "Unable to send password reset email (HTTP ${response.code()}).")
        }
    }

    override suspend fun logout() {
        val accessToken = sessionPreferences.getAccessToken()?.takeIf { it.isNotBlank() }
        if (isSupabaseAuthEnabled && accessToken != null) {
            runSuspendCatching {
                supabaseAuthApi.logout(
                    apiKey = supabaseAnonKey,
                    bearer = "Bearer $accessToken"
                )
            }
        }
        workspaceCleaner.clearOnLogout()
        sessionPreferences.clearSession()
    }

    override suspend fun deleteAccount(): Result<Unit> = runSuspendCatching {
        if (isSupabaseAuthEnabled) {
            val activeUserId = sessionPreferences.currentUserIdFlow.first()
            val accessToken = sessionPreferences.getAccessToken()?.takeIf { it.isNotBlank() }
            val isLocalOnlyUser = accessToken == null && activeUserId != null &&
                (activeUserId.startsWith("user-") || activeUserId.startsWith("seed-"))

            if (!isLocalOnlyUser) {
                val token = accessToken
                    ?: throw IllegalStateException("Please sign in online to permanently delete your cloud account.")

                var response = supabaseAccountApi.deleteAccount(
                    apiKey = supabaseAnonKey,
                    bearer = "Bearer $token"
                )
                if (response.code() == 401) {
                    val refreshed = tokenRefreshManager.refreshAccessToken(token)
                    if (refreshed != null) {
                        response = supabaseAccountApi.deleteAccount(
                            apiKey = supabaseAnonKey,
                            bearer = "Bearer $refreshed"
                        )
                    }
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException(
                        if (response.code() == 401) {
                            "Session expired — please sign in again before deleting your cloud account."
                        } else {
                            "Unable to delete cloud account right now (HTTP ${response.code()})."
                        }
                    )
                }
            }
        }
        workspaceCleaner.clearOnLogout()
        sessionPreferences.clearSession()
    }

    private suspend fun verifyFacultyEligibility(enteredInviteCode: String): Boolean {
        val cleanInvite = enteredInviteCode.trim()
        if (cleanInvite.isBlank()) return false

        if (isSupabaseAuthEnabled) {
            return try {
                val resp = supabaseRestApi.verifyFacultyInvite(
                    apiKey = supabaseAnonKey,
                    auth = "Bearer $supabaseAnonKey",
                    request = SupabaseVerifyInviteRequest(cleanInvite)
                )
                resp.isSuccessful && resp.body() == true
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                false
            }
        }

        return configuredInviteCode.isNotBlank() && cleanInvite == configuredInviteCode
    }

    private fun extractAuthError(
        response: Response<SupabaseAuthResponseDto>,
        fallback: String
    ): String {
        val rawBody = runCatching { response.errorBody()?.string() }.getOrNull().orEmpty()
        return parseErrorJson(rawBody) ?: fallback
    }

    private fun parseErrorJson(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        return runCatching {
            val parsed = json.decodeFromString<SupabaseAuthResponseDto>(rawBody)
            parsed.errorDescription ?: parsed.error ?: parsed.msg ?: parsed.message
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
        val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

        private object NoOpWorkspaceCleaner : WorkspaceCleaner {
            override suspend fun clearOnLogout() = Unit
        }

        private object NoOpAccountApi : SupabaseAccountApi {
            override suspend fun register(apiKey: String, request: SupabaseAuthRegisterRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun deleteAccount(apiKey: String, bearer: String) =
                Response.success(Unit)
        }

        private object NoOpAuthApi : SupabaseAuthApi {
            override suspend fun signUp(apiKey: String, request: SupabaseSignUpRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun signInWithPassword(apiKey: String, request: SupabaseSignInRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun refreshToken(apiKey: String, request: SupabaseRefreshRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun logout(apiKey: String, bearer: String) = Response.success(Unit)
            override suspend fun recoverPassword(apiKey: String, request: SupabaseRecoverRequest) =
                Response.success(Unit)
        }

        private object NoOpRestApi : SupabaseRestApi {
            override suspend fun fetchPublicUser(apiKey: String, auth: String, idFilter: String, select: String) =
                emptyList<com.facultyconnect.ai.data.remote.dto.SupabasePublicUserProfileDto>()
            override suspend fun upsertPublicUser(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabasePublicUserProfileDto>) =
                Response.success(Unit)
            override suspend fun verifyFacultyInvite(apiKey: String, auth: String, request: SupabaseVerifyInviteRequest) =
                Response.success(false)
            override suspend fun fetchSubjects(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseSubjectDto>()
            override suspend fun upsertSubjects(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseSubjectDto>) = Response.success(Unit)
            override suspend fun deleteSubject(apiKey: String, auth: String, codeFilter: String) = Response.success(Unit)
            override suspend fun fetchStudyMaterials(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseStudyMaterialDto>()
            override suspend fun upsertStudyMaterials(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseStudyMaterialDto>) = Response.success(Unit)
            override suspend fun deleteStudyMaterial(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
            override suspend fun uploadStudyMaterialFile(apiKey: String, auth: String, objectPath: String, body: okhttp3.RequestBody) = Response.success(Unit)
            override suspend fun downloadStudyMaterialFile(apiKey: String, auth: String, objectPath: String) =
                Response.error<okhttp3.ResponseBody>(404, "".toResponseBody(null))
            override suspend fun deleteStudyMaterialFile(apiKey: String, auth: String, objectPath: String) =
                Response.success(Unit)
            override suspend fun fetchQuestions(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseQuestionDto>()
            override suspend fun upsertQuestions(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseQuestionDto>) = Response.success(Unit)
            override suspend fun deleteQuestion(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
            override suspend fun fetchAnswers(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseAnswerDto>()
            override suspend fun upsertAnswers(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseAnswerDto>) = Response.success(Unit)
            override suspend fun fetchFolderComments(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseFolderCommentDto>()
            override suspend fun upsertFolderComments(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseFolderCommentDto>) = Response.success(Unit)
            override suspend fun deleteFolderComment(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
            override suspend fun fetchAnnouncements(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementDto>()
            override suspend fun upsertAnnouncements(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementDto>) = Response.success(Unit)
            override suspend fun deleteAnnouncement(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
            override suspend fun fetchAnnouncementComments(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementCommentDto>()
            override suspend fun upsertAnnouncementComments(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementCommentDto>) = Response.success(Unit)
            override suspend fun fetchStudentQueryLogs(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseStudentQueryLogDto>()
            override suspend fun upsertStudentQueryLogs(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseStudentQueryLogDto>) = Response.success(Unit)
        }
    }
}
