package com.facultyconnect.ai.ui.faculty

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.facultyconnect.ai.domain.model.StruggleReport
import com.facultyconnect.ai.domain.usecase.GenerateStruggleReportUseCase
import com.facultyconnect.ai.ui.common.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class StruggleReportViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val generateStruggleReportUseCase: GenerateStruggleReportUseCase
) : ViewModel() {

    val subjectCode: String = savedStateHandle.get<String>("subjectCode").orEmpty().trim()

    private val _uiState = MutableStateFlow<UiState<StruggleReport>>(UiState.Loading)
    val uiState: StateFlow<UiState<StruggleReport>> = _uiState.asStateFlow()

    init {
        generateReport()
    }

    fun generateReport() {
        if (subjectCode.isBlank()) {
            _uiState.value = UiState.Error(
                message = "Select a subject first before generating a Struggle Report.",
                retryable = false
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            generateStruggleReportUseCase(subjectCode)
                .onSuccess { report ->
                    _uiState.value = UiState.Success(report)
                }
                .onFailure { error ->
                    _uiState.value = UiState.Error(
                        message = error.message ?: "Failed to generate struggle report."
                    )
                }
        }
    }
}
