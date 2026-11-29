package com.facultyconnect.ai.data.remote

import com.facultyconnect.ai.data.remote.dto.SupabaseAuthResponseDto
import com.facultyconnect.ai.data.remote.dto.SupabaseRecoverRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseRefreshRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignInRequest
import com.facultyconnect.ai.data.remote.dto.SupabaseSignUpRequest
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

interface SupabaseAuthApi {

    @POST("auth/v1/signup")
    suspend fun signUp(
        @Header("apikey") apiKey: String,
        @Body request: SupabaseSignUpRequest
    ): Response<SupabaseAuthResponseDto>

    @POST("auth/v1/token?grant_type=password")
    suspend fun signInWithPassword(
        @Header("apikey") apiKey: String,
        @Body request: SupabaseSignInRequest
    ): Response<SupabaseAuthResponseDto>

    @POST("auth/v1/token?grant_type=refresh_token")
    suspend fun refreshToken(
        @Header("apikey") apiKey: String,
        @Body request: SupabaseRefreshRequest
    ): Response<SupabaseAuthResponseDto>

    @POST("auth/v1/logout")
    suspend fun logout(
        @Header("apikey") apiKey: String,
        @Header("Authorization") bearer: String
    ): Response<Unit>

    @POST("auth/v1/recover")
    suspend fun recoverPassword(
        @Header("apikey") apiKey: String,
        @Body request: SupabaseRecoverRequest
    ): Response<Unit>
}
