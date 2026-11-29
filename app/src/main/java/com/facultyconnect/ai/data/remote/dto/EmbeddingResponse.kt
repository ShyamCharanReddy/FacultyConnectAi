package com.facultyconnect.ai.data.remote.dto

import kotlinx.serialization.Serializable

/**
 * Response payload from Google AI Studio's text-embedding-004 :embedContent endpoint.
 */
@Serializable
data class EmbeddingResponse(
    val embedding: ContentEmbedding
)

@Serializable
data class ContentEmbedding(
    val values: List<Float> = emptyList()
)
