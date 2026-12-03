package com.facultyconnect.ai.data.remote

import com.facultyconnect.ai.data.remote.dto.SupabaseAuthRegisterRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseAuthResponseDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

interface SupabaseAccountApi {
    @POST("functions/v1/auth-register")
    suspend fun register(
        @Header("apikey") apiKey: String,
        @Body request: SupabaseAuthRegisterRequest
    ): Response<SupabaseAuthResponseDto>

    @POST("functions/v1/delete-account")
    suspend fun deleteAccount(
        @Header("apikey") apiKey: String,
        @Header("Authorization") bearer: String
    ): Response<Unit>
}
