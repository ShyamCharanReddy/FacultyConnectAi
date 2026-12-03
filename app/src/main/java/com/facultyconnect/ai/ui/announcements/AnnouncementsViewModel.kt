package com.facultyconnect.ai.ui.announcements

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.Announcement
import com.facultyconnect.ai.domain.model.AnnouncementPriority
import com.facultyconnect.ai.domain.model.AnnouncementThread
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.AnnouncementsRepository
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AnnouncementsData(
    val subjects: List<Subject>,
    val selectedSubjectFilter: String, // "ALL" or subject code
    val threads: List<AnnouncementThread>,
    val currentUserRole: UserRole,
    val currentUserName: String,
    val unreadCount: Int
)

@HiltViewModel
class AnnouncementsViewModel @Inject constructor(
    private val announcementsRepository: AnnouncementsRepository,
    private val subjectRepository: SubjectRepository,
    private val authRepository: AuthRepository,
    private val seedSynchronizer: SeedSynchronizer
) : ViewModel() {

    private val selectedSubjectFilter = MutableStateFlow("ALL")
    private val retryTrigger = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val filteredThreadsFlow = selectedSubjectFilter.flatMapLatest { filter ->
        announcementsRepository.observeAnnouncementThreads(filter)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<UiState<AnnouncementsData>> = retryTrigger.flatMapLatest {
        combine(
            subjectRepository.observeAllSubjects(),
            selectedSubjectFilter,
            filteredThreadsFlow,
            authRepository.currentUserFlow,
            announcementsRepository.observeUnreadCount()
        ) { subjects, activeFilter, threads, user, unread ->
            UiState.Success(
                AnnouncementsData(
                    subjects = subjects,
                    selectedSubjectFilter = activeFilter,
                    threads = threads,
                    currentUserRole = user?.role ?: UserRole.STUDENT,
                    currentUserName = user?.fullName ?: "User",
                    unreadCount = unread
                )
            ) as UiState<AnnouncementsData>
        }.catch { error ->
            emit(UiState.Error(error.message ?: "Failed to load announcements."))
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UiState.Loading
    )

    init {
        ensureSeedSafe()
    }

    private fun ensureSeedSafe() {
        viewModelScope.launch {
            try {
                seedSynchronizer.ensureReady()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep Room collection active offline.
            }
        }
    }

    fun selectSubjectFilter(subjectCode: String) {
        selectedSubjectFilter.value = subjectCode
    }

    fun markAllAsReadIfStudent() {
        viewModelScope.launch {
            val user = authRepository.currentUserFlow.firstOrNull()
            if (user?.role == UserRole.STUDENT) {
                announcementsRepository.markAllAsRead()
            }
        }
    }

    fun saveAnnouncement(
        editingAnnouncement: Announcement?,
        subjectCode: String,
        title: String,
        body: String,
        priority: AnnouncementPriority,
        isPinned: Boolean,
        allowStudentComments: Boolean,
        attachmentName: String?,
        attachmentUri: String?,
        onComplete: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val user = authRepository.currentUserFlow.firstOrNull()
            val authorName = user?.fullName ?: "Faculty"
            val result = if (editingAnnouncement == null) {
                announcementsRepository.createAnnouncement(
                    subjectCode = subjectCode,
                    title = title,
                    body = body,
                    priority = priority,
                    isPinned = isPinned,
                    allowStudentComments = allowStudentComments,
                    attachmentName = attachmentName,
                    attachmentUri = attachmentUri,
                    authorName = authorName
                ).map { }
            } else {
                announcementsRepository.updateAnnouncement(
                    editingAnnouncement.copy(
                        subjectCode = subjectCode,
                        title = title,
                        body = body,
                        priority = priority,
                        isPinned = isPinned,
                        allowStudentComments = allowStudentComments,
                        attachmentName = attachmentName,
                        attachmentUri = attachmentUri
                    )
                ).map { }
            }
            onComplete(result)
        }
    }

    fun togglePin(announcement: Announcement) {
        viewModelScope.launch {
            announcementsRepository.updateAnnouncement(
                announcement.copy(isPinned = !announcement.isPinned)
            )
        }
    }

    fun deleteAnnouncement(announcementId: String, onComplete: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            onComplete(announcementsRepository.deleteAnnouncement(announcementId))
        }
    }

    fun postComment(
        announcementId: String,
        commentText: String,
        onComplete: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val user = authRepository.currentUserFlow.firstOrNull()
            val result = announcementsRepository.addComment(
                announcementId = announcementId,
                authorName = user?.fullName ?: "Student",
                authorRole = user?.role ?: UserRole.STUDENT,
                commentText = commentText
            )
            onComplete(result)
        }
    }

    fun retry() {
        ensureSeedSafe()
        retryTrigger.value++
    }
}
