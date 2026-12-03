package com.facultyconnect.ai.data.remote

import com.facultyconnect.ai.data.remote.dto.EmbeddingRequest
import com.facultyconnect.ai.data.remote.dto.EmbeddingResponse
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

/**
 * Retrofit service for Google AI Studio embedding generation.
 */
interface GeminiEmbeddingApi {
    @POST("v1beta/models/text-embedding-004:embedContent")
    suspend fun embedContent(
        @Header("x-goog-api-key") apiKey: String,
        @Body request: EmbeddingRequest
    ): EmbeddingResponse
}
