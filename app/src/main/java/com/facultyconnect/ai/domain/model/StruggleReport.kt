package com.facultyconnect.ai.domain.model

enum class StruggleSeverity(val label: String) {
    HIGH("High"),
    MEDIUM("Moderate"),
    LOW("Low");

    companion object {
        fun fromRaw(raw: String): StruggleSeverity {
            return entries.firstOrNull {
                it.name.equals(raw.trim(), ignoreCase = true) ||
                    it.label.equals(raw.trim(), ignoreCase = true)
            } ?: MEDIUM
        }
    }
}

data class StrugglingTopic(
    val topicOrUnit: String,
    val queryCount: Int,
    val severity: StruggleSeverity,
    val averageConfidence: Float,
    val sampleQuestions: List<String>
)

data class StruggleReport(
    val subjectCode: String,
    val generatedAt: Long = System.currentTimeMillis(),
    val totalQueriesAnalyzed: Int,
    val mostQueriedUnit: String,
    val highFrictionCount: Int,
    val executiveSummary: String,
    val strugglingTopics: List<StrugglingTopic>,
    val commonMisconceptions: List<String>,
    val recommendedActions: List<String>,
    val isGeneratedByRemoteAi: Boolean
)
