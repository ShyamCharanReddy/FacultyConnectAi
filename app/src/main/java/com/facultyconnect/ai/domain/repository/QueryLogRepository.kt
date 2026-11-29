package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.StudentQueryLog
import kotlinx.coroutines.flow.Flow

interface QueryLogRepository {
    fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLog>>
    suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLog>
    suspend fun getAllLogs(): List<StudentQueryLog>
    suspend fun logQuery(
        subjectCode: String,
        studentName: String,
        queryText: String,
        matchedLectureTitle: String?,
        similarityScore: Float,
        isQuestionSubmission: Boolean
    )
}
