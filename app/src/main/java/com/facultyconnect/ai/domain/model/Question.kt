package com.facultyconnect.ai.domain.model

import com.facultyconnect.ai.domain.repository.EmbeddingSpaces

enum class QuestionStatus {
    PENDING_REVIEW,
    AI_DRAFT_READY,
    RESOLVED
}

data class Question(
    val id: String,
    val courseCode: String,
    val title: String,
    val body: String,
    val authorName: String = "Student",
    val authorId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val status: QuestionStatus = QuestionStatus.PENDING_REVIEW,
    val embedding: List<Float> = emptyList(),
    val embeddingSpace: String = EmbeddingSpaces.LOCAL_TRIGRAM
)
