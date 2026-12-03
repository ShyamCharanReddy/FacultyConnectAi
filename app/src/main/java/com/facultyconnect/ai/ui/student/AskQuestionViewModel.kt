package com.facultyconnect.ai.ui.student

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.data.local.UserPreferencesManager
import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.DuplicateMatch
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.usecase.DetectDuplicateQuestionsUseCase
import com.facultyconnect.ai.domain.usecase.GenerateAiFirstDraftUseCase
import com.facultyconnect.ai.domain.usecase.SearchLectureContextUseCase
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QuestionListItem(
    val question: Question,
    val latestAnswer: Answer?
)

data class AskQuestionData(
    val subjects: List<Subject> = emptyList(),
    val courseCode: String = "",
    val title: String = "",
    val body: String = "",
    val duplicateMatch: DuplicateMatch? = null,
    val isCheckingDuplicate: Boolean = false,
    val isSubmitting: Boolean = false,
    val recentQuestions: List<QuestionListItem> = emptyList(),
    val indexedChunksCount: Int = 0,
    val isApiKeyConfigured: Boolean = false
)

sealed interface AskQuestionEvent {
    data class NavigateToQuestion(val questionId: String) : AskQuestionEvent
    data class ShowMessage(val message: String) : AskQuestionEvent
}

private data class FormDraftState(
    val title: String = "",
    val body: String = "",
    val duplicateMatch: DuplicateMatch? = null,
    val dismissedQuestionId: String? = null,
    val isCheckingDuplicate: Boolean = false,
    val isSubmitting: Boolean = false
)

@OptIn(FlowPreview::class)
@HiltViewModel
class AskQuestionViewModel @Inject constructor(
    private val questionRepository: QuestionRepository,
    private val lectureRepository: LectureRepository,
    private val subjectRepository: SubjectRepository,
    private val aiRepository: AiRepository,
    private val authRepository: AuthRepository,
    private val queryLogRepository: QueryLogRepository,
    private val detectDuplicateQuestionsUseCase: DetectDuplicateQuestionsUseCase,
    private val generateAiFirstDraftUseCase: GenerateAiFirstDraftUseCase,
    private val searchLectureContextUseCase: SearchLectureContextUseCase,
    private val preferencesManager: UserPreferencesManager,
    private val seedSynchronizer: SeedSynchronizer
) : ViewModel() {

    private var lastLoggedDebounceQuery: String = ""

    private val formState = MutableStateFlow(FormDraftState())
    private val retryTrigger = MutableStateFlow(0)
    private val _events = MutableSharedFlow<AskQuestionEvent>()
    val events: SharedFlow<AskQuestionEvent> = _events.asSharedFlow()

    private val feedFlow = combine(
        subjectRepository.observeAllSubjects(),
        questionRepository.observeAllQuestions(),
        questionRepository.observeAllAnswers(),
        lectureRepository.observeLectureChunks(),
        preferencesManager.selectedCourseFlow
    ) { subjects, questions, answers, chunks, courseCode ->
        val activeCourse = when {
            subjects.isEmpty() -> ""
            subjects.any { it.code == courseCode } -> courseCode
            else -> subjects.first().code
        }
        val answersByQuestion = answers.groupBy { it.questionId }
        val items = if (activeCourse.isBlank()) {
            emptyList()
        } else {
            questions
                .filter { it.courseCode == activeCourse }
                .map { q ->
                    val qAnswers = answersByQuestion[q.id].orEmpty()
                    val best = qAnswers.firstOrNull { it.isApproved } ?: qAnswers.firstOrNull()
                    QuestionListItem(question = q, latestAnswer = best)
                }
        }
        val courseChunksCount = if (activeCourse.isBlank()) 0 else chunks.count { it.courseCode == activeCourse }
        FeedSnapshot(subjects, items, courseChunksCount, activeCourse)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<UiState<AskQuestionData>> = retryTrigger.flatMapLatest {
        combine(
            feedFlow,
            formState
        ) { snapshot, form ->
            val visibleDuplicate = form.duplicateMatch?.takeIf {
                it.matchedQuestion.id != form.dismissedQuestionId
            }
            UiState.Success(
                AskQuestionData(
                    subjects = snapshot.subjects,
                    courseCode = snapshot.activeCourse,
                    title = form.title,
                    body = form.body,
                    duplicateMatch = visibleDuplicate,
                    isCheckingDuplicate = form.isCheckingDuplicate,
                    isSubmitting = form.isSubmitting,
                    recentQuestions = snapshot.items,
                    indexedChunksCount = snapshot.courseChunksCount,
                    isApiKeyConfigured = aiRepository.isApiKeyConfigured
                )
            ) as UiState<AskQuestionData>
        }.catch { error ->
            emit(UiState.Error(error.message ?: "Failed to load questions"))
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UiState.Loading
    )

    init {
        ensureSeedSafe()
        observeDebouncedDuplicateCheck()
    }

    private fun ensureSeedSafe() {
        viewModelScope.launch {
            try {
                seedSynchronizer.ensureReady()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep UI reactive from Room cache if initial seed/upgrade throws offline.
            }
        }
    }

    private fun observeDebouncedDuplicateCheck() {
        viewModelScope.launch {
            combine(
                formState.map { it.title to it.body }.distinctUntilChanged(),
                preferencesManager.selectedCourseFlow
            ) { (title, body), course ->
                Triple(title, body, course)
            }
                .debounce(DUPLICATE_DEBOUNCE_MS)
                .collectLatest { (title, body, course) ->
                    val combinedLength = title.trim().length + body.trim().length
                    if (course.isBlank() || combinedLength < 8) {
                        formState.update {
                            it.copy(duplicateMatch = null, isCheckingDuplicate = false)
                        }
                        return@collectLatest
                    }

                    formState.update { it.copy(isCheckingDuplicate = true) }
                    try {
                        val match = detectDuplicateQuestionsUseCase(
                            title = title,
                            body = body,
                            courseCode = course
                        )
                        val queryText = listOf(title.trim(), body.trim())
                            .filter { it.isNotBlank() }
                            .joinToString("\n")
                        val dedupKey = "$course|$queryText"
                        if (queryText.length >= 15 && dedupKey != lastLoggedDebounceQuery) {
                            lastLoggedDebounceQuery = dedupKey
                            val topLecture = searchLectureContextUseCase(
                                queryText = queryText,
                                courseCode = course,
                                topK = 1
                            ).firstOrNull()
                            val studentName = authRepository.currentUserFlow.firstOrNull()?.fullName
                                ?: "Student"
                            queryLogRepository.logQuery(
                                subjectCode = course,
                                studentName = studentName,
                                queryText = queryText,
                                matchedLectureTitle = topLecture?.chunk?.lectureTitle,
                                similarityScore = topLecture?.score ?: 0f,
                                isQuestionSubmission = false
                            )
                        }
                        formState.update {
                            it.copy(
                                duplicateMatch = match,
                                isCheckingDuplicate = false
                            )
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        formState.update { it.copy(isCheckingDuplicate = false) }
                    }
                }
        }
    }

    fun selectCourse(subjectCode: String) {
        viewModelScope.launch {
            preferencesManager.setSelectedCourse(subjectCode)
        }
    }

    fun onTitleChanged(newTitle: String) {
        formState.update { it.copy(title = newTitle, dismissedQuestionId = null) }
    }

    fun onBodyChanged(newBody: String) {
        formState.update { it.copy(body = newBody, dismissedQuestionId = null) }
    }

    fun dismissDuplicateBanner(questionId: String) {
        formState.update { it.copy(dismissedQuestionId = questionId) }
    }

    fun submitQuestion() {
        val snapshot = formState.value
        if (snapshot.isSubmitting) return
        if (snapshot.title.isBlank()) {
            viewModelScope.launch {
                _events.emit(AskQuestionEvent.ShowMessage("Please enter a question title."))
            }
            return
        }

        viewModelScope.launch {
            val activeCourse = (uiState.value as? UiState.Success)?.data?.courseCode.orEmpty()
            if (activeCourse.isBlank()) {
                _events.emit(
                    AskQuestionEvent.ShowMessage("No subject available yet. Ask your faculty to add a subject first.")
                )
                return@launch
            }
            formState.update { it.copy(isSubmitting = true) }
            try {
                val currentUser = authRepository.currentUserFlow.firstOrNull()
                val authorName = currentUser?.fullName?.takeIf { it.isNotBlank() } ?: "Student"
                val result = generateAiFirstDraftUseCase(
                    courseCode = activeCourse,
                    title = snapshot.title,
                    body = snapshot.body,
                    authorName = authorName
                )
                result.onSuccess { createdQuestion ->
                    formState.value = FormDraftState()
                    _events.emit(AskQuestionEvent.NavigateToQuestion(createdQuestion.id))
                }.onFailure { error ->
                    _events.emit(
                        AskQuestionEvent.ShowMessage(
                            error.message ?: "Unable to submit question right now."
                        )
                    )
                }
            } finally {
                formState.update { it.copy(isSubmitting = false) }
            }
        }
    }

    fun retry() {
        ensureSeedSafe()
        retryTrigger.value++
    }

    companion object {
        const val DUPLICATE_DEBOUNCE_MS = 500L
    }
}

private data class FeedSnapshot(
    val subjects: List<Subject>,
    val items: List<QuestionListItem>,
    val courseChunksCount: Int,
    val activeCourse: String
)
