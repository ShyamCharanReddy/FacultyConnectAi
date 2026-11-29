package com.facultyconnect.ai.ui.student

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import com.facultyconnect.ai.domain.usecase.SearchLectureContextUseCase
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QuestionDetailData(
    val question: Question,
    val answers: List<Answer>,
    val relevantLectureChunks: List<ScoredLectureChunk>
)

@HiltViewModel
class QuestionDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val questionRepository: QuestionRepository,
    private val searchLectureContextUseCase: SearchLectureContextUseCase
) : ViewModel() {

    private val questionId: String = savedStateHandle.get<String>("questionId").orEmpty()
    private val matchedChunksFlow = MutableStateFlow<List<ScoredLectureChunk>>(emptyList())

    val uiState: StateFlow<UiState<QuestionDetailData>> = combine(
        questionRepository.observeQuestion(questionId),
        questionRepository.observeAnswersForQuestion(questionId),
        matchedChunksFlow
    ) { question, answers, chunks ->
        if (question == null) {
            UiState.Error("Question not found in local cache.", retryable = true)
        } else {
            UiState.Success(
                QuestionDetailData(
                    question = question,
                    answers = answers,
                    relevantLectureChunks = chunks
                )
            )
        }
    }.catch { error ->
        emit(UiState.Error(error.message ?: "Failed to load question details"))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UiState.Loading
    )

    init {
        loadRelevantLectureContext()
    }

    fun loadRelevantLectureContext() {
        viewModelScope.launch {
            val question = questionRepository.getQuestionById(questionId) ?: return@launch
            val chunks = searchLectureContextUseCase(
                queryText = "${question.title}\n${question.body}",
                courseCode = question.courseCode,
                topK = SearchLectureContextUseCase.DEFAULT_TOP_K,
                precomputedEmbedding = question.embedding.takeIf { it.isNotEmpty() }
            )
            matchedChunksFlow.value = chunks
        }
    }
}
