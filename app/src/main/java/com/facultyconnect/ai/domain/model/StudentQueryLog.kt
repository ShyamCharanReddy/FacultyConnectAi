package com.facultyconnect.ai.domain.model

data class StudentQueryLog(
    val id: String,
    val subjectCode: String,
    val studentName: String,
    val queryText: String,
    val matchedLectureTitle: String?,
    val similarityScore: Float,
    val isQuestionSubmission: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)
