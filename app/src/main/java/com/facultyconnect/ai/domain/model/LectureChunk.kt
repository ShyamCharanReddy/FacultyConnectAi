package com.facultyconnect.ai.domain.model

import com.facultyconnect.ai.domain.repository.EmbeddingSpaces

data class LectureChunk(
    val id: String,
    val courseCode: String,
    val lectureTitle: String,
    val content: String,
    val embedding: List<Float> = emptyList(),
    val materialId: String? = null,
    val embeddingSpace: String = EmbeddingSpaces.LOCAL_TRIGRAM
)
