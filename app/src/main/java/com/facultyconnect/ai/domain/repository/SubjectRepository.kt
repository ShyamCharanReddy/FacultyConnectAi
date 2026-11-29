package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.Subject
import kotlinx.coroutines.flow.Flow

interface SubjectRepository {
    fun observeAllSubjects(): Flow<List<Subject>>
    suspend fun getAllSubjects(): List<Subject>
    suspend fun createSubject(
        code: String,
        name: String,
        description: String,
        createdBy: String
    ): Result<Subject>
    suspend fun deleteSubject(code: String): Result<Unit>
    suspend fun ensureSeeded()
}
