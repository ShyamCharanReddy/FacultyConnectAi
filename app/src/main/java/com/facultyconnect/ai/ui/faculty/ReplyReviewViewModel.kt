package com.facultyconnect.ai.ui.faculty

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import com.facultyconnect.ai.domain.usecase.GenerateFacultyReplyDraftUseCase
import com.facultyconnect.ai.domain.usecase.SearchLectureContextUseCase
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ReplyReviewData(
    val question: Question,
    val primaryAnswer: Answer?,
    val citedChunks: List<ScoredLectureChunk>,
    val draftText: String,
    val isRefining: Boolean,
    val isApproving: Boolean
)

sealed interface ReplyReviewEvent {
    data class ShowMessage(val message: String) : ReplyReviewEvent
    data object ApprovedAndNotified : ReplyReviewEvent
}

private data class EditorState(
    val draftText: String = "",
    val initializedFromAnswerId: String? = null,
    val isRefining: Boolean = false,
    val isApproving: Boolean = false
)

@HiltViewModel
class ReplyReviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val questionRepository: QuestionRepository,
    private val aiRepository: AiRepository,
    private val authRepository: AuthRepository,
    private val searchLectureContextUseCase: SearchLectureContextUseCase,
    private val generateFacultyReplyDraftUseCase: GenerateFacultyReplyDraftUseCase
) : ViewModel() {

    private val questionId: String = savedStateHandle.get<String>("questionId").orEmpty()
    private val citedChunksFlow = MutableStateFlow<List<ScoredLectureChunk>>(emptyList())
    private val editorState = MutableStateFlow(EditorState())
    private val _events = MutableSharedFlow<ReplyReviewEvent>()
    val events: SharedFlow<ReplyReviewEvent> = _events.asSharedFlow()

    val uiState: StateFlow<UiState<ReplyReviewData>> = combine(
        questionRepository.observeQuestion(questionId),
        questionRepository.observeAnswersForQuestion(questionId),
        citedChunksFlow,
        editorState
    ) { question, answers, chunks, editor ->
        if (question == null) {
            UiState.Error("Question not found.", retryable = false)
        } else {
            val primaryAnswer = answers.firstOrNull { it.isApproved } ?: answers.firstOrNull()
            val currentDraft = if (editor.initializedFromAnswerId == null && primaryAnswer != null) {
                primaryAnswer.content
            } else {
                editor.draftText
            }
            UiState.Success(
                ReplyReviewData(
                    question = question,
                    primaryAnswer = primaryAnswer,
                    citedChunks = chunks,
                    draftText = currentDraft,
                    isRefining = editor.isRefining,
                    isApproving = editor.isApproving
                )
            )
        }
    }.catch { error ->
        emit(UiState.Error(error.message ?: "Failed to load reply editor"))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UiState.Loading
    )

    init {
        loadCitedLectures()
        viewModelScope.launch {
            questionRepository.observeAnswersForQuestion(questionId).collect { answers ->
                val primaryAnswer = answers.firstOrNull { it.isApproved } ?: answers.firstOrNull()
                if (primaryAnswer != null && editorState.value.initializedFromAnswerId == null) {
                    editorState.update {
                        if (it.initializedFromAnswerId == null) {
                            it.copy(
                                draftText = primaryAnswer.content,
                                initializedFromAnswerId = primaryAnswer.id
                            )
                        } else {
                            it
                        }
                    }
                }
            }
        }
    }

    fun loadCitedLectures() {
        viewModelScope.launch {
            try {
                val question = questionRepository.getQuestionById(questionId) ?: return@launch
                val chunks = searchLectureContextUseCase(
                    queryText = "${question.title}\n${question.body}",
                    courseCode = question.courseCode,
                    topK = SearchLectureContextUseCase.DEFAULT_TOP_K,
                    precomputedEmbedding = question.embedding.takeIf { it.isNotEmpty() },
                    precomputedSpace = question.embeddingSpace
                )
                citedChunksFlow.value = chunks
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep UI usable even if semantic context search fails offline.
            }
        }
    }

    fun onDraftChanged(text: String) {
        editorState.update {
            it.copy(
                draftText = text,
                initializedFromAnswerId = it.initializedFromAnswerId ?: "manual"
            )
        }
    }

    fun refineWithAi(instruction: String) {
        val currentState = (uiState.value as? UiState.Success)?.data ?: return
        if (editorState.value.isRefining || instruction.isBlank()) return

        viewModelScope.launch {
            editorState.update { it.copy(isRefining = true) }
            try {
                val result = if (currentState.draftText.isBlank()) {
                    aiRepository.generateAcademicFirstDraft(
                        questionTitle = currentState.question.title,
                        questionBody = currentState.question.body,
                        lectureChunks = currentState.citedChunks.map { it.chunk }
                    ).map { it.text }
                } else {
                    generateFacultyReplyDraftUseCase(
                        question = currentState.question,
                        currentDraft = currentState.draftText,
                        instruction = instruction
                    )
                }

                result.onSuccess { updatedText ->
                    editorState.update {
                        it.copy(
                            draftText = updatedText,
                            initializedFromAnswerId = it.initializedFromAnswerId ?: "ai-refined"
                        )
                    }
                }.onFailure { error ->
                    _events.emit(
                        ReplyReviewEvent.ShowMessage(
                            error.message ?: "Failed to refine draft with AI."
                        )
                    )
                }
            } finally {
                editorState.update { it.copy(isRefining = false) }
            }
        }
    }

    fun oneClickApprove(facultyName: String = "Faculty Approved") {
        val currentState = (uiState.value as? UiState.Success)?.data ?: return
        if (editorState.value.isApproving) return
        val finalContent = currentState.draftText.trim()
        if (finalContent.isBlank()) {
            viewModelScope.launch {
                _events.emit(ReplyReviewEvent.ShowMessage("Please enter or generate a reply before approving."))
            }
            return
        }

        viewModelScope.launch {
            editorState.update { it.copy(isApproving = true) }
            try {
                val currentUser = authRepository.currentUserFlow.firstOrNull()
                val resolvedFacultyName = currentUser?.fullName?.takeIf { it.isNotBlank() }
                    ?: facultyName
                val answerId = currentState.primaryAnswer?.id ?: "a-${UUID.randomUUID()}"
                com.facultyconnect.ai.util.runSuspendCatching {
                    if (currentState.primaryAnswer == null) {
                        questionRepository.saveAnswer(
                            Answer(
                                id = answerId,
                                questionId = currentState.question.id,
                                authorName = resolvedFacultyName,
                                content = finalContent,
                                isAiDraft = false,
                                isApproved = true,
                                citedSources = currentState.citedChunks.map { it.chunk.lectureTitle }.distinct()
                            )
                        )
                        questionRepository.updateQuestionStatus(
                            questionId = currentState.question.id,
                            status = QuestionStatus.RESOLVED
                        )
                    } else {
                        questionRepository.approveAnswer(
                            answerId = answerId,
                            questionId = currentState.question.id,
                            updatedContent = finalContent,
                            facultyName = resolvedFacultyName
                        )
                    }
                }.onSuccess {
                    _events.emit(
                        ReplyReviewEvent.ShowMessage("Reply approved! Student notified.")
                    )
                    _events.emit(ReplyReviewEvent.ApprovedAndNotified)
                }.onFailure { error ->
                    _events.emit(
                        ReplyReviewEvent.ShowMessage(error.message ?: "Failed to approve reply.")
                    )
                }
            } finally {
                editorState.update { it.copy(isApproving = false) }
            }
        }
    }

    companion object {
        val QUICK_REFINE_PROMPTS = listOf(
            "Make it more concise",
            "Add reference to HW2",
            "Ask student to attend office hours"
        )
    }
}
