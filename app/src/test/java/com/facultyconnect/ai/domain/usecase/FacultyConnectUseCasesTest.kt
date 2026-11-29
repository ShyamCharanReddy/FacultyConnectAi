package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.StudentQueryLog
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.EmbeddingResult
import com.facultyconnect.ai.domain.repository.GeneratedTextResult
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.util.VectorUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FacultyConnectUseCasesTest {

    private val noOpSync = object : SeedSynchronizer {
        override suspend fun ensureReady() = Unit
    }

    @Test
    fun `DetectDuplicateQuestionsUseCase returns match when similarity exceeds 0_82`() = runTest {
        val questionRepo = FakeQuestionRepository()
        val aiRepo = FakeAiRepository()
        val existingText = "Why do we drop constants and lower-order terms in Big-O notation?"
        val existingQuestion = Question(
            id = "seed-q-1",
            courseCode = "CS101",
            title = existingText,
            body = "",
            status = QuestionStatus.RESOLVED,
            embedding = aiRepo.embedText(existingText).vector
        )
        val existingAnswer = Answer(
            id = "seed-a-1",
            questionId = "seed-q-1",
            authorName = "Prof. Sharma",
            content = "Asymptotically, constants are absorbed into c.",
            isAiDraft = false,
            isApproved = true
        )
        questionRepo.saveQuestion(existingQuestion)
        questionRepo.saveAnswer(existingAnswer)

        val useCase = DetectDuplicateQuestionsUseCase(questionRepo, aiRepo, noOpSync)

        val duplicate = useCase(
            title = "Why do we drop constants and lower-order terms in Big-O notation?",
            body = "",
            courseCode = "CS101"
        )
        assertNotNull(duplicate)
        assertTrue(duplicate!!.similarityScore > 0.82f)
        assertEquals("seed-a-1", duplicate.existingAnswer?.id)

        val nonDuplicate = useCase(
            title = "How does Dijkstra shortest path handle negative edge weights?",
            body = "",
            courseCode = "CS101"
        )
        assertNull(nonDuplicate)
    }

    @Test
    fun `GenerateAiFirstDraftUseCase saves PENDING_REVIEW then AI draft and transitions to AI_DRAFT_READY`() = runTest {
        val questionRepo = FakeQuestionRepository()
        val lectureRepo = FakeLectureRepository()
        val aiRepo = FakeAiRepository()
        val queryLogRepo = FakeQueryLogRepository()
        val searchUseCase = SearchLectureContextUseCase(lectureRepo, aiRepo, noOpSync)
        val generateUseCase = GenerateAiFirstDraftUseCase(questionRepo, aiRepo, searchUseCase, queryLogRepo, noOpSync)

        lectureRepo.seedChunks(
            listOf(
                LectureChunk(
                    id = "c1",
                    courseCode = "CS101",
                    lectureTitle = "Lecture 1: Big-O",
                    content = "Big-O drops constant factors.",
                    embedding = aiRepo.embedText("Big-O drops constant factors.").vector
                ),
                LectureChunk(
                    id = "c2",
                    courseCode = "CS101",
                    lectureTitle = "Lecture 2: AVL Trees",
                    content = "AVL trees rotate to preserve balance.",
                    embedding = aiRepo.embedText("AVL trees rotate to preserve balance.").vector
                ),
                LectureChunk(
                    id = "c3",
                    courseCode = "CS101",
                    lectureTitle = "Lecture 3: Dynamic Programming",
                    content = "Memoization caches overlapping subproblems.",
                    embedding = aiRepo.embedText("Memoization caches overlapping subproblems.").vector
                ),
                LectureChunk(
                    id = "c4",
                    courseCode = "CS101",
                    lectureTitle = "Lecture 4: Graphs",
                    content = "BFS explores vertices level by level.",
                    embedding = aiRepo.embedText("BFS explores vertices level by level.").vector
                )
            )
        )

        val created = generateUseCase(
            courseCode = "CS101",
            title = "How do AVL trees stay balanced?",
            body = "What happens after insertions?"
        ).getOrThrow()

        assertEquals(QuestionStatus.AI_DRAFT_READY, created.status)
        assertEquals(
            listOf(QuestionStatus.PENDING_REVIEW, QuestionStatus.AI_DRAFT_READY),
            questionRepo.statusHistory[created.id]
        )

        val savedAnswers = questionRepo.answersFor(created.id)
        assertEquals(1, savedAnswers.size)
        val draft = savedAnswers.first()
        assertTrue(draft.isAiDraft)
        assertTrue(!draft.isApproved)
        assertEquals(3, draft.citedSources.size)
        assertTrue(draft.citedSources.contains("Lecture 2: AVL Trees"))
        assertEquals(1, queryLogRepo.getLogsBySubject("CS101").size)
    }

    @Test
    fun `GenerateFacultyReplyDraftUseCase passes quick prompt and returns refined draft`() = runTest {
        val lectureRepo = FakeLectureRepository()
        val aiRepo = FakeAiRepository()
        val searchUseCase = SearchLectureContextUseCase(lectureRepo, aiRepo, noOpSync)
        val refineUseCase = GenerateFacultyReplyDraftUseCase(aiRepo, searchUseCase)

        val question = Question(
            id = "q-10",
            courseCode = "CS101",
            title = "Why use memoization?",
            body = "When is top-down better?"
        )

        val refined = refineUseCase(
            question = question,
            currentDraft = "Memoization caches recursive subproblems.",
            instruction = "Add reference to HW2"
        ).getOrThrow()

        assertTrue(refined.contains("HW2"))
    }

    private class FakeQuestionRepository : QuestionRepository {
        private val questions = MutableStateFlow<List<Question>>(emptyList())
        private val answers = MutableStateFlow<List<Answer>>(emptyList())
        val statusHistory = mutableMapOf<String, MutableList<QuestionStatus>>()

        override fun observeAllQuestions(): Flow<List<Question>> = questions
        override fun observeQuestionsByStatus(status: QuestionStatus): Flow<List<Question>> =
            questions.map { list -> list.filter { it.status == status } }

        override fun observeQuestion(questionId: String): Flow<Question?> =
            questions.map { list -> list.firstOrNull { it.id == questionId } }

        override fun observeAnswersForQuestion(questionId: String): Flow<List<Answer>> =
            answers.map { list -> list.filter { it.questionId == questionId } }

        override fun observeAllAnswers(): Flow<List<Answer>> = answers

        override suspend fun getQuestionById(questionId: String): Question? =
            questions.value.firstOrNull { it.id == questionId }

        override suspend fun getAnsweredQuestionsWithAnswers(courseCode: String?): List<Pair<Question, Answer?>> {
            return questions.value
                .filter { courseCode == null || it.courseCode == courseCode }
                .mapNotNull { q ->
                    val ans = answers.value.firstOrNull { it.questionId == q.id } ?: return@mapNotNull null
                    q to ans
                }
        }

        override suspend fun saveQuestion(question: Question) {
            questions.value = questions.value.filterNot { it.id == question.id } + question
            statusHistory.getOrPut(question.id) { mutableListOf() }.add(question.status)
        }

        override suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus) {
            questions.value = questions.value.map {
                if (it.id == questionId) it.copy(status = status) else it
            }
            statusHistory.getOrPut(questionId) { mutableListOf() }.add(status)
        }

        override suspend fun saveAnswer(answer: Answer) {
            answers.value = answers.value.filterNot { it.id == answer.id } + answer
        }

        override suspend fun approveAnswer(
            answerId: String,
            questionId: String,
            updatedContent: String,
            facultyName: String
        ) {
            answers.value = answers.value.map {
                if (it.id == answerId) it.copy(content = updatedContent, authorName = facultyName, isApproved = true)
                else it
            }
            updateQuestionStatus(questionId, QuestionStatus.RESOLVED)
        }

        override suspend fun ensureSeeded() = Unit
        override suspend fun upgradeSeedQuestionEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) = Unit
        fun answersFor(questionId: String): List<Answer> = answers.value.filter { it.questionId == questionId }
    }

    private class FakeLectureRepository : LectureRepository {
        private val chunks = MutableStateFlow<List<LectureChunk>>(emptyList())

        fun seedChunks(items: List<LectureChunk>) {
            chunks.value = items
        }

        override fun observeLectureChunks(courseCode: String?): Flow<List<LectureChunk>> = chunks
        override suspend fun getLectureChunks(courseCode: String?): List<LectureChunk> = chunks.value

        override suspend fun ingestLectureNotes(
            courseCode: String,
            lectureTitle: String,
            rawNotes: String,
            materialId: String?
        ): List<LectureChunk> = emptyList()

        override suspend fun deleteChunksByMaterialId(materialId: String) = Unit
        override suspend fun deleteChunksByCourse(courseCode: String) = Unit

        override suspend fun searchRelevantChunks(
            queryEmbedding: List<Float>,
            courseCode: String,
            topK: Int
        ): List<ScoredLectureChunk> {
            return chunks.value
                .map { ScoredLectureChunk(it, VectorUtils.cosineSimilarity(queryEmbedding, it.embedding)) }
                .sortedByDescending { it.score }
                .take(topK)
        }

        override suspend fun ensureSeeded() = Unit
        override suspend fun upgradeSeedChunkEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) = Unit
    }

    private class FakeAiRepository : AiRepository {
        override val isApiKeyConfigured: Boolean = false

        override suspend fun embedText(text: String, isDocument: Boolean): EmbeddingResult {
            return EmbeddingResult(
                vector = VectorUtils.generateDeterministicEmbedding(text),
                isRemote = false
            )
        }

        override suspend fun tryRemoteEmbedOnly(text: String, isDocument: Boolean): List<Float>? = null

        override suspend fun generateAcademicFirstDraft(
            questionTitle: String,
            questionBody: String,
            lectureChunks: List<LectureChunk>
        ): Result<GeneratedTextResult> {
            val cites = lectureChunks.joinToString(", ") { it.lectureTitle }
            return Result.success(
                GeneratedTextResult(
                    text = "Draft answer citing: $cites",
                    isFromRemoteModel = false
                )
            )
        }

        override suspend fun refineFacultyDraft(
            questionTitle: String,
            questionBody: String,
            currentDraft: String,
            instruction: String,
            lectureChunks: List<LectureChunk>
        ): Result<GeneratedTextResult> {
            return Result.success(
                GeneratedTextResult(
                    text = "$currentDraft ($instruction)",
                    isFromRemoteModel = false
                )
            )
        }

        override suspend fun generateStruggleReportAnalysis(
            systemPrompt: String,
            analyticsPrompt: String
        ): Result<GeneratedTextResult> = Result.success(
            GeneratedTextResult(text = "", isFromRemoteModel = false)
        )
    }

    private class FakeQueryLogRepository : QueryLogRepository {
        private val logs = MutableStateFlow<List<StudentQueryLog>>(emptyList())

        override fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLog>> =
            logs.map { list -> list.filter { it.subjectCode == subjectCode } }

        override suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLog> =
            logs.value.filter { it.subjectCode == subjectCode }

        override suspend fun getAllLogs(): List<StudentQueryLog> = logs.value

        override suspend fun logQuery(
            subjectCode: String,
            studentName: String,
            queryText: String,
            matchedLectureTitle: String?,
            similarityScore: Float,
            isQuestionSubmission: Boolean
        ) {
            logs.value = logs.value + StudentQueryLog(
                id = "log-${logs.value.size + 1}",
                subjectCode = subjectCode,
                studentName = studentName,
                queryText = queryText,
                matchedLectureTitle = matchedLectureTitle,
                similarityScore = similarityScore,
                isQuestionSubmission = isQuestionSubmission
            )
        }
    }
}
