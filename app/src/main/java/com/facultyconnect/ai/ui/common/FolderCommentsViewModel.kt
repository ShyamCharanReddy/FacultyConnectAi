package com.facultyconnect.ai.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.FolderComment
import com.facultyconnect.ai.domain.model.User
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.FolderCommentRepository
import com.facultyconnect.ai.util.runSuspendCatching
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FolderCommentsUiState(
    val comments: List<FolderComment> = emptyList(),
    val currentUser: User? = null,
    val isPosting: Boolean = false
)

@HiltViewModel
class FolderCommentsViewModel @Inject constructor(
    private val folderCommentRepository: FolderCommentRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val scopeKey = MutableStateFlow("" to "ALL")
    private val isPosting = MutableStateFlow(false)
    private val _errors = MutableSharedFlow<String>()
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val commentsFlow = scopeKey.flatMapLatest { (subject, folder) ->
        folderCommentRepository.observeComments(subject, folder)
    }

    val uiState: StateFlow<FolderCommentsUiState> = combine(
        commentsFlow,
        authRepository.currentUserFlow,
        isPosting
    ) { comments, user, posting ->
        FolderCommentsUiState(
            comments = comments,
            currentUser = user,
            isPosting = posting
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = FolderCommentsUiState()
    )

    fun setScope(subjectCode: String, folderCategory: String) {
        val next = subjectCode to folderCategory
        if (scopeKey.value != next) {
            scopeKey.value = next
        }
    }

    fun postComment(
        messageText: String,
        imageUri: String?,
        onSuccess: () -> Unit = {}
    ) {
        if (isPosting.value) return
        val (subject, folder) = scopeKey.value
        viewModelScope.launch {
            isPosting.value = true
            try {
                val user = authRepository.currentUserFlow.firstOrNull()
                folderCommentRepository.addComment(
                    subjectCode = subject,
                    folderCategory = folder,
                    authorName = user?.fullName ?: "Member",
                    authorRole = user?.role ?: UserRole.STUDENT,
                    messageText = messageText,
                    imageUri = imageUri
                ).onSuccess {
                    onSuccess()
                }.onFailure { error ->
                    _errors.emit(error.message ?: "Could not post comment.")
                }
            } finally {
                isPosting.value = false
            }
        }
    }

    fun deleteComment(commentId: String) {
        viewModelScope.launch {
            runSuspendCatching {
                folderCommentRepository.deleteComment(commentId)
            }.onFailure { error ->
                _errors.emit(error.message ?: "Could not delete comment.")
            }
        }
    }
}
