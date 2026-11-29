package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.StudentQueryLogDao
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.domain.model.StudentQueryLog
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QueryLogRepositoryImpl @Inject constructor(
    private val studentQueryLogDao: StudentQueryLogDao,
    private val databaseSeeder: DatabaseSeeder
) : QueryLogRepository {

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
        studentQueryLogDao.insertLog(
            StudentQueryLogEntity(
                id = "qlog-${UUID.randomUUID()}",
                subjectCode = subjectCode.trim().uppercase().ifBlank { "CS101" },
                studentName = studentName.ifBlank { "Student" },
                queryText = cleanQuery,
                matchedLectureTitle = matchedLectureTitle,
                similarityScore = similarityScore,
                isQuestionSubmission = isQuestionSubmission,
                timestamp = System.currentTimeMillis()
            )
        )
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
