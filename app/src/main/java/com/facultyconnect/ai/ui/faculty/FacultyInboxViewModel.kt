package com.facultyconnect.ai.ui.faculty

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.usecase.IngestLectureNotesUseCase
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class InboxTab(val label: String) {
    ALL("All"),
    NEEDS_REVIEW("Needs Review"),
    AI_DRAFT_READY("AI Draft Ready"),
    RESOLVED("Resolved")
}

data class FacultyInboxItem(
    val question: Question,
    val draftOrAnswer: Answer?
)

data class FacultyInboxData(
    val subjects: List<Subject>,
    val selectedSubjectCode: String,
    val selectedTab: InboxTab,
    val filteredItems: List<FacultyInboxItem>,
    val countsByTab: Map<InboxTab, Int>,
    val totalIndexedChunks: Int,
    val isIngestingNotes: Boolean
)

sealed interface FacultyInboxEvent {
    data class ShowMessage(val message: String) : FacultyInboxEvent
}

@HiltViewModel
class FacultyInboxViewModel @Inject constructor(
    private val questionRepository: QuestionRepository,
    private val lectureRepository: LectureRepository,
    private val subjectRepository: SubjectRepository,
    private val ingestLectureNotesUseCase: IngestLectureNotesUseCase,
    private val seedSynchronizer: SeedSynchronizer
) : ViewModel() {

    private val selectedSubjectCode = MutableStateFlow("")
    private val selectedTab = MutableStateFlow(InboxTab.ALL)
    private val isIngestingNotes = MutableStateFlow(false)
    private val retryTrigger = MutableStateFlow(0)
    private val _events = MutableSharedFlow<FacultyInboxEvent>()
    val events: SharedFlow<FacultyInboxEvent> = _events.asSharedFlow()

    private val metaFlow = combine(
        subjectRepository.observeAllSubjects(),
        selectedSubjectCode,
        selectedTab,
        isIngestingNotes
    ) { subjects, activeSubject, tab, ingesting ->
        val resolvedSubject = when {
            subjects.isEmpty() -> ""
            subjects.any { it.code == activeSubject } -> activeSubject
            else -> subjects.first().code
        }
        InboxMeta(subjects, resolvedSubject, tab, ingesting)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<UiState<FacultyInboxData>> = retryTrigger.flatMapLatest {
        combine(
            questionRepository.observeAllQuestions(),
            questionRepository.observeAllAnswers(),
            lectureRepository.observeLectureChunks(),
            metaFlow
        ) { questions, answers, chunks, meta ->
            val answersByQuestion = answers.groupBy { it.questionId }
            val allItems = questions
                .filter { it.courseCode.equals(meta.activeSubject, ignoreCase = true) }
                .map { question ->
                    val qAnswers = answersByQuestion[question.id].orEmpty()
                    val primary = qAnswers.firstOrNull { it.isApproved } ?: qAnswers.firstOrNull()
                    FacultyInboxItem(question = question, draftOrAnswer = primary)
                }

            val counts = mapOf(
                InboxTab.ALL to allItems.size,
                InboxTab.NEEDS_REVIEW to allItems.count { it.question.status == QuestionStatus.PENDING_REVIEW },
                InboxTab.AI_DRAFT_READY to allItems.count { it.question.status == QuestionStatus.AI_DRAFT_READY },
                InboxTab.RESOLVED to allItems.count { it.question.status == QuestionStatus.RESOLVED }
            )

            val filtered = when (meta.tab) {
                InboxTab.ALL -> allItems
                InboxTab.NEEDS_REVIEW -> allItems.filter { it.question.status == QuestionStatus.PENDING_REVIEW }
                InboxTab.AI_DRAFT_READY -> allItems.filter { it.question.status == QuestionStatus.AI_DRAFT_READY }
                InboxTab.RESOLVED -> allItems.filter { it.question.status == QuestionStatus.RESOLVED }
            }

            val courseChunksCount = chunks.count {
                it.courseCode.equals(meta.activeSubject, ignoreCase = true)
            }

            UiState.Success(
                FacultyInboxData(
                    subjects = meta.subjects,
                    selectedSubjectCode = meta.activeSubject,
                    selectedTab = meta.tab,
                    filteredItems = filtered,
                    countsByTab = counts,
                    totalIndexedChunks = courseChunksCount,
                    isIngestingNotes = meta.ingesting
                )
            ) as UiState<FacultyInboxData>
        }.catch { error ->
            emit(UiState.Error(error.message ?: "Failed to load faculty inbox"))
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
                // Keep UI active offline.
            }
        }
    }

    fun selectSubject(subjectCode: String) {
        selectedSubjectCode.value = subjectCode
    }

    fun selectTab(tab: InboxTab) {
        selectedTab.value = tab
    }

    fun ingestNotes(courseCode: String, lectureTitle: String, rawNotes: String) {
        if (isIngestingNotes.value) return
        viewModelScope.launch {
            isIngestingNotes.value = true
            try {
                ingestLectureNotesUseCase(
                    courseCode = courseCode,
                    lectureTitle = lectureTitle,
                    rawNotes = rawNotes
                ).onSuccess { createdChunks ->
                    _events.emit(
                        FacultyInboxEvent.ShowMessage(
                            "Indexed ${createdChunks.size} note section(s) into $courseCode."
                        )
                    )
                }.onFailure { error ->
                    _events.emit(
                        FacultyInboxEvent.ShowMessage(
                            error.message ?: "Could not ingest lecture notes."
                        )
                    )
                }
            } finally {
                isIngestingNotes.value = false
            }
        }
    }

    fun retry() {
        ensureSeedSafe()
        retryTrigger.value++
    }
}

private data class InboxMeta(
    val subjects: List<Subject>,
    val activeSubject: String,
    val tab: InboxTab,
    val ingesting: Boolean
)
