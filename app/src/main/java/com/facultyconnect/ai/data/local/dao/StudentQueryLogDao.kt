package com.facultyconnect.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudentQueryLogDao {
    @Query("SELECT * FROM student_query_logs WHERE subjectCode = :subjectCode ORDER BY timestamp DESC")
    fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLogEntity>>

    @Query("SELECT * FROM student_query_logs WHERE subjectCode = :subjectCode ORDER BY timestamp DESC")
    suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLogEntity>

    @Query("SELECT * FROM student_query_logs ORDER BY timestamp DESC")
    suspend fun getAllLogs(): List<StudentQueryLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: StudentQueryLogEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLogs(logs: List<StudentQueryLogEntity>)

    @Query("SELECT COUNT(*) FROM student_query_logs")
    suspend fun countLogs(): Int
}
