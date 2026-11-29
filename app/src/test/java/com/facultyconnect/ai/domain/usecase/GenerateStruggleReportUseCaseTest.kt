package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.StruggleSeverity
import com.facultyconnect.ai.domain.model.StudentQueryLog
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.EmbeddingResult
import com.facultyconnect.ai.domain.repository.GeneratedTextResult
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerateStruggleReportUseCaseTest {

    private val noOpSync = object : SeedSynchronizer {
        override suspend fun ensureReady() = Unit
    }

    @Test
    fun `statistical offline report ranks high-friction low-confidence unit first`() = runTest {
        val questionRepo = FakeQuestionRepo(
            listOf(
                Question(
                    id = "q1",
                    courseCode = "CS101",
                    title = "How do AVL LR rotations work?",
                    body = "",
                    status = QuestionStatus.AI_DRAFT_READY
                )
            )
        )
        val logRepo = FakeLogRepo(
            listOf(
                StudentQueryLog(
                    id = "l1",
                    subjectCode = "CS101",
                    studentName = "Aarav",
                    queryText = "How do AVL LR double rotations balance the tree?",
                    matchedLectureTitle = "Unit 2: AVL Trees",
                    similarityScore = 0.58f,
                    isQuestionSubmission = true
                ),
                StudentQueryLog(
                    id = "l2",
                    subjectCode = "CS101",
                    studentName = "Meera",
                    queryText = "When is RL rotation needed in AVL?",
                    matchedLectureTitle = "Unit 2: AVL Trees",
                    similarityScore = 0.62f,
                    isQuestionSubmission = false
                ),
                StudentQueryLog(
                    id = "l3",
                    subjectCode = "CS101",
                    studentName = "Rohan",
                    queryText = "Why drop constants in Big-O?",
                    matchedLectureTitle = "Unit 1: Big-O Notation",
                    similarityScore = 0.91f,
                    isQuestionSubmission = true
                )
            )
        )
        val aiRepo = FakeStruggleAiRepo(isApiKeyConfigured = false, remoteJson = "")

        val useCase = GenerateStruggleReportUseCase(questionRepo, logRepo, aiRepo, noOpSync)
        val report = useCase("CS101").getOrThrow()

        assertFalse(report.isGeneratedByRemoteAi)
        assertEquals("CS101", report.subjectCode)
        assertTrue(report.totalQueriesAnalyzed >= 3)
        assertEquals("Unit 2: AVL Trees", report.mostQueriedUnit)
        assertEquals(StruggleSeverity.HIGH, report.strugglingTopics.first().severity)
        assertTrue(report.recommendedActions.isNotEmpty())
        assertTrue(report.commonMisconceptions.isNotEmpty())
    }

    @Test
    fun `remote Gemini JSON response is parsed into StruggleReport when API key is configured`() = runTest {
        val questionRepo = FakeQuestionRepo(emptyList())
        val logRepo = FakeLogRepo(
            listOf(
                StudentQueryLog(
                    id = "l1",
                    subjectCode = "CS101",
                    studentName = "Aarav",
                    queryText = "Why does tabulation avoid stack overflow?",
                    matchedLectureTitle = "Unit 3: Dynamic Programming",
                    similarityScore = 0.70f,
                    isQuestionSubmission = true
                )
            )
        )
        val geminiJson = """
            ```json
            {
              "executiveSummary": "Students understand DP definitions but struggle with iterative state transitions.",
              "strugglingTopics": [
                {
                  "topicOrUnit": "Unit 3: Dynamic Programming",
                  "queryCount": 3,
                  "severity": "HIGH",
                  "averageConfidence": 0.68,
                  "sampleQuestions": ["Why does tabulation avoid stack overflow?"]
                }
              ],
              "commonMisconceptions": ["Confusing memoization table order with bottom-up loops"],
              "recommendedActions": ["Walk through 0/1 Knapsack DP table step by step in lecture."]
            }
            ```
        """.trimIndent()
        val aiRepo = FakeStruggleAiRepo(isApiKeyConfigured = true, remoteJson = geminiJson)

        val useCase = GenerateStruggleReportUseCase(questionRepo, logRepo, aiRepo, noOpSync)
        val report = useCase("CS101").getOrThrow()

        assertTrue(report.isGeneratedByRemoteAi)
        assertEquals(1, report.highFrictionCount)
        assertEquals("Unit 3: Dynamic Programming", report.mostQueriedUnit)
        assertTrue(report.executiveSummary.contains("iterative state transitions"))
        assertEquals(
            "Walk through 0/1 Knapsack DP table step by step in lecture.",
            report.recommendedActions.first()
        )
    }

    private class FakeQuestionRepo(items: List<Question>) : QuestionRepository {
        private val flow = MutableStateFlow(items)
        override fun observeAllQuestions(): Flow<List<Question>> = flow
        override fun observeQuestionsByStatus(status: QuestionStatus): Flow<List<Question>> = flowOf(emptyList())
        override fun observeQuestion(questionId: String): Flow<Question?> = flowOf(null)
        override fun observeAnswersForQuestion(questionId: String): Flow<List<Answer>> = flowOf(emptyList())
        override fun observeAllAnswers(): Flow<List<Answer>> = flowOf(emptyList())
        override suspend fun getQuestionById(questionId: String): Question? = null
        override suspend fun getAnsweredQuestionsWithAnswers(courseCode: String?): List<Pair<Question, Answer?>> = emptyList()
        override suspend fun saveQuestion(question: Question) = Unit
        override suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus) = Unit
        override suspend fun saveAnswer(answer: Answer) = Unit
        override suspend fun approveAnswer(answerId: String, questionId: String, updatedContent: String, facultyName: String) = Unit
        override suspend fun ensureSeeded() = Unit
        override suspend fun upgradeSeedQuestionEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) = Unit
    }

    private class FakeLogRepo(private val logs: List<StudentQueryLog>) : QueryLogRepository {
        override fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLog>> = flowOf(logs)
        override suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLog> = logs
        override suspend fun getAllLogs(): List<StudentQueryLog> = logs
        override suspend fun logQuery(
            subjectCode: String,
            studentName: String,
            queryText: String,
            matchedLectureTitle: String?,
            similarityScore: Float,
            isQuestionSubmission: Boolean
        ) = Unit
    }

    private class FakeStruggleAiRepo(
        override val isApiKeyConfigured: Boolean,
        private val remoteJson: String
    ) : AiRepository {
        override suspend fun embedText(text: String, isDocument: Boolean): EmbeddingResult =
            EmbeddingResult(emptyList(), false)

        override suspend fun tryRemoteEmbedOnly(text: String, isDocument: Boolean): List<Float>? = null

        override suspend fun generateAcademicFirstDraft(
            questionTitle: String,
            questionBody: String,
            lectureChunks: List<LectureChunk>
        ): Result<GeneratedTextResult> = Result.success(GeneratedTextResult("", false))

        override suspend fun refineFacultyDraft(
            questionTitle: String,
            questionBody: String,
            currentDraft: String,
            instruction: String,
            lectureChunks: List<LectureChunk>
        ): Result<GeneratedTextResult> = Result.success(GeneratedTextResult("", false))

        override suspend fun generateStruggleReportAnalysis(
            systemPrompt: String,
            analyticsPrompt: String
        ): Result<GeneratedTextResult> = Result.success(
            GeneratedTextResult(
                text = remoteJson,
                isFromRemoteModel = isApiKeyConfigured
            )
        )
    }
}
