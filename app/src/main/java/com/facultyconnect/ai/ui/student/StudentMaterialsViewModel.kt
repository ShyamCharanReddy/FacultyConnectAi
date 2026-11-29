package com.facultyconnect.ai.ui.student

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.model.UnitQuizGenerationResult
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.StudyMaterialRepository
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.usecase.GenerateUnitQuizUseCase
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StudentMaterialsData(
    val subjects: List<Subject>,
    val selectedSubjectCode: String,
    val selectedFolder: FolderCategory?,
    val searchQuery: String,
    val folderCounts: Map<FolderCategory, Int>,
    val visibleMaterials: List<StudyMaterial>
)

data class UnitQuizUiState(
    val isVisible: Boolean = false,
    val isLoading: Boolean = false,
    val subjectCode: String = "",
    val folderCategory: FolderCategory? = null,
    val quizResult: UnitQuizGenerationResult? = null,
    val currentQuestionIndex: Int = 0,
    val selectedOptionIndex: Int? = null,
    val isAnswerChecked: Boolean = false,
    val correctCount: Int = 0,
    val missedCount: Int = 0,
    val isCompleted: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class StudentMaterialsViewModel @Inject constructor(
    private val subjectRepository: SubjectRepository,
    private val studyMaterialRepository: StudyMaterialRepository,
    private val seedSynchronizer: SeedSynchronizer,
    private val generateUnitQuizUseCase: GenerateUnitQuizUseCase,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val selectedSubjectCode = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow<FolderCategory?>(null)
    private val searchQuery = MutableStateFlow("")

    private val _quizState = MutableStateFlow(UnitQuizUiState())
    val quizState: StateFlow<UnitQuizUiState> = _quizState.asStateFlow()

    val uiState: StateFlow<UiState<StudentMaterialsData>> = combine(
        subjectRepository.observeAllSubjects(),
        studyMaterialRepository.observeAllMaterials(),
        selectedSubjectCode,
        selectedFolder,
        searchQuery
    ) { dbSubjects, allMaterials, activeSubject, folder, query ->
        val effectiveSubject = when {
            dbSubjects.isEmpty() -> ""
            dbSubjects.any { it.code == activeSubject } -> activeSubject
            else -> dbSubjects.first().code
        }

        val subjectMaterials = if (effectiveSubject.isBlank()) {
            emptyList()
        } else {
            allMaterials.filter { it.subjectCode == effectiveSubject }
        }
        val counts = FolderCategory.entries.associateWith { cat ->
            subjectMaterials.count { it.folderCategory == cat }
        }

        val trimmedQuery = query.trim()
        val visible = subjectMaterials.filter { material ->
            val matchesFolder = folder == null || material.folderCategory == folder
            val matchesQuery = trimmedQuery.isBlank() ||
                material.title.contains(trimmedQuery, ignoreCase = true) ||
                material.fileName.contains(trimmedQuery, ignoreCase = true) ||
                material.fileExtension.contains(trimmedQuery, ignoreCase = true) ||
                material.contentBody.contains(trimmedQuery, ignoreCase = true)
            matchesFolder && matchesQuery
        }

        UiState.Success(
            StudentMaterialsData(
                subjects = dbSubjects,
                selectedSubjectCode = effectiveSubject,
                selectedFolder = folder,
                searchQuery = query,
                folderCounts = counts,
                visibleMaterials = visible
            )
        ) as UiState<StudentMaterialsData>
    }.catch { error ->
        emit(UiState.Error(error.message ?: "Failed to load study materials"))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UiState.Loading
    )

    init {
        viewModelScope.launch {
            seedSynchronizer.ensureReady()
        }
    }

    fun selectSubject(subjectCode: String) {
        selectedSubjectCode.value = subjectCode
        selectedFolder.value = null
    }

    fun selectFolder(folder: FolderCategory?) {
        selectedFolder.value = folder
    }

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun markDownloaded(materialId: String) {
        viewModelScope.launch {
            studyMaterialRepository.markDownloaded(materialId)
        }
    }

    fun retry() {
        viewModelScope.launch {
            seedSynchronizer.ensureReady()
        }
    }

    fun startUnitQuiz(subjectCode: String, folder: FolderCategory) {
        _quizState.value = UnitQuizUiState(
            isVisible = true,
            isLoading = true,
            subjectCode = subjectCode,
            folderCategory = folder
        )
        viewModelScope.launch {
            generateUnitQuizUseCase(subjectCode, folder)
                .onSuccess { result ->
                    _quizState.value = UnitQuizUiState(
                        isVisible = true,
                        isLoading = false,
                        subjectCode = result.subjectCode,
                        folderCategory = result.folderCategory,
                        quizResult = result
                    )
                }
                .onFailure { error ->
                    _quizState.value = _quizState.value.copy(
                        isLoading = false,
                        errorMessage = error.message ?: "Failed to generate practice quiz."
                    )
                }
        }
    }

    fun selectQuizOption(optionIndex: Int) {
        if (_quizState.value.isAnswerChecked) return
        _quizState.value = _quizState.value.copy(selectedOptionIndex = optionIndex)
    }

    fun submitQuizAnswer() {
        val current = _quizState.value
        val quiz = current.quizResult ?: return
        val selected = current.selectedOptionIndex ?: return
        if (current.isAnswerChecked) return
        val question = quiz.questions.getOrNull(current.currentQuestionIndex) ?: return
        val isCorrect = selected == question.correctOptionIndex

        _quizState.value = current.copy(
            isAnswerChecked = true,
            correctCount = if (isCorrect) current.correctCount + 1 else current.correctCount,
            missedCount = if (!isCorrect) current.missedCount + 1 else current.missedCount
        )

        if (!isCorrect) {
            viewModelScope.launch {
                val studentName = authRepository.currentUserFlow.firstOrNull()
                    ?.fullName
                    ?.ifBlank { "Student" }
                    ?: "Student"
                generateUnitQuizUseCase.recordQuizMiss(
                    subjectCode = quiz.subjectCode,
                    studentName = studentName,
                    folderCategory = quiz.folderCategory,
                    question = question
                )
            }
        }
    }

    fun nextQuizQuestion() {
        val current = _quizState.value
        val quiz = current.quizResult ?: return
        val nextIndex = current.currentQuestionIndex + 1
        if (nextIndex >= quiz.questions.size) {
            _quizState.value = current.copy(isCompleted = true)
        } else {
            _quizState.value = current.copy(
                currentQuestionIndex = nextIndex,
                selectedOptionIndex = null,
                isAnswerChecked = false
            )
        }
    }

    fun dismissUnitQuiz() {
        _quizState.value = UnitQuizUiState()
    }
}
