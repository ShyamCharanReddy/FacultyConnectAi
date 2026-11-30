package com.facultyconnect.ai.domain.repository

interface EmbeddingCache {
    suspend fun getCachedEmbeddings(): Map<String, List<Float>>
    suspend fun cacheEmbedding(cacheKey: String, embedding: List<Float>)
}
