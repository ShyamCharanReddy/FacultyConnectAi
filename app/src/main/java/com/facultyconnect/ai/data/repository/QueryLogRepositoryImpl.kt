package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.StudentQueryLogDao
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.domain.model.StudentQueryLog
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QueryLogRepositoryImpl @Inject constructor(
    private val studentQueryLogDao: StudentQueryLogDao,
    private val databaseSeeder: DatabaseSeeder,
    private val sessionPreferences: SessionPreferences,
    private val supabaseSyncRepository: SupabaseSyncRepository
) : QueryLogRepository {

    constructor(
        studentQueryLogDao: StudentQueryLogDao,
        databaseSeeder: DatabaseSeeder
    ) : this(studentQueryLogDao, databaseSeeder, EmptyPrefs, NoOpSupabaseSyncRepository)

    override fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLog>> {
        return studentQueryLogDao.observeLogsBySubject(subjectCode).map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLog> {
        databaseSeeder.ensureSeeded()
        return studentQueryLogDao.getLogsBySubject(subjectCode).map { it.toDomain() }
    }

    override suspend fun getAllLogs(): List<StudentQueryLog> {
        databaseSeeder.ensureSeeded()
        return studentQueryLogDao.getAllLogs().map { it.toDomain() }
    }

    override suspend fun logQuery(
        subjectCode: String,
        studentName: String,
        queryText: String,
        matchedLectureTitle: String?,
        similarityScore: Float,
        isQuestionSubmission: Boolean
    ) {
        val cleanQuery = queryText.trim()
        if (cleanQuery.isBlank()) return
        databaseSeeder.ensureSeeded()
        val entry = StudentQueryLogEntity(
            id = "qlog-${UUID.randomUUID()}",
            subjectCode = subjectCode.trim().uppercase().ifBlank { "CS101" },
            studentName = studentName.ifBlank { "Student" },
            authorId = sessionPreferences.currentUserIdFlow.first(),
            queryText = cleanQuery,
            matchedLectureTitle = matchedLectureTitle,
            similarityScore = similarityScore,
            isQuestionSubmission = isQuestionSubmission,
            timestamp = System.currentTimeMillis()
        )
        studentQueryLogDao.insertLog(entry)
        supabaseSyncRepository.pushQueryLog(entry)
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

    private fun StudentQueryLogEntity.toDomain(): StudentQueryLog = StudentQueryLog(
        id = id,
        subjectCode = subjectCode,
        studentName = studentName,
        queryText = queryText,
        matchedLectureTitle = matchedLectureTitle,
        similarityScore = similarityScore,
        isQuestionSubmission = isQuestionSubmission,
        timestamp = timestamp
    )
}
