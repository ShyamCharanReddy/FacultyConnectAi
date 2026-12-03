package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.User
import com.facultyconnect.ai.domain.model.UserRole
import kotlinx.coroutines.flow.Flow

class EmailConfirmationPendingException(
    message: String = "Account created! Please check your email to confirm your address before signing in."
) : Exception(message)

interface AuthRepository {
    val currentUserIdFlow: Flow<String?>
    val currentUserFlow: Flow<User?>

    suspend fun register(
        fullName: String,
        email: String,
        password: String,
        role: UserRole,
        departmentOrCourse: String = "CS101",
        facultyInviteCode: String = ""
    ): Result<User>

    suspend fun login(
        email: String,
        password: String
    ): Result<User>

    suspend fun sendPasswordReset(email: String): Result<Unit>

    suspend fun logout()

    suspend fun deleteAccount(): Result<Unit>
}
