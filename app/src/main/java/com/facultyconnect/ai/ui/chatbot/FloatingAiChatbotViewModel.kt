package com.facultyconnect.ai.ui.chatbot

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.usecase.SearchLectureContextUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ChatbotMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val citedSources: List<String> = emptyList(),
    val isRemoteAi: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

data class ChatbotUiState(
    val subjects: List<Subject> = emptyList(),
    val selectedSubjectCode: String? = null, // null = All Subjects
    val messages: List<ChatbotMessage> = listOf(WELCOME_MESSAGE),
    val inputText: String = "",
    val isGenerating: Boolean = false
) {
    companion object {
        val WELCOME_MESSAGE = ChatbotMessage(
            id = "welcome",
            isUser = false,
            text = "Hi! Ask me anything about your uploaded PPT slides, PDF handouts, or lecture notes across any subject."
        )
    }
}

private data class ChatSessionData(
    val selectedSubjectCode: String? = null,
    val messages: List<ChatbotMessage> = listOf(ChatbotUiState.WELCOME_MESSAGE),
    val inputText: String = "",
    val isGenerating: Boolean = false
)

@HiltViewModel
class FloatingAiChatbotViewModel @Inject constructor(
    private val subjectRepository: SubjectRepository,
    private val searchLectureContextUseCase: SearchLectureContextUseCase,
    private val aiRepository: AiRepository,
    private val queryLogRepository: QueryLogRepository,
    private val authRepository: AuthRepository,
    private val seedSynchronizer: SeedSynchronizer
) : ViewModel() {

    private val chatSession = MutableStateFlow(ChatSessionData())
    private var lastObservedUserId: String? = null

    val uiState: StateFlow<ChatbotUiState> = combine(
        subjectRepository.observeAllSubjects(),
        chatSession
    ) { subjects, session ->
        ChatbotUiState(
            subjects = subjects,
            selectedSubjectCode = session.selectedSubjectCode,
            messages = session.messages,
            inputText = session.inputText,
            isGenerating = session.isGenerating
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ChatbotUiState()
    )

    init {
        viewModelScope.launch {
            seedSynchronizer.ensureReady()
        }
        viewModelScope.launch {
            authRepository.currentUserIdFlow
                .distinctUntilChanged()
                .collect { uid ->
                    if (lastObservedUserId != null && uid != lastObservedUserId) {
                        chatSession.value = ChatSessionData()
                    }
                    lastObservedUserId = uid
                }
        }
    }

    fun selectSubjectFilter(subjectCode: String?) {
        chatSession.update { it.copy(selectedSubjectCode = subjectCode) }
    }

    fun onInputChanged(text: String) {
        chatSession.update { it.copy(inputText = text) }
    }

    fun clearChat() {
        chatSession.update {
            it.copy(
                messages = listOf(ChatbotUiState.WELCOME_MESSAGE),
                inputText = "",
                isGenerating = false
            )
        }
    }

    fun sendMessage(overridePrompt: String? = null) {
        val snapshot = chatSession.value
        if (snapshot.isGenerating) return
        val prompt = (overridePrompt ?: snapshot.inputText).trim()
        if (prompt.isBlank()) return

        val userMsg = ChatbotMessage(isUser = true, text = prompt)
        chatSession.update {
            it.copy(
                messages = it.messages + userMsg,
                inputText = if (overridePrompt == null) "" else it.inputText,
                isGenerating = true
            )
        }

        viewModelScope.launch {
            try {
                val courseFilter = snapshot.selectedSubjectCode.orEmpty()
                val topMatches = searchLectureContextUseCase(
                    queryText = prompt,
                    courseCode = courseFilter,
                    topK = SearchLectureContextUseCase.DEFAULT_TOP_K
                )
                val chunks = topMatches.map { it.chunk }

                val user = authRepository.currentUserFlow.firstOrNull()
                val topHit = topMatches.firstOrNull()
                val logSubject = snapshot.selectedSubjectCode
                    ?: topHit?.chunk?.courseCode
                    ?: user?.departmentOrCourse?.takeIf { it.isNotBlank() }
                    ?: ""

                if (logSubject.isNotBlank()) {
                    queryLogRepository.logQuery(
                        subjectCode = logSubject,
                        studentName = user?.fullName ?: "Student",
                        queryText = prompt,
                        matchedLectureTitle = topHit?.chunk?.lectureTitle,
                        similarityScore = topHit?.score ?: 0f,
                        isQuestionSubmission = false
                    )
                }

                val generated = aiRepository.generateAcademicFirstDraft(
                    questionTitle = prompt,
                    questionBody = "",
                    lectureChunks = chunks
                ).getOrNull()

                val replyText = generated?.text ?: "Unable to process your question right now."
                val cited = chunks.map { "${it.courseCode} • ${it.lectureTitle}" }.distinct()
                val assistantMsg = ChatbotMessage(
                    isUser = false,
                    text = replyText,
                    citedSources = cited,
                    isRemoteAi = generated?.isFromRemoteModel == true
                )

                chatSession.update {
                    it.copy(messages = it.messages + assistantMsg)
                }
            } finally {
                chatSession.update { it.copy(isGenerating = false) }
            }
        }
    }

    companion object {
        val STARTER_PROMPTS = listOf(
            "Summarize Unit 1 slides",
            "Explain key formulas in this subject",
            "What topics should I revise?"
        )
    }
}
