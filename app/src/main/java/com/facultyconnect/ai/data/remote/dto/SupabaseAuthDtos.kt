package com.facultyconnect.ai.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseUserMetadataDto(
    @SerialName("full_name") val fullName: String? = null,
    val role: String? = null,
    @SerialName("department_or_course") val departmentOrCourse: String? = null,
    @SerialName("faculty_invite_code") val facultyInviteCode: String? = null
)

@Serializable
data class SupabaseSignUpRequest(
    val email: String,
    val password: String,
    val data: SupabaseUserMetadataDto
)

@Serializable
data class SupabaseAuthRegisterRequest(
    val email: String,
    val password: String,
    val fullName: String,
    val role: String,
    val departmentOrCourse: String = "GENERAL",
    val facultyInviteCode: String? = null
)

@Serializable
data class SupabaseSignInRequest(
    val email: String,
    val password: String
)

@Serializable
data class SupabaseRefreshRequest(
    @SerialName("refresh_token") val refreshToken: String
)

@Serializable
data class SupabaseRecoverRequest(
    val email: String
)

@Serializable
data class SupabaseVerifyInviteRequest(
    @SerialName("invite_code") val inviteCode: String
)

@Serializable
data class SupabaseAuthUserDto(
    val id: String,
    val email: String? = null,
    @SerialName("user_metadata") val userMetadata: SupabaseUserMetadataDto? = null,
    @SerialName("app_metadata") val appMetadata: SupabaseUserMetadataDto? = null
)

@Serializable
data class SupabaseAuthResponseDto(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    val user: SupabaseAuthUserDto? = null,
    val id: String? = null,
    val email: String? = null,
    @SerialName("user_metadata") val userMetadata: SupabaseUserMetadataDto? = null,
    @SerialName("error_description") val errorDescription: String? = null,
    val error: String? = null,
    val msg: String? = null,
    val message: String? = null
) {
    fun resolvedUser(): SupabaseAuthUserDto? =
        user ?: id?.takeIf { it.isNotBlank() }?.let {
            SupabaseAuthUserDto(
                id = it,
                email = email,
                userMetadata = userMetadata
            )
        }
}

@Serializable
data class SupabasePublicUserProfileDto(
    val id: String,
    @SerialName("full_name") val fullName: String,
    val email: String,
    @SerialName("password_hash") val passwordHash: String = "supabase_auth",
    val role: String,
    @SerialName("department_or_course") val departmentOrCourse: String = "GENERAL",
    @SerialName("created_at") val createdAt: Long
)
