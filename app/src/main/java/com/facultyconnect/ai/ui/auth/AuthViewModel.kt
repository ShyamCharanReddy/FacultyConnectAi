package com.facultyconnect.ai.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.repository.AuthRepositoryImpl
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.EmailConfirmationPendingException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AuthMode(val label: String) {
    LOGIN("Login"),
    SIGN_UP("Create Account")
}

data class AuthUiState(
    val mode: AuthMode = AuthMode.LOGIN,
    val fullName: String = "",
    val email: String = "",
    val password: String = "",
    val selectedRole: UserRole = UserRole.STUDENT,
    val courseCode: String = "",
    val facultyInviteCode: String = "",
    val fullNameError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val courseError: String? = null,
    val facultyInviteError: String? = null,
    val authError: String? = null,
    val infoMessage: String? = null,
    val isLoading: Boolean = false,
    val isSendingReset: Boolean = false
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun selectMode(mode: AuthMode) {
        _uiState.update {
            it.copy(
                mode = mode,
                fullNameError = null,
                emailError = null,
                passwordError = null,
                courseError = null,
                facultyInviteError = null,
                authError = null,
                infoMessage = null
            )
        }
    }

    fun onFullNameChanged(value: String) {
        _uiState.update { it.copy(fullName = value, fullNameError = null, authError = null, infoMessage = null) }
    }

    fun onEmailChanged(value: String) {
        _uiState.update { it.copy(email = value, emailError = null, authError = null, infoMessage = null) }
    }

    fun onPasswordChanged(value: String) {
        _uiState.update { it.copy(password = value, passwordError = null, authError = null, infoMessage = null) }
    }

    fun onRoleSelected(role: UserRole) {
        _uiState.update {
            it.copy(
                selectedRole = role,
                facultyInviteError = null,
                authError = null,
                infoMessage = null
            )
        }
    }

    fun onCourseCodeChanged(value: String) {
        _uiState.update { it.copy(courseCode = value, courseError = null, authError = null, infoMessage = null) }
    }

    fun onFacultyInviteCodeChanged(value: String) {
        _uiState.update {
            it.copy(facultyInviteCode = value, facultyInviteError = null, authError = null, infoMessage = null)
        }
    }

    fun fillDemoStudent() {
        _uiState.update {
            it.copy(
                mode = AuthMode.LOGIN,
                email = DatabaseSeeder.DEMO_STUDENT_EMAIL,
                password = DatabaseSeeder.DEMO_STUDENT_PASSWORD,
                emailError = null,
                passwordError = null,
                authError = null
            )
        }
    }

    fun fillDemoFaculty() {
        _uiState.update {
            it.copy(
                mode = AuthMode.LOGIN,
                email = DatabaseSeeder.DEMO_FACULTY_EMAIL,
                password = DatabaseSeeder.DEMO_FACULTY_PASSWORD,
                emailError = null,
                passwordError = null,
                authError = null
            )
        }
    }

    fun submit() {
        val state = _uiState.value
        if (state.isLoading) return

        if (!validate(state)) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, authError = null) }

            val result = when (state.mode) {
                AuthMode.LOGIN -> authRepository.login(
                    email = state.email,
                    password = state.password
                )
                AuthMode.SIGN_UP -> authRepository.register(
                    fullName = state.fullName,
                    email = state.email,
                    password = state.password,
                    role = state.selectedRole,
                    departmentOrCourse = state.courseCode,
                    facultyInviteCode = state.facultyInviteCode
                )
            }

            result.onFailure { error ->
                if (error is EmailConfirmationPendingException) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            mode = AuthMode.LOGIN,
                            password = "",
                            authError = null,
                            infoMessage = error.message
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            authError = error.message ?: "Authentication failed. Please try again.",
                            infoMessage = null
                        )
                    }
                }
            }.onSuccess {
                _uiState.update { it.copy(isLoading = false, authError = null, infoMessage = null) }
            }
        }
    }

    fun sendPasswordReset() {
        val state = _uiState.value
        if (state.isLoading || state.isSendingReset) return
        val cleanEmail = state.email.trim()
        if (!AuthRepositoryImpl.EMAIL_REGEX.matches(cleanEmail)) {
            _uiState.update {
                it.copy(
                    emailError = "Enter your registered email to reset password",
                    authError = null,
                    infoMessage = null
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSendingReset = true, authError = null, infoMessage = null) }
            authRepository.sendPasswordReset(cleanEmail)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isSendingReset = false,
                            infoMessage = "Password reset link sent to $cleanEmail. Check your inbox."
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSendingReset = false,
                            authError = err.message ?: "Unable to send password reset email."
                        )
                    }
                }
        }
    }

    private fun validate(state: AuthUiState): Boolean {
        val cleanEmail = state.email.trim()
        val fullNameError = if (state.mode == AuthMode.SIGN_UP && state.fullName.isBlank()) {
            "Full name is required"
        } else null

        val emailError = when {
            cleanEmail.isBlank() -> "Email address is required"
            !AuthRepositoryImpl.EMAIL_REGEX.matches(cleanEmail) -> "Enter a valid institutional email"
            else -> null
        }

        val passwordError = when {
            state.password.isBlank() -> "Password is required"
            state.password.length < AuthRepositoryImpl.MIN_PASSWORD_LENGTH ->
                "Password must be at least ${AuthRepositoryImpl.MIN_PASSWORD_LENGTH} characters"
            else -> null
        }

        val courseError = if (state.mode == AuthMode.SIGN_UP && state.courseCode.isBlank()) {
            "Course code is required"
        } else null

        val domain = cleanEmail.lowercase().substringAfter('@', "")
        val isFacultyDomain = domain.startsWith("faculty.") ||
            domain.contains(".faculty.") ||
            (domain.endsWith(".edu.in") && domain.contains("faculty"))
        val facultyInviteError = if (
            state.mode == AuthMode.SIGN_UP &&
            state.selectedRole == UserRole.FACULTY &&
            !isFacultyDomain &&
            state.facultyInviteCode.isBlank()
        ) {
            "Valid institutional Faculty Invite Code required"
        } else null

        val hasErrors = listOf(
            fullNameError,
            emailError,
            passwordError,
            courseError,
            facultyInviteError
        ).any { it != null }
        if (hasErrors) {
            _uiState.update {
                it.copy(
                    fullNameError = fullNameError,
                    emailError = emailError,
                    passwordError = passwordError,
                    courseError = courseError,
                    facultyInviteError = facultyInviteError
                )
            }
        }
        return !hasErrors
    }
}
