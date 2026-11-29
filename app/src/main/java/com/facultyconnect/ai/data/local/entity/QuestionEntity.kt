package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus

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
    val createdAt: Long,
    val status: QuestionStatus,
    val embedding: List<Float>
)

fun QuestionEntity.toDomain(): Question = Question(
    id = id,
    courseCode = courseCode,
    title = title,
    body = body,
    authorName = authorName,
    createdAt = createdAt,
    status = status,
    embedding = embedding
)

fun Question.toEntity(): QuestionEntity = QuestionEntity(
    id = id,
    courseCode = courseCode,
    title = title,
    body = body,
    authorName = authorName,
    createdAt = createdAt,
    status = status,
    embedding = embedding
)
