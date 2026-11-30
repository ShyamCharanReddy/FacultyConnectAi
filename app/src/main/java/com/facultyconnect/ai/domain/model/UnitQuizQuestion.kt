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

enum class UnitQuizMode(val label: String, val shortLabel: String) {
    QUICK_CHECK("Quick 5-Q Check", "Quick 5-Q"),
    EXAM_SCENARIO("Exam Scenario Mode", "Exam Scenario"),
    RETEST_WEAK_TOPICS("Retest My Weak Topics", "Weak Topics")
}

data class UnitQuizGenerationResult(
    val subjectCode: String,
    val folderCategory: FolderCategory,
    val questions: List<UnitQuizQuestion>,
    val isFromRemoteModel: Boolean,
    val mode: UnitQuizMode = UnitQuizMode.QUICK_CHECK,
    val weakTopicCount: Int = 0
)
