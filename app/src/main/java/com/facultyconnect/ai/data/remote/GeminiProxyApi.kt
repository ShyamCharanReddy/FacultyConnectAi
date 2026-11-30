package com.facultyconnect.ai.data.remote

import com.facultyconnect.ai.data.remote.dto.GeminiProxyRequest
import com.facultyconnect.ai.data.remote.dto.GeminiProxyResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

interface GeminiProxyApi {
    @POST("functions/v1/gemini-proxy")
    suspend fun invokeProxy(
        @Header("Authorization") bearerAuth: String,
        @Header("apikey") apiKey: String,
        @Body request: GeminiProxyRequest
    ): Response<GeminiProxyResponse>
}
