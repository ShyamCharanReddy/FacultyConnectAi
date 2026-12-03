package com.facultyconnect.ai.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.repository.EmbeddingSpaces

/**
 * Room entity representing a student question persisted locally.
 */
@Entity(tableName = "questions")
data class QuestionEntity(
    @PrimaryKey val id: String,
    val courseCode: String,
    val title: String,
    val body: String,
    val authorName: String,
    val authorId: String? = null,
    val createdAt: Long,
    val status: QuestionStatus,
    val embedding: List<Float>,
    @ColumnInfo(defaultValue = EmbeddingSpaces.LOCAL_TRIGRAM)
    val embeddingSpace: String = EmbeddingSpaces.LOCAL_TRIGRAM
)

fun QuestionEntity.toDomain(): Question = Question(
    id = id,
    courseCode = courseCode,
    title = title,
    body = body,
    authorName = authorName,
    authorId = authorId,
    createdAt = createdAt,
    status = status,
    embedding = embedding,
    embeddingSpace = embeddingSpace
)

fun Question.toEntity(): QuestionEntity = QuestionEntity(
    id = id,
    courseCode = courseCode,
    title = title,
    body = body,
    authorName = authorName,
    authorId = authorId,
    createdAt = createdAt,
    status = status,
    embedding = embedding,
    embeddingSpace = embeddingSpace
)
