package com.facultyconnect.ai.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class UnitQuizQuestion(
    val id: String,
    val question: String,
    val options: List<String>,
    val correctOptionIndex: Int,
    val explanation: String,
    val concept: String
)

data class UnitQuizGenerationResult(
    val subjectCode: String,
    val folderCategory: FolderCategory,
    val questions: List<UnitQuizQuestion>,
    val isFromRemoteModel: Boolean
)
