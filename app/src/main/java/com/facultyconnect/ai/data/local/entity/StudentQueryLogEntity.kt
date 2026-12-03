package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "student_query_logs")
data class StudentQueryLogEntity(
    @PrimaryKey val id: String,
    val subjectCode: String,
    val studentName: String,
    val authorId: String? = null,
    val queryText: String,
    val matchedLectureTitle: String?,
    val similarityScore: Float,
    val isQuestionSubmission: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)
