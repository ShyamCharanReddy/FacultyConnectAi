package com.facultyconnect.ai.data.remote.dto

import kotlinx.serialization.Serializable

/**
 * Request body for Google AI Studio's text-embedding-004 :embedContent endpoint.
 */
@Serializable
data class EmbeddingRequest(
    val model: String = "models/text-embedding-004",
    val content: EmbeddingContent,
    val taskType: String? = null
)

@Serializable
data class EmbeddingContent(
    val parts: List<EmbeddingPart>
)

@Serializable
data class EmbeddingPart(
    val text: String
)
