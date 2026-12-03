package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.dao.UserDao
import com.facultyconnect.ai.data.local.entity.UserEntity
import com.facultyconnect.ai.data.remote.SupabaseAccountApi
import com.facultyconnect.ai.data.remote.SupabaseAuthApi
import com.facultyconnect.ai.data.remote.SupabaseRestApi
import com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementCommentDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAnnouncementDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAnswerDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthRegisterRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthResponseDto
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthUserDto
import com.facultyconnect.ai.data.remote.dto.SupabaseFolderCommentDto
import com.facultyconnect.ai.data.remote.dto.SupabasePublicUserProfileDto
import com.facultyconnect.ai.data.remote.dto.SupabaseQuestionDto
import com.facultyconnect.ai.data.remote.dto.SupabaseRecoverRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseRefreshRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignInRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignUpRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseStudyMaterialDto
import com.facultyconnect.ai.data.remote.dto.SupabaseSubjectDto
import com.facultyconnect.ai.data.remote.dto.SupabaseUserMetadataDto
import com.facultyconnect.ai.data.remote.dto.SupabaseVerifyInviteRequest
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.EmailConfirmationPendingException
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SessionPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class AuthRepositoryImplTest {

    private val noOpSync = object : SeedSynchronizer {
        override suspend fun ensureReady() = Unit
    }

    @Test
    fun `register stores salted SHA-256 user and persists active session`() = runTest {
        val userDao = FakeUserDao()
        val sessionPrefs = FakeSessionPreferences()
        val repo = AuthRepositoryImpl(userDao, sessionPrefs, noOpSync)

        val result = repo.register(
            fullName = "Priya Nair",
            email = "Priya.Nair@facultyconnect.edu",
            password = "Password123",
            role = UserRole.STUDENT,
            departmentOrCourse = "cs101"
        )

        assertTrue(result.isSuccess)
        val user = result.getOrThrow()
        assertEquals("Priya Nair", user.fullName)
        assertEquals("priya.nair@facultyconnect.edu", user.email)
        assertEquals(UserRole.STUDENT, user.role)
        assertEquals("CS101", user.departmentOrCourse)

        val stored = userDao.getUserByEmail("priya.nair@facultyconnect.edu")
        assertNotNull(stored)
        assertNotEquals("Password123", stored!!.passwordHash)
        assertTrue(stored.passwordHash.contains(":"))

        assertEquals(user.id, sessionPrefs.currentUserIdFlow.first())
        assertEquals(UserRole.STUDENT, sessionPrefs.userRoleFlow.first())
        assertEquals(user.id, repo.currentUserFlow.first()?.id)
    }

    @Test
    fun `register rejects duplicate email case-insensitively`() = runTest {
        val userDao = FakeUserDao()
        val sessionPrefs = FakeSessionPreferences()
        val repo = AuthRepositoryImpl(userDao, sessionPrefs, noOpSync)

        val first = repo.register(
            fullName = "Aarav Verma",
            email = "student@facultyconnect.edu",
            password = "Student@123",
            role = UserRole.STUDENT
        )
        assertTrue(first.isSuccess)

        val duplicate = repo.register(
            fullName = "Another Student",
            email = "  STUDENT@facultyconnect.edu ",
            password = "Password@99",
            role = UserRole.FACULTY,
            facultyInviteCode = "FACULTY-2026"
        )
        assertTrue(duplicate.isFailure)
        assertTrue(duplicate.exceptionOrNull()?.message?.contains("already exists") == true)
        assertEquals(1, userDao.countUsers())
    }

    @Test
    fun `login succeeds with valid credentials and fails with wrong password or unknown email`() = runTest {
        val userDao = FakeUserDao()
        val sessionPrefs = FakeSessionPreferences()
        val repo = AuthRepositoryImpl(userDao, sessionPrefs, noOpSync)

        repo.register(
            fullName = "Prof. Sharma",
            email = "sharma@facultyconnect.edu",
            password = "Faculty@123",
            role = UserRole.FACULTY,
            facultyInviteCode = "FACULTY-2026"
        ).getOrThrow()
        repo.logout()
        assertNull(sessionPrefs.currentUserIdFlow.first())

        val wrongPassword = repo.login("sharma@facultyconnect.edu", "WrongPass123")
        assertTrue(wrongPassword.isFailure)
        assertNull(sessionPrefs.currentUserIdFlow.first())

        val unknownEmail = repo.login("nobody@facultyconnect.edu", "Faculty@123")
        assertTrue(unknownEmail.isFailure)
        assertNull(sessionPrefs.currentUserIdFlow.first())

        val validLogin = repo.login("SHARMA@facultyconnect.edu", "Faculty@123")
        assertTrue(validLogin.isSuccess)
        val loggedInUser = validLogin.getOrThrow()
        assertEquals(UserRole.FACULTY, loggedInUser.role)
        assertEquals(loggedInUser.id, sessionPrefs.currentUserIdFlow.first())
    }

    @Test
    fun `logout clears saved session and currentUserFlow`() = runTest {
        val userDao = FakeUserDao()
        val sessionPrefs = FakeSessionPreferences()
        val repo = AuthRepositoryImpl(userDao, sessionPrefs, noOpSync)

        val user = repo.register(
            fullName = "Aarav Verma",
            email = "aarav@facultyconnect.edu",
            password = "Student@123",
            role = UserRole.STUDENT
        ).getOrThrow()
        assertEquals(user.id, repo.currentUserIdFlow.first())

        repo.logout()

        assertNull(repo.currentUserIdFlow.first())
        assertNull(repo.currentUserFlow.first())
    }

    @Test
    fun `register rejects invalid email or short password`() = runTest {
        val repo = AuthRepositoryImpl(FakeUserDao(), FakeSessionPreferences(), noOpSync)

        val badEmail = repo.register("Aarav", "not-an-email", "ValidPass1", UserRole.STUDENT)
        assertTrue(badEmail.isFailure)

        val shortPassword = repo.register("Aarav", "aarav@edu.org", "1234567", UserRole.STUDENT)
        assertTrue(shortPassword.isFailure)
    }

    @Test
    fun `online supabase signup and signin store JWTs, upsert Room user, and allow offline fallback`() = runTest {
        val userDao = FakeUserDao()
        val sessionPrefs = FakeSessionPreferences()
        val fakeAuthApi = FakeSupabaseAuthApi()
        val fakeAccountApi = FakeSupabaseAccountApi(acceptedInviteCodes = setOf("FACULTY-2026"))
        val fakeRestApi = StubSupabaseRestApi()
        val repo = AuthRepositoryImpl(
            userDao = userDao,
            sessionPreferences = sessionPrefs,
            seedSynchronizer = noOpSync,
            supabaseAuthApi = fakeAuthApi,
            supabaseRestApi = fakeRestApi,
            supabaseSyncRepository = NoOpSupabaseSyncRepository,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo",
            configuredInviteCode = "FACULTY-2026",
            supabaseAccountApi = fakeAccountApi
        )

        val registered = repo.register(
            fullName = "Prof. Rao",
            email = "rao@university.edu",
            password = "StrongPass@1",
            role = UserRole.FACULTY,
            departmentOrCourse = "CS202",
            facultyInviteCode = "FACULTY-2026"
        ).getOrThrow()

        assertEquals("supa-uid-1", registered.id)
        assertEquals(UserRole.FACULTY, registered.role)
        assertEquals("jwt-access-1", sessionPrefs.getAccessToken())
        assertEquals("jwt-refresh-1", sessionPrefs.getRefreshToken())
        assertNotNull(userDao.getUserByEmail("rao@university.edu"))

        repo.logout()
        assertEquals(1, fakeAuthApi.logoutCalls)
        assertNull(sessionPrefs.getAccessToken())

        // Simulate offline network during subsequent login -> falls back cleanly to Room cache
        fakeAuthApi.throwNetworkError = true
        val offlineLogin = repo.login("rao@university.edu", "StrongPass@1").getOrThrow()
        assertEquals("supa-uid-1", offlineLogin.id)
        assertEquals(UserRole.FACULTY, offlineLogin.role)
    }

    @Test
    fun `supabase signup returning no access token triggers EmailConfirmationPendingException`() = runTest {
        val userDao = FakeUserDao()
        val sessionPrefs = FakeSessionPreferences()
        val fakeAuthApi = FakeSupabaseAuthApi().apply {
            requireEmailConfirmationOnSignUp = true
        }
        val fakeAccountApi = FakeSupabaseAccountApi(returnAccessToken = false)
        val repo = AuthRepositoryImpl(
            userDao = userDao,
            sessionPreferences = sessionPrefs,
            seedSynchronizer = noOpSync,
            supabaseAuthApi = fakeAuthApi,
            supabaseRestApi = StubSupabaseRestApi(),
            supabaseSyncRepository = NoOpSupabaseSyncRepository,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo",
            configuredInviteCode = "FACULTY-2026",
            supabaseAccountApi = fakeAccountApi
        )

        val result = repo.register(
            fullName = "Meera Shah",
            email = "meera@university.edu",
            password = "Password@123",
            role = UserRole.STUDENT,
            departmentOrCourse = "CS101"
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is EmailConfirmationPendingException)
        assertNull(sessionPrefs.getAccessToken())
        assertNull(sessionPrefs.currentUserIdFlow.first())
    }

    @Test
    fun `sendPasswordReset calls Supabase recover endpoint`() = runTest {
        val fakeAuthApi = FakeSupabaseAuthApi()
        val repo = AuthRepositoryImpl(
            userDao = FakeUserDao(),
            sessionPreferences = FakeSessionPreferences(),
            seedSynchronizer = noOpSync,
            supabaseAuthApi = fakeAuthApi,
            supabaseRestApi = StubSupabaseRestApi(),
            supabaseSyncRepository = NoOpSupabaseSyncRepository,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo",
            configuredInviteCode = "FACULTY-2026"
        )

        val res = repo.sendPasswordReset("student@university.edu")
        assertTrue(res.isSuccess)
        assertEquals("student@university.edu", fakeAuthApi.lastRecoverEmail)
    }

    @Test
    fun `register rejects FACULTY without valid invite code via auth-register and never falls back offline when Supabase enabled`() = runTest {
        val fakeAccountApi = FakeSupabaseAccountApi(acceptedInviteCodes = setOf("DEPT-2026"))
        val fakeRestApi = StubSupabaseRestApi(acceptedInviteCodes = setOf("DEPT-2026"))
        val repo = AuthRepositoryImpl(
            userDao = FakeUserDao(),
            sessionPreferences = FakeSessionPreferences(),
            seedSynchronizer = noOpSync,
            supabaseAuthApi = FakeSupabaseAuthApi(),
            supabaseRestApi = fakeRestApi,
            supabaseSyncRepository = NoOpSupabaseSyncRepository,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo",
            configuredInviteCode = "FACULTY-2026",
            supabaseAccountApi = fakeAccountApi
        )

        val blockedBadCode = repo.register(
            fullName = "Unauthorized User",
            email = "intruder@gmail.com",
            password = "StrongPass@1",
            role = UserRole.FACULTY,
            departmentOrCourse = "CS101",
            facultyInviteCode = "WRONG-CODE"
        )
        assertTrue(blockedBadCode.isFailure)
        assertTrue(blockedBadCode.exceptionOrNull()?.message?.contains("Invite Code") == true)

        val blockedDomainOnly = repo.register(
            fullName = "Domain Spoofer",
            email = "alan@faculty.university.edu",
            password = "StrongPass@1",
            role = UserRole.FACULTY,
            departmentOrCourse = "CS101",
            facultyInviteCode = ""
        )
        assertTrue(blockedDomainOnly.isFailure)

        val blockedClientFallback = repo.register(
            fullName = "Fallback Attacker",
            email = "prof@external.org",
            password = "StrongPass@1",
            role = UserRole.FACULTY,
            departmentOrCourse = "CS101",
            facultyInviteCode = "FACULTY-2026"
        )
        assertTrue(blockedClientFallback.isFailure)

        val studentAllowed = repo.register(
            fullName = "Genuine Student",
            email = "student@gmail.com",
            password = "StrongPass@1",
            role = UserRole.STUDENT,
            departmentOrCourse = "CS101",
            facultyInviteCode = ""
        )
        assertTrue(studentAllowed.isSuccess)

        val facultyViaEdge = repo.register(
            fullName = "Verified Professor",
            email = "prof@external.org",
            password = "StrongPass@1",
            role = UserRole.FACULTY,
            departmentOrCourse = "CS101",
            facultyInviteCode = "DEPT-2026"
        )
        assertTrue(facultyViaEdge.isSuccess)

        // When network is offline during registration with Supabase enabled, reject instead of creating un-synced local account
        fakeAccountApi.throwNetworkError = true
        val offlineBlocked = repo.register(
            fullName = "Offline Student",
            email = "offline@university.edu",
            password = "StrongPass@1",
            role = UserRole.STUDENT,
            departmentOrCourse = "CS101"
        )
        assertTrue(offlineBlocked.isFailure)
        assertTrue(offlineBlocked.exceptionOrNull()?.message?.contains("Internet connection") == true)
    }

    @Test
    fun `deleteAccount invokes Supabase delete-account Edge Function and clears local session`() = runTest {
        val sessionPrefs = FakeSessionPreferences().apply {
            saveSession("u-del-1", UserRole.STUDENT)
            saveAuthTokens("jwt-del-1", "ref-del-1")
        }
        var calledBearer: String? = null
        val fakeAccountApi = object : SupabaseAccountApi {
            override suspend fun register(apiKey: String, request: SupabaseAuthRegisterRequest) =
                Response.success(SupabaseAuthResponseDto())

            override suspend fun deleteAccount(apiKey: String, bearer: String): Response<Unit> {
                calledBearer = bearer
                return Response.success(Unit)
            }
        }
        val repo = AuthRepositoryImpl(
            userDao = FakeUserDao(),
            sessionPreferences = sessionPrefs,
            seedSynchronizer = noOpSync,
            supabaseAuthApi = FakeSupabaseAuthApi(),
            supabaseRestApi = StubSupabaseRestApi(),
            supabaseSyncRepository = NoOpSupabaseSyncRepository,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo",
            configuredInviteCode = "",
            supabaseAccountApi = fakeAccountApi
        )

        val res = repo.deleteAccount()
        assertTrue(res.isSuccess)
        assertEquals("Bearer jwt-del-1", calledBearer)
        assertNull(repo.currentUserIdFlow.first())
        assertNull(sessionPrefs.getAccessToken())
    }

    @Test
    fun `deleteAccount clears local-only user session without requiring cloud JWT`() = runTest {
        val sessionPrefs = FakeSessionPreferences().apply {
            saveSession("user-local-demo-1", UserRole.STUDENT)
        }
        val repo = AuthRepositoryImpl(
            userDao = FakeUserDao(),
            sessionPreferences = sessionPrefs,
            seedSynchronizer = noOpSync,
            supabaseAuthApi = FakeSupabaseAuthApi(),
            supabaseRestApi = StubSupabaseRestApi(),
            supabaseSyncRepository = NoOpSupabaseSyncRepository,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo",
            configuredInviteCode = "",
            supabaseAccountApi = FakeSupabaseAccountApi()
        )

        val res = repo.deleteAccount()
        assertTrue(res.isSuccess)
        assertNull(repo.currentUserIdFlow.first())
    }

    private class FakeUserDao : UserDao {
        private val users = MutableStateFlow<List<UserEntity>>(emptyList())

        override suspend fun insertUser(user: UserEntity): Long {
            if (users.value.any { it.email.equals(user.email, ignoreCase = true) }) {
                throw IllegalStateException("UNIQUE constraint failed: users.email")
            }
            users.value = users.value + user
            return users.value.size.toLong()
        }

        override suspend fun upsertUser(user: UserEntity): Long {
            users.value = users.value.filterNot { it.id == user.id || it.email.equals(user.email, ignoreCase = true) } + user
            return users.value.size.toLong()
        }

        override suspend fun insertUsers(users: List<UserEntity>) {
            val current = this.users.value.toMutableList()
            for (user in users) {
                if (current.none { it.email.equals(user.email, ignoreCase = true) }) {
                    current.add(user)
                }
            }
            this.users.value = current
        }

        override suspend fun getUserByEmail(email: String): UserEntity? =
            users.value.firstOrNull { it.email.equals(email, ignoreCase = true) }

        override suspend fun getUserById(id: String): UserEntity? =
            users.value.firstOrNull { it.id == id }

        override fun observeUserById(id: String): Flow<UserEntity?> =
            users.map { list -> list.firstOrNull { it.id == id } }

        override suspend fun countUsers(): Int = users.value.size
    }

    private class FakeSessionPreferences : SessionPreferences {
        private val userId = MutableStateFlow<String?>(null)
        private val role = MutableStateFlow(UserRole.STUDENT)
        private val accessToken = MutableStateFlow<String?>(null)
        private val refreshToken = MutableStateFlow<String?>(null)

        override val currentUserIdFlow: Flow<String?> = userId
        override val userRoleFlow: Flow<UserRole> = role
        override val accessTokenFlow: Flow<String?> = accessToken

        override suspend fun getAccessToken(): String? = accessToken.value
        override suspend fun getRefreshToken(): String? = refreshToken.value

        override suspend fun saveSession(userId: String, role: UserRole) {
            this.userId.value = userId
            this.role.value = role
        }

        override suspend fun saveAuthTokens(accessToken: String?, refreshToken: String?) {
            this.accessToken.value = accessToken
            this.refreshToken.value = refreshToken
        }

        override suspend fun clearSession() {
            this.userId.value = null
            this.role.value = UserRole.STUDENT
            this.accessToken.value = null
            this.refreshToken.value = null
        }
    }

    private class FakeSupabaseAccountApi(
        private val acceptedInviteCodes: Set<String> = setOf("FACULTY-2026"),
        private val returnAccessToken: Boolean = true
    ) : SupabaseAccountApi {
        var throwNetworkError = false

        override suspend fun register(
            apiKey: String,
            request: SupabaseAuthRegisterRequest
        ): Response<SupabaseAuthResponseDto> {
            if (throwNetworkError) throw IOException("Offline")
            val requestedRole = request.role.trim().uppercase()
            if (requestedRole == "FACULTY" && request.facultyInviteCode?.trim() !in acceptedInviteCodes) {
                return Response.error(
                    403,
                    """{"error":"Valid institutional Faculty Invite Code required for Faculty registration."}"""
                        .toResponseBody(null)
                )
            }
            val verifiedRole = if (requestedRole == "FACULTY") "FACULTY" else "STUDENT"
            val userDto = SupabaseAuthUserDto(
                id = "supa-uid-1",
                email = request.email,
                userMetadata = SupabaseUserMetadataDto(
                    fullName = request.fullName,
                    role = verifiedRole,
                    departmentOrCourse = request.departmentOrCourse
                ),
                appMetadata = SupabaseUserMetadataDto(role = verifiedRole)
            )
            return if (returnAccessToken) {
                Response.success(
                    SupabaseAuthResponseDto(
                        accessToken = "jwt-access-1",
                        refreshToken = "jwt-refresh-1",
                        expiresIn = 3600L,
                        user = userDto
                    )
                )
            } else {
                Response.success(SupabaseAuthResponseDto(user = userDto))
            }
        }

        override suspend fun deleteAccount(apiKey: String, bearer: String): Response<Unit> =
            Response.success(Unit)
    }

    private class FakeSupabaseAuthApi : SupabaseAuthApi {
        var throwNetworkError = false
        var requireEmailConfirmationOnSignUp = false
        var logoutCalls = 0
        var lastRecoverEmail: String? = null

        override suspend fun signUp(apiKey: String, request: SupabaseSignUpRequest): Response<SupabaseAuthResponseDto> {
            if (throwNetworkError) throw IOException("Offline")
            val userDto = SupabaseAuthUserDto(
                id = "supa-uid-1",
                email = request.email,
                userMetadata = request.data
            )
            return if (requireEmailConfirmationOnSignUp) {
                Response.success(SupabaseAuthResponseDto(user = userDto))
            } else {
                Response.success(
                    SupabaseAuthResponseDto(
                        accessToken = "jwt-access-1",
                        refreshToken = "jwt-refresh-1",
                        expiresIn = 3600L,
                        user = userDto
                    )
                )
            }
        }

        override suspend fun signInWithPassword(apiKey: String, request: SupabaseSignInRequest): Response<SupabaseAuthResponseDto> {
            if (throwNetworkError) throw IOException("Offline")
            if (requireEmailConfirmationOnSignUp) {
                return Response.error(400, """{"error":"Email not confirmed"}""".toResponseBody(null))
            }
            return Response.success(
                SupabaseAuthResponseDto(
                    accessToken = "jwt-access-login",
                    refreshToken = "jwt-refresh-login",
                    expiresIn = 3600L,
                    user = SupabaseAuthUserDto(
                        id = "supa-uid-1",
                        email = request.email,
                        userMetadata = SupabaseUserMetadataDto("Prof. Rao", "FACULTY", "CS202")
                    )
                )
            )
        }

        override suspend fun refreshToken(apiKey: String, request: SupabaseRefreshRequest) =
            Response.success(SupabaseAuthResponseDto(accessToken = "jwt-refreshed", refreshToken = "jwt-refresh-2"))

        override suspend fun logout(apiKey: String, bearer: String): Response<Unit> {
            logoutCalls++
            return Response.success(Unit)
        }

        override suspend fun recoverPassword(apiKey: String, request: SupabaseRecoverRequest): Response<Unit> {
            lastRecoverEmail = request.email
            return Response.success(Unit)
        }
    }

    private class StubSupabaseRestApi(
        private val acceptedInviteCodes: Set<String> = setOf("FACULTY-2026")
    ) : SupabaseRestApi {
        override suspend fun fetchPublicUser(apiKey: String, auth: String, idFilter: String, select: String) =
            emptyList<SupabasePublicUserProfileDto>()
        override suspend fun upsertPublicUser(apiKey: String, auth: String, items: List<SupabasePublicUserProfileDto>) =
            Response.success(Unit)
        override suspend fun verifyFacultyInvite(
            apiKey: String,
            auth: String,
            request: SupabaseVerifyInviteRequest
        ): Response<Boolean> = Response.success(request.inviteCode.trim() in acceptedInviteCodes)
        override suspend fun fetchSubjects(apiKey: String, auth: String, select: String) = emptyList<SupabaseSubjectDto>()
        override suspend fun upsertSubjects(apiKey: String, auth: String, items: List<SupabaseSubjectDto>) = Response.success(Unit)
        override suspend fun deleteSubject(apiKey: String, auth: String, codeFilter: String) = Response.success(Unit)
        override suspend fun fetchStudyMaterials(apiKey: String, auth: String, select: String) = emptyList<SupabaseStudyMaterialDto>()
        override suspend fun upsertStudyMaterials(apiKey: String, auth: String, items: List<SupabaseStudyMaterialDto>) = Response.success(Unit)
        override suspend fun deleteStudyMaterial(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
        override suspend fun uploadStudyMaterialFile(apiKey: String, auth: String, objectPath: String, body: RequestBody) = Response.success(Unit)
        override suspend fun downloadStudyMaterialFile(apiKey: String, auth: String, objectPath: String) =
            Response.error<okhttp3.ResponseBody>(404, "".toResponseBody(null))
        override suspend fun deleteStudyMaterialFile(apiKey: String, auth: String, objectPath: String) = Response.success(Unit)
        override suspend fun fetchQuestions(apiKey: String, auth: String, select: String) = emptyList<SupabaseQuestionDto>()
        override suspend fun upsertQuestions(apiKey: String, auth: String, items: List<SupabaseQuestionDto>) = Response.success(Unit)
        override suspend fun deleteQuestion(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
        override suspend fun fetchAnswers(apiKey: String, auth: String, select: String) = emptyList<SupabaseAnswerDto>()
        override suspend fun upsertAnswers(apiKey: String, auth: String, items: List<SupabaseAnswerDto>) = Response.success(Unit)
        override suspend fun fetchFolderComments(apiKey: String, auth: String, select: String) = emptyList<SupabaseFolderCommentDto>()
        override suspend fun upsertFolderComments(apiKey: String, auth: String, items: List<SupabaseFolderCommentDto>) = Response.success(Unit)
        override suspend fun deleteFolderComment(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
        override suspend fun fetchAnnouncements(apiKey: String, auth: String, select: String) = emptyList<SupabaseAnnouncementDto>()
        override suspend fun upsertAnnouncements(apiKey: String, auth: String, items: List<SupabaseAnnouncementDto>) = Response.success(Unit)
        override suspend fun deleteAnnouncement(apiKey: String, auth: String, idFilter: String) = Response.success(Unit)
        override suspend fun fetchAnnouncementComments(apiKey: String, auth: String, select: String) = emptyList<SupabaseAnnouncementCommentDto>()
        override suspend fun upsertAnnouncementComments(apiKey: String, auth: String, items: List<SupabaseAnnouncementCommentDto>) = Response.success(Unit)
        override suspend fun fetchStudentQueryLogs(apiKey: String, auth: String, select: String) = emptyList<com.facultyconnect.ai.data.remote.dto.SupabaseStudentQueryLogDto>()
        override suspend fun upsertStudentQueryLogs(apiKey: String, auth: String, items: List<com.facultyconnect.ai.data.remote.dto.SupabaseStudentQueryLogDto>) = Response.success(Unit)
    }
}
