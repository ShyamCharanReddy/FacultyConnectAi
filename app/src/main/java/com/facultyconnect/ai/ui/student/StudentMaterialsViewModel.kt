package com.facultyconnect.ai.ui.student

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.data.local.UserPreferencesManager
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.model.UnitQuizGenerationResult
import com.facultyconnect.ai.domain.model.UnitQuizMode
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.StudyMaterialRepository
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.usecase.GenerateUnitQuizUseCase
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StudentMaterialsData(
    val subjects: List<Subject>,
    val selectedSubjectCode: String,
    val selectedFolder: FolderCategory?,
    val searchQuery: String,
    val folderCounts: Map<FolderCategory, Int>,
    val visibleMaterials: List<StudyMaterial>,
    val bestQuizScores: Map<FolderCategory, Int> = emptyMap()
)

data class UnitQuizUiState(
    val isVisible: Boolean = false,
    val isLoading: Boolean = false,
    val subjectCode: String = "",
    val folderCategory: FolderCategory? = null,
    val activeMode: UnitQuizMode = UnitQuizMode.QUICK_CHECK,
    val weakTopicCount: Int = 0,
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
    private val authRepository: AuthRepository,
    private val userPreferencesManager: UserPreferencesManager
) : ViewModel() {

    private val selectedSubjectCode = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow<FolderCategory?>(null)
    private val searchQuery = MutableStateFlow("")
    private val retryTrigger = MutableStateFlow(0)

    private val _quizState = MutableStateFlow(UnitQuizUiState())
    val quizState: StateFlow<UnitQuizUiState> = _quizState.asStateFlow()

    private val _citedMaterialToPreview = MutableStateFlow<StudyMaterial?>(null)
    val citedMaterialToPreview: StateFlow<StudyMaterial?> = _citedMaterialToPreview.asStateFlow()

    private val filterInputs = combine(selectedSubjectCode, selectedFolder, searchQuery) { sub, folder, query ->
        Triple(sub, folder, query)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<UiState<StudentMaterialsData>> = retryTrigger.flatMapLatest {
        combine(
            subjectRepository.observeAllSubjects(),
            studyMaterialRepository.observeAllMaterials(),
            userPreferencesManager.quizMasteryFlow,
            filterInputs
        ) { dbSubjects, allMaterials, masteryMap, filters ->
            val (activeSubject, folder, query) = filters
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
            val bestScoresForSubject = FolderCategory.entries.mapNotNull { cat ->
                val key = UserPreferencesManager.quizMasteryKey(effectiveSubject, cat)
                masteryMap[key]?.let { cat to it }
            }.toMap()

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
                    visibleMaterials = visible,
                    bestQuizScores = bestScoresForSubject
                )
            ) as UiState<StudentMaterialsData>
        }.catch { error ->
            emit(UiState.Error(error.message ?: "Failed to load study materials"))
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

    suspend fun fetchRemoteMaterialBytes(material: StudyMaterial): ByteArray? =
        studyMaterialRepository.downloadRemoteMaterialBytes(material)

    fun retry() {
        ensureSeedSafe()
        retryTrigger.value++
    }

    fun applyCitedNavigation(
        subjectCode: String?,
        folderCategoryName: String?,
        materialTitle: String?
    ) {
        val cleanSubject = subjectCode?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        val resolvedFolder = folderCategoryName?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            FolderCategory.entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) || it.displayName.equals(raw, ignoreCase = true)
            }
        }
        val cleanTitle = materialTitle?.trim()?.takeIf { it.isNotBlank() }

        if (cleanSubject == null && resolvedFolder == null && cleanTitle == null) return

        viewModelScope.launch {
            seedSynchronizer.ensureReady()
            if (cleanSubject != null) {
                selectedSubjectCode.value = cleanSubject
            }
            if (resolvedFolder != null) {
                selectedFolder.value = resolvedFolder
            }
            if (cleanTitle != null) {
                val allMaterials = studyMaterialRepository.observeAllMaterials().firstOrNull().orEmpty()
                val scoped = allMaterials.filter { mat ->
                    (cleanSubject == null || mat.subjectCode.equals(cleanSubject, ignoreCase = true)) &&
                        (resolvedFolder == null || mat.folderCategory == resolvedFolder)
                }
                val match = scoped.firstOrNull {
                    it.title.equals(cleanTitle, ignoreCase = true) ||
                        it.fileName.equals(cleanTitle, ignoreCase = true)
                } ?: scoped.firstOrNull {
                    it.title.contains(cleanTitle, ignoreCase = true) ||
                        it.fileName.contains(cleanTitle, ignoreCase = true) ||
                        cleanTitle.contains(it.title, ignoreCase = true) ||
                        cleanTitle.contains(it.fileName, ignoreCase = true)
                } ?: allMaterials.firstOrNull {
                    it.title.equals(cleanTitle, ignoreCase = true) ||
                        it.fileName.equals(cleanTitle, ignoreCase = true) ||
                        it.title.contains(cleanTitle, ignoreCase = true) ||
                        it.fileName.contains(cleanTitle, ignoreCase = true)
                }
                if (match != null) {
                    selectedSubjectCode.value = match.subjectCode
                    selectedFolder.value = match.folderCategory
                    _citedMaterialToPreview.value = match
                }
            }
        }
    }

    fun clearCitedMaterialPreview() {
        _citedMaterialToPreview.value = null
    }

    fun startUnitQuiz(
        subjectCode: String,
        folder: FolderCategory,
        mode: UnitQuizMode = UnitQuizMode.QUICK_CHECK
    ) {
        _quizState.value = UnitQuizUiState(
            isVisible = true,
            isLoading = true,
            subjectCode = subjectCode,
            folderCategory = folder,
            activeMode = mode
        )
        viewModelScope.launch {
            generateUnitQuizUseCase(subjectCode, folder, mode)
                .onSuccess { result ->
                    _quizState.value = UnitQuizUiState(
                        isVisible = true,
                        isLoading = false,
                        subjectCode = result.subjectCode,
                        folderCategory = result.folderCategory,
                        activeMode = result.mode,
                        weakTopicCount = result.weakTopicCount,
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

    fun changeQuizMode(mode: UnitQuizMode) {
        val current = _quizState.value
        val folder = current.folderCategory ?: return
        if (current.activeMode == mode && current.quizResult != null && !current.isLoading) return
        startUnitQuiz(current.subjectCode, folder, mode)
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
            viewModelScope.launch {
                userPreferencesManager.recordQuizBestScore(
                    subjectCode = quiz.subjectCode,
                    folderCategory = quiz.folderCategory,
                    score = current.correctCount
                )
            }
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
