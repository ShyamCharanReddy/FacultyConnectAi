package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.StruggleReport
import com.facultyconnect.ai.domain.model.StruggleSeverity
import com.facultyconnect.ai.domain.model.StrugglingTopic
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.util.runSuspendCatching
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject

/**
 * Aggregates student questions, chatbot query logs, and RAG confidence scores for a subject,
 * then calls Gemini Flash (with deterministic offline statistical fallback) to synthesize
 * a structured Faculty Struggle Report.
 */
class GenerateStruggleReportUseCase @Inject constructor(
    private val questionRepository: QuestionRepository,
    private val queryLogRepository: QueryLogRepository,
    private val aiRepository: AiRepository,
    private val seedSynchronizer: SeedSynchronizer
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend operator fun invoke(subjectCode: String = "CS101"): Result<StruggleReport> = runSuspendCatching {
        seedSynchronizer.ensureReady()

        val cleanSubject = subjectCode.trim().uppercase().ifBlank { "CS101" }
        val allQuestions = questionRepository.observeAllQuestions().first()
            .filter { it.courseCode.equals(cleanSubject, ignoreCase = true) }
        val logs = queryLogRepository.getLogsBySubject(cleanSubject)

        val entries = buildList {
            logs.forEach { log ->
                add(
                    AggregatedQuery(
                        text = log.queryText,
                        topic = normalizeTopicLabel(log.matchedLectureTitle, log.queryText),
                        confidence = log.similarityScore,
                        isPendingOrUnresolved = false
                    )
                )
            }
            // Include any submitted questions not already represented in query logs.
            val loggedTexts = logs.map { it.queryText.lowercase() }.toSet()
            allQuestions.forEach { q ->
                val combined = "${q.title} ${q.body}".trim()
                if (q.title.lowercase() !in loggedTexts && combined.lowercase() !in loggedTexts) {
                    add(
                        AggregatedQuery(
                            text = q.title,
                            topic = normalizeTopicLabel(null, combined),
                            confidence = if (q.status == QuestionStatus.RESOLVED) 0.85f else 0.60f,
                            isPendingOrUnresolved = q.status != QuestionStatus.RESOLVED
                        )
                    )
                }
            }
        }

        val statisticalFallback = buildStatisticalReport(cleanSubject, entries, allQuestions.count {
            it.status != QuestionStatus.RESOLVED
        })

        if (entries.isEmpty() || !aiRepository.isApiKeyConfigured) {
            return@runSuspendCatching statisticalFallback
        }

        val systemPrompt = """
            You are an academic analytics assistant for university faculty.
            Analyze the student questions and AI chatbot query logs provided below and respond ONLY with valid JSON matching this exact schema:
            {
              "executiveSummary": "2-3 sentence overview of class comprehension and key bottlenecks.",
              "strugglingTopics": [
                {
                  "topicOrUnit": "Topic or Unit name",
                  "queryCount": 2,
                  "severity": "HIGH",
                  "averageConfidence": 0.65,
                  "sampleQuestions": ["sample student question"]
                }
              ],
              "commonMisconceptions": ["misconception 1", "misconception 2"],
              "recommendedActions": ["action 1", "action 2"]
            }
            Use severity values only from: HIGH, MEDIUM, LOW.
        """.trimIndent()

        val analyticsPrompt = buildString {
            appendLine("Subject: $cleanSubject")
            appendLine("Total Queries: ${entries.size}")
            appendLine("Unresolved Questions: ${allQuestions.count { it.status != QuestionStatus.RESOLVED }}")
            appendLine()
            appendLine("Student Queries & Chatbot Logs:")
            entries.take(30).forEachIndexed { idx, item ->
                val pct = (item.confidence * 100).toInt()
                appendLine("${idx + 1}. [${item.topic}] (RAG match $pct%): ${item.text}")
            }
        }

        val aiResponse = aiRepository.generateStruggleReportAnalysis(systemPrompt, analyticsPrompt)
            .getOrNull()

        if (aiResponse != null && aiResponse.isFromRemoteModel && aiResponse.text.isNotBlank()) {
            val parsed = parseRemoteJson(
                rawText = aiResponse.text,
                subjectCode = cleanSubject,
                totalQueries = entries.size,
                fallback = statisticalFallback
            )
            if (parsed != null) return@runSuspendCatching parsed
        }

        statisticalFallback
    }

    private fun parseRemoteJson(
        rawText: String,
        subjectCode: String,
        totalQueries: Int,
        fallback: StruggleReport
    ): StruggleReport? {
        val cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val dto = runCatching {
            json.decodeFromString<RemoteStruggleReportDto>(cleaned)
        }.getOrNull() ?: return null

        val topics = dto.strugglingTopics.map { item ->
            StrugglingTopic(
                topicOrUnit = item.topicOrUnit.ifBlank { "General Course Topics" },
                queryCount = item.queryCount.coerceAtLeast(1),
                severity = StruggleSeverity.fromRaw(item.severity),
                averageConfidence = item.averageConfidence.coerceIn(0f, 1f),
                sampleQuestions = item.sampleQuestions.ifEmpty { listOf("No sample captured") }
            )
        }.ifEmpty { fallback.strugglingTopics }

        return StruggleReport(
            subjectCode = subjectCode,
            totalQueriesAnalyzed = totalQueries,
            mostQueriedUnit = topics.maxByOrNull { it.queryCount }?.topicOrUnit
                ?: fallback.mostQueriedUnit,
            highFrictionCount = topics.count { it.severity == StruggleSeverity.HIGH },
            executiveSummary = dto.executiveSummary.ifBlank { fallback.executiveSummary },
            strugglingTopics = topics,
            commonMisconceptions = dto.commonMisconceptions.ifEmpty { fallback.commonMisconceptions },
            recommendedActions = dto.recommendedActions.ifEmpty { fallback.recommendedActions },
            isGeneratedByRemoteAi = true
        )
    }

    private fun buildStatisticalReport(
        subjectCode: String,
        entries: List<AggregatedQuery>,
        unresolvedCount: Int
    ): StruggleReport {
        if (entries.isEmpty()) {
            return StruggleReport(
                subjectCode = subjectCode,
                totalQueriesAnalyzed = 0,
                mostQueriedUnit = "None yet",
                highFrictionCount = 0,
                executiveSummary = "No student questions or chatbot queries have been logged for $subjectCode yet.",
                strugglingTopics = emptyList(),
                commonMisconceptions = listOf("Insufficient student query activity to identify misconceptions."),
                recommendedActions = listOf("Encourage students to submit questions or upload Unit notes to begin tracking comprehension."),
                isGeneratedByRemoteAi = false
            )
        }

        val grouped = entries.groupBy { it.topic }
        val rankedTopics = grouped.entries.map { (topic, items) ->
            val avgConf = items.map { it.confidence }.average().toFloat()
            val lowConfidenceCount = items.count { it.confidence < LOW_CONFIDENCE_THRESHOLD || it.isPendingOrUnresolved }
            val severity = when {
                lowConfidenceCount >= 2 || (items.size >= 2 && avgConf < 0.72f) -> StruggleSeverity.HIGH
                items.size >= 2 || avgConf < 0.80f -> StruggleSeverity.MEDIUM
                else -> StruggleSeverity.LOW
            }
            StrugglingTopic(
                topicOrUnit = topic,
                queryCount = items.size,
                severity = severity,
                averageConfidence = avgConf,
                sampleQuestions = items.map { it.text }.distinct().take(4)
            )
        }.sortedWith(
            compareByDescending<StrugglingTopic> { it.severity == StruggleSeverity.HIGH }
                .thenByDescending { it.queryCount }
                .thenBy { it.averageConfidence }
        )

        val topTopic = rankedTopics.first()
        val highCount = rankedTopics.count { it.severity == StruggleSeverity.HIGH }
        val lowConfidenceTopics = rankedTopics.filter { it.averageConfidence < 0.75f }

        val summary = buildString {
            append("Analyzed ${entries.size} student queries and AI chatbot interactions in $subjectCode")
            if (unresolvedCount > 0) append(" ($unresolvedCount awaiting faculty review)")
            append(". Highest friction is concentrated around \"${topTopic.topicOrUnit}\" (${topTopic.queryCount} queries, ")
            append("${(topTopic.averageConfidence * 100).toInt()}% avg lecture match).")
        }

        val misconceptions = buildList {
            rankedTopics.take(3).forEach { topic ->
                val sample = topic.sampleQuestions.firstOrNull()
                if (sample != null) {
                    add("Repeated confusion in ${topic.topicOrUnit} — e.g., \"$sample\"")
                }
            }
            if (lowConfidenceTopics.isNotEmpty()) {
                add(
                    "Low RAG confidence (<75%) detected for ${
                        lowConfidenceTopics.joinToString(", ") { it.topicOrUnit }
                    }, suggesting lecture notes lack step-by-step examples."
                )
            }
        }.ifEmpty { listOf("Students are mostly asking clarification questions around core definitions.") }

        val actions = buildList {
            add("Revisit ${topTopic.topicOrUnit} during the next live lecture with a worked walkthrough.")
            if (lowConfidenceTopics.isNotEmpty()) {
                add("Upload annotated worked examples for ${lowConfidenceTopics.first().topicOrUnit} to Study Materials.")
            }
            add("Review pending AI drafts in the Faculty Inbox and share common pitfalls before upcoming lab/HW deadlines.")
        }

        return StruggleReport(
            subjectCode = subjectCode,
            totalQueriesAnalyzed = entries.size,
            mostQueriedUnit = topTopic.topicOrUnit,
            highFrictionCount = highCount,
            executiveSummary = summary,
            strugglingTopics = rankedTopics,
            commonMisconceptions = misconceptions,
            recommendedActions = actions,
            isGeneratedByRemoteAi = false
        )
    }

    private fun normalizeTopicLabel(matchedLectureTitle: String?, queryText: String): String {
        if (!matchedLectureTitle.isNullOrBlank()) return matchedLectureTitle
        val lower = queryText.lowercase()
        return when {
            "avl" in lower || "bst" in lower || "tree" in lower || "rotation" in lower ->
                "Unit 2: Binary Search Trees & Balanced AVL Trees"
            "big-o" in lower || "asymptotic" in lower || "complexity" in lower ->
                "Unit 1: Asymptotic Complexity & Big-O Notation"
            "dp" in lower || "dynamic programming" in lower || "memoization" in lower || "tabulation" in lower ->
                "Unit 3: Dynamic Programming & Memoization"
            else -> "General Course Concepts"
        }
    }

    private data class AggregatedQuery(
        val text: String,
        val topic: String,
        val confidence: Float,
        val isPendingOrUnresolved: Boolean
    )

    @Serializable
    private data class RemoteStruggleReportDto(
        val executiveSummary: String = "",
        val strugglingTopics: List<RemoteTopicDto> = emptyList(),
        val commonMisconceptions: List<String> = emptyList(),
        val recommendedActions: List<String> = emptyList()
    )

    @Serializable
    private data class RemoteTopicDto(
        val topicOrUnit: String = "",
        val queryCount: Int = 1,
        val severity: String = "MEDIUM",
        val averageConfidence: Float = 0.7f,
        val sampleQuestions: List<String> = emptyList()
    )

    companion object {
        private const val LOW_CONFIDENCE_THRESHOLD = 0.72f
    }
}
