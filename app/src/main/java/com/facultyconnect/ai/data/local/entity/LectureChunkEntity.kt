package com.facultyconnect.ai.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.repository.EmbeddingSpaces

/**
 * Room entity storing an embedded lecture excerpt for on-device RAG vector search.
 */
@Entity(tableName = "lecture_chunks")
data class LectureChunkEntity(
    @PrimaryKey val id: String,
    val courseCode: String,
    val lectureTitle: String,
    val content: String,
    val embedding: List<Float>,
    val materialId: String? = null,
    @ColumnInfo(defaultValue = EmbeddingSpaces.LOCAL_TRIGRAM)
    val embeddingSpace: String = EmbeddingSpaces.LOCAL_TRIGRAM
)

fun LectureChunkEntity.toDomain(): LectureChunk = LectureChunk(
    id = id,
    courseCode = courseCode,
    lectureTitle = lectureTitle,
    content = content,
    embedding = embedding,
    materialId = materialId,
    embeddingSpace = embeddingSpace
)

fun LectureChunk.toEntity(): LectureChunkEntity = LectureChunkEntity(
    id = id,
    courseCode = courseCode,
    lectureTitle = lectureTitle,
    content = content,
    embedding = embedding,
    materialId = materialId,
    embeddingSpace = embeddingSpace
)
