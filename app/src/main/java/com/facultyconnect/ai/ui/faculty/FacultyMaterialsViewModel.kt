package com.facultyconnect.ai.ui.faculty

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.StudyMaterialRepository
import com.facultyconnect.ai.domain.repository.SubjectRepository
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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FacultyMaterialsData(
    val subjects: List<Subject>,
    val selectedSubjectCode: String,
    val selectedSubjectName: String,
    val selectedFolder: FolderCategory?,
    val folderCounts: Map<FolderCategory, Int>,
    val visibleMaterials: List<StudyMaterial>,
    val isBusy: Boolean
)

sealed interface FacultyMaterialsEvent {
    data class ShowMessage(val message: String) : FacultyMaterialsEvent
}

@HiltViewModel
class FacultyMaterialsViewModel @Inject constructor(
    private val subjectRepository: SubjectRepository,
    private val studyMaterialRepository: StudyMaterialRepository,
    private val authRepository: AuthRepository,
    private val seedSynchronizer: SeedSynchronizer
) : ViewModel() {

    private val selectedSubjectCode = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow<FolderCategory?>(null)
    private val isBusy = MutableStateFlow(false)
    private val retryTrigger = MutableStateFlow(0)
    private val _events = MutableSharedFlow<FacultyMaterialsEvent>()
    val events: SharedFlow<FacultyMaterialsEvent> = _events.asSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<UiState<FacultyMaterialsData>> = retryTrigger.flatMapLatest {
        combine(
            subjectRepository.observeAllSubjects(),
            studyMaterialRepository.observeAllMaterials(),
            selectedSubjectCode,
            selectedFolder,
            isBusy
        ) { dbSubjects, allMaterials, activeSubject, folder, busy ->
            val activeInfo = dbSubjects.firstOrNull { it.code == activeSubject } ?: dbSubjects.firstOrNull()
            val resolvedCode = activeInfo?.code.orEmpty()
            val resolvedName = activeInfo?.name.orEmpty()
            val subjectMaterials = if (resolvedCode.isBlank()) {
                emptyList()
            } else {
                allMaterials.filter { it.subjectCode == resolvedCode }
            }
            val counts = FolderCategory.entries.associateWith { cat ->
                subjectMaterials.count { it.folderCategory == cat }
            }
            val visible = if (folder == null) {
                subjectMaterials
            } else {
                subjectMaterials.filter { it.folderCategory == folder }
            }

            UiState.Success(
                FacultyMaterialsData(
                    subjects = dbSubjects,
                    selectedSubjectCode = resolvedCode,
                    selectedSubjectName = resolvedName,
                    selectedFolder = folder,
                    folderCounts = counts,
                    visibleMaterials = visible,
                    isBusy = busy
                )
            ) as UiState<FacultyMaterialsData>
        }.catch { error ->
            emit(UiState.Error(error.message ?: "Failed to load faculty materials"))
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

    fun createSubject(code: String, name: String, description: String) {
        viewModelScope.launch {
            val creator = authRepository.currentUserFlow.firstOrNull()?.fullName ?: "Faculty"
            subjectRepository.createSubject(code, name, description, creator)
                .onSuccess { created ->
                    selectedSubjectCode.value = created.code
                    selectedFolder.value = null
                    _events.emit(FacultyMaterialsEvent.ShowMessage("Subject ${created.code} created."))
                }
                .onFailure { error ->
                    _events.emit(
                        FacultyMaterialsEvent.ShowMessage(error.message ?: "Could not create subject.")
                    )
                }
        }
    }

    fun deleteSubject(subjectCode: String) {
        viewModelScope.launch {
            subjectRepository.deleteSubject(subjectCode)
                .onSuccess {
                    _events.emit(FacultyMaterialsEvent.ShowMessage("Deleted subject $subjectCode."))
                }
                .onFailure { error ->
                    _events.emit(
                        FacultyMaterialsEvent.ShowMessage(error.message ?: "Could not delete subject.")
                    )
                }
        }
    }

    fun uploadMaterial(
        subjectCode: String,
        subjectName: String,
        folderCategory: FolderCategory,
        title: String,
        fileName: String,
        fileExtension: String,
        mimeType: String,
        contentBody: String,
        localUri: String?,
        fileSizeLabel: String
    ) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                val uploaderName = authRepository.currentUserFlow.firstOrNull()?.fullName ?: "Faculty"
                studyMaterialRepository.uploadMaterial(
                    subjectCode = subjectCode,
                    subjectName = subjectName,
                    folderCategory = folderCategory,
                    title = title,
                    fileName = fileName,
                    fileExtension = fileExtension,
                    mimeType = mimeType,
                    contentBody = contentBody,
                    localUri = localUri,
                    fileSizeLabel = fileSizeLabel,
                    uploadedBy = uploaderName
                ).onSuccess { saved ->
                    selectedSubjectCode.value = saved.subjectCode
                    selectedFolder.value = saved.folderCategory
                    _events.emit(
                        FacultyMaterialsEvent.ShowMessage(
                            "Saved \"${saved.fileName}\" to ${saved.folderCategory.displayName}."
                        )
                    )
                }.onFailure { error ->
                    _events.emit(
                        FacultyMaterialsEvent.ShowMessage(error.message ?: "Could not upload material.")
                    )
                }
            } finally {
                isBusy.value = false
            }
        }
    }

    fun updateMaterial(
        materialId: String,
        folderCategory: FolderCategory,
        title: String,
        fileName: String,
        fileExtension: String,
        mimeType: String,
        contentBody: String,
        localUri: String?,
        fileSizeLabel: String
    ) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                studyMaterialRepository.updateMaterial(
                    materialId = materialId,
                    folderCategory = folderCategory,
                    title = title,
                    fileName = fileName,
                    fileExtension = fileExtension,
                    mimeType = mimeType,
                    contentBody = contentBody,
                    localUri = localUri,
                    fileSizeLabel = fileSizeLabel
                ).onSuccess { updated ->
                    selectedFolder.value = updated.folderCategory
                    _events.emit(
                        FacultyMaterialsEvent.ShowMessage(
                            "Updated \"${updated.fileName}\" and refreshed AI study index."
                        )
                    )
                }.onFailure { error ->
                    _events.emit(
                        FacultyMaterialsEvent.ShowMessage(error.message ?: "Could not update material.")
                    )
                }
            } finally {
                isBusy.value = false
            }
        }
    }

    fun deleteMaterial(material: StudyMaterial) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                studyMaterialRepository.deleteMaterial(material.id)
                    .onSuccess {
                        _events.emit(
                            FacultyMaterialsEvent.ShowMessage(
                                "Deleted \"${material.fileName}\" and removed its indexed notes."
                            )
                        )
                    }
                    .onFailure { error ->
                        _events.emit(
                            FacultyMaterialsEvent.ShowMessage(error.message ?: "Could not delete material.")
                        )
                    }
            } finally {
                isBusy.value = false
            }
        }
    }

    fun retry() {
        ensureSeedSafe()
        retryTrigger.value++
    }
}
