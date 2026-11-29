package com.facultyconnect.ai.domain.repository

/**
 * Domain contract ensuring initial course data and embeddings are ready for search.
 */
interface SeedSynchronizer {
    suspend fun ensureReady()
}
