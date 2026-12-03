package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.Answer

/**
 * Room entity representing either an AI first-draft answer or a faculty-approved response.
 */
@Entity(
    tableName = "answers",
    foreignKeys = [
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["questionId"])]
)
data class AnswerEntity(
    @PrimaryKey val id: String,
    val questionId: String,
    val authorName: String,
    val authorId: String? = null,
    val content: String,
    val createdAt: Long,
    val isAiDraft: Boolean,
    val isApproved: Boolean,
    val citedSources: List<String>
)

fun AnswerEntity.toDomain(): Answer = Answer(
    id = id,
    questionId = questionId,
    authorName = authorName,
    authorId = authorId,
    content = content,
    createdAt = createdAt,
    isAiDraft = isAiDraft,
    isApproved = isApproved,
    citedSources = citedSources
)

fun Answer.toEntity(): AnswerEntity = AnswerEntity(
    id = id,
    questionId = questionId,
    authorName = authorName,
    authorId = authorId,
    content = content,
    createdAt = createdAt,
    isAiDraft = isAiDraft,
    isApproved = isApproved,
    citedSources = citedSources
)
