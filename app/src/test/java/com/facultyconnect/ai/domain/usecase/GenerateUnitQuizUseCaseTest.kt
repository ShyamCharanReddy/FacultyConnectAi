package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.model.StudentQueryLog
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.UnitQuizMode
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.EmbeddingResult
import com.facultyconnect.ai.domain.repository.GeneratedTextResult
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import com.facultyconnect.ai.domain.repository.StudyMaterialRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerateUnitQuizUseCaseTest {

    @Test
    fun `offline unit quiz returns 5 grounded MCQs and logs quiz misses to query log repository`() = runTest {
        val fakeLogRepo = RecordingQueryLogRepository()
        val useCase = GenerateUnitQuizUseCase(
            lectureRepository = FakeLectureRepository(),
            studyMaterialRepository = FakeStudyMaterialRepository(),
            aiRepository = OfflineAiRepository(remoteJsonResponse = null),
            queryLogRepository = fakeLogRepo
        )

        val result = useCase("CS101", FolderCategory.UNIT_1).getOrThrow()
        assertFalse(result.isFromRemoteModel)
        assertEquals(5, result.questions.size)
        result.questions.forEach { q ->
            assertEquals(4, q.options.size)
            assertTrue(q.correctOptionIndex in 0..3)
        }

        useCase.recordQuizMiss(
            subjectCode = "CS101",
            studentName = "Aarav Verma",
            folderCategory = FolderCategory.UNIT_1,
            question = result.questions.first()
        )
        assertEquals(1, fakeLogRepo.logged.size)
        assertTrue(fakeLogRepo.logged.first().queryText.startsWith("[Quiz Miss - Unit 1]"))
        assertEquals("CS101", fakeLogRepo.logged.first().subjectCode)
    }

    @Test
    fun `remote Gemini JSON array response is parsed cleanly into 5 UnitQuizQuestions`() = runTest {
        val fakeJson = """
            ```json
            [
              {"id":"q1","question":"Q1?","options":["A","B","C","D"],"correctOptionIndex":0,"explanation":"Exp 1","concept":"Big-O"},
              {"id":"q2","question":"Q2?","options":["A","B","C","D"],"correctOptionIndex":1,"explanation":"Exp 2","concept":"Omega"},
              {"id":"q3","question":"Q3?","options":["A","B","C","D"],"correctOptionIndex":2,"explanation":"Exp 3","concept":"Theta"},
              {"id":"q4","question":"Q4?","options":["A","B","C","D"],"correctOptionIndex":3,"explanation":"Exp 4","concept":"Merge Sort"},
              {"id":"q5","question":"Q5?","options":["A","B","C","D"],"correctOptionIndex":0,"explanation":"Exp 5","concept":"Binary Search"}
            ]
            ```
        """.trimIndent()

        val useCase = GenerateUnitQuizUseCase(
            lectureRepository = FakeLectureRepository(),
            studyMaterialRepository = FakeStudyMaterialRepository(),
            aiRepository = OfflineAiRepository(remoteJsonResponse = fakeJson),
            queryLogRepository = RecordingQueryLogRepository()
        )

        val result = useCase("CS101", FolderCategory.UNIT_1).getOrThrow()
        assertTrue(result.isFromRemoteModel)
        assertEquals(5, result.questions.size)
        assertEquals("Theta", result.questions[2].concept)
        assertEquals(2, result.questions[2].correctOptionIndex)
    }

    @Test
    fun `custom unit offline quiz generates 5 varied questions grounded in uploaded unit notes`() = runTest {
        val customNotesRepo = object : LectureRepository {
            private val chunk = LectureChunk(
                id = "os-1",
                courseCode = "OS401",
                lectureTitle = "Unit 4 • Virtual_Memory_Paging.pdf",
                content = "Demand paging loads pages lazily on page fault rather than preloading the entire address space. " +
                    "Thrashing occurs when working sets exceed available physical frames and disk swap dominates CPU time.",
                embedding = listOf(1f, 0f)
            )
            override fun observeLectureChunks(courseCode: String?) = flowOf(listOf(chunk))
            override suspend fun getLectureChunks(courseCode: String?) = listOf(chunk)
            override suspend fun ingestLectureNotes(
                courseCode: String, lectureTitle: String, rawNotes: String, materialId: String?
            ): List<LectureChunk> = emptyList()
            override suspend fun deleteChunksByMaterialId(materialId: String) = Unit
            override suspend fun deleteChunksByCourse(courseCode: String) = Unit
            override suspend fun searchRelevantChunks(
                queryEmbedding: List<Float>, courseCode: String, topK: Int
            ): List<ScoredLectureChunk> = emptyList()
            override suspend fun ensureSeeded() = Unit
            override suspend fun upgradeSeedChunkEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) = Unit
        }

        val useCase = GenerateUnitQuizUseCase(
            lectureRepository = customNotesRepo,
            studyMaterialRepository = FakeStudyMaterialRepository(),
            aiRepository = OfflineAiRepository(remoteJsonResponse = null),
            queryLogRepository = RecordingQueryLogRepository()
        )

        val result = useCase("OS401", FolderCategory.UNIT_4).getOrThrow()
        assertFalse(result.isFromRemoteModel)
        assertEquals(5, result.questions.size)
        assertTrue(result.questions.map { it.correctOptionIndex }.toSet().size > 1)
        assertTrue(result.questions.first().question.contains("Virtual Memory Paging"))
    }

    @Test
    fun `exam scenario mode produces 5 scenario-framed questions`() = runTest {
        val useCase = GenerateUnitQuizUseCase(
            lectureRepository = FakeLectureRepository(),
            studyMaterialRepository = FakeStudyMaterialRepository(),
            aiRepository = OfflineAiRepository(remoteJsonResponse = null),
            queryLogRepository = RecordingQueryLogRepository()
        )

        val result = useCase("CS101", FolderCategory.UNIT_1, UnitQuizMode.EXAM_SCENARIO).getOrThrow()
        assertEquals(UnitQuizMode.EXAM_SCENARIO, result.mode)
        assertEquals(5, result.questions.size)
        assertTrue(result.questions.all { it.question.startsWith("Exam Scenario") })
    }

    @Test
    fun `retest weak topics targets logged quiz misses and low confidence unit queries`() = runTest {
        val logRepo = RecordingQueryLogRepository().apply {
            logged += StudentQueryLog(
                id = "m1",
                subjectCode = "CS101",
                studentName = "Aarav Verma",
                queryText = "[Quiz Miss - Unit 1] Logarithmic Complexity: Binary search trace?",
                matchedLectureTitle = "Unit 1 • AI Practice Quiz",
                similarityScore = 0.0f,
                isQuestionSubmission = false
            )
            logged += StudentQueryLog(
                id = "s1",
                subjectCode = "CS101",
                studentName = "Aarav Verma",
                queryText = "Master Theorem recurrence relation case 2",
                matchedLectureTitle = "Unit 1 • Lecture1_Complexity_Slides.pptx",
                similarityScore = 0.42f,
                isQuestionSubmission = true
            )
        }
        val useCase = GenerateUnitQuizUseCase(
            lectureRepository = FakeLectureRepository(),
            studyMaterialRepository = FakeStudyMaterialRepository(),
            aiRepository = OfflineAiRepository(remoteJsonResponse = null),
            queryLogRepository = logRepo
        )

        val result = useCase("CS101", FolderCategory.UNIT_1, UnitQuizMode.RETEST_WEAK_TOPICS).getOrThrow()
        assertEquals(UnitQuizMode.RETEST_WEAK_TOPICS, result.mode)
        assertEquals(2, result.weakTopicCount)
        assertEquals(5, result.questions.size)
        assertTrue(
            result.questions.any { it.concept.contains("Logarithmic Complexity", ignoreCase = true) }
        )
        assertTrue(
            result.questions.any {
                it.concept.contains("Master Theorem", ignoreCase = true) ||
                    it.question.contains("Master Theorem", ignoreCase = true)
            }
        )
    }

    private class RecordingQueryLogRepository : QueryLogRepository {
        val logged = mutableListOf<StudentQueryLog>()

        override fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLog>> =
            flowOf(logged)

        override suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLog> = logged

        override suspend fun getAllLogs(): List<StudentQueryLog> = logged

        override suspend fun logQuery(
            subjectCode: String,
            studentName: String,
            queryText: String,
            matchedLectureTitle: String?,
            similarityScore: Float,
            isQuestionSubmission: Boolean
        ) {
            logged += StudentQueryLog(
                id = "log-${logged.size + 1}",
                subjectCode = subjectCode,
                studentName = studentName,
                queryText = queryText,
                matchedLectureTitle = matchedLectureTitle,
                similarityScore = similarityScore,
                isQuestionSubmission = isQuestionSubmission
            )
        }
    }

    private class FakeLectureRepository : LectureRepository {
        private val sampleChunk = LectureChunk(
            id = "c1",
            courseCode = "CS101",
            lectureTitle = "Unit 1 • Lecture1_Complexity_Slides.pptx",
            content = "Asymptotic Big-O notation drops lower-order terms and constant multipliers.",
            embedding = listOf(1f, 0f)
        )

        override fun observeLectureChunks(courseCode: String?): Flow<List<LectureChunk>> =
            flowOf(listOf(sampleChunk))

        override suspend fun getLectureChunks(courseCode: String?): List<LectureChunk> =
            listOf(sampleChunk)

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
        ): List<ScoredLectureChunk> = emptyList()
        override suspend fun ensureSeeded() = Unit
        override suspend fun upgradeSeedChunkEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) = Unit
    }

    private class FakeStudyMaterialRepository : StudyMaterialRepository {
        override fun observeAllMaterials(): Flow<List<StudyMaterial>> = flowOf(emptyList())
        override fun observeMaterialsBySubject(subjectCode: String): Flow<List<StudyMaterial>> = flowOf(emptyList())
        override fun observeMaterialsBySubjectAndFolder(subjectCode: String, folderCategory: FolderCategory): Flow<List<StudyMaterial>> = flowOf(emptyList())
        override suspend fun getMaterialsBySubject(subjectCode: String): List<StudyMaterial> = emptyList()
        override suspend fun getMaterialsBySubjectAndFolder(subjectCode: String, folderCategory: FolderCategory): List<StudyMaterial> = emptyList()
        override suspend fun getMaterialById(id: String): StudyMaterial? = null
        override suspend fun uploadMaterial(
            subjectCode: String, subjectName: String, folderCategory: FolderCategory,
            title: String, fileName: String, fileExtension: String, mimeType: String,
            contentBody: String, localUri: String?, fileSizeLabel: String, uploadedBy: String
        ): Result<StudyMaterial> = Result.failure(UnsupportedOperationException())
        override suspend fun updateMaterial(
            materialId: String, folderCategory: FolderCategory, title: String, fileName: String,
            fileExtension: String, mimeType: String, contentBody: String, localUri: String?, fileSizeLabel: String
        ): Result<StudyMaterial> = Result.failure(UnsupportedOperationException())
        override suspend fun deleteMaterial(materialId: String): Result<Unit> = Result.success(Unit)
        override suspend fun markDownloaded(materialId: String) = Unit
        override suspend fun ensureSeeded() = Unit
    }

    private class OfflineAiRepository(private val remoteJsonResponse: String?) : AiRepository {
        override val isApiKeyConfigured: Boolean = remoteJsonResponse != null
        override suspend fun embedText(text: String, isDocument: Boolean): EmbeddingResult =
            EmbeddingResult(listOf(1f, 0f), false)
        override suspend fun tryRemoteEmbedOnly(text: String, isDocument: Boolean): List<Float>? = null
        override suspend fun generateAcademicFirstDraft(
            questionTitle: String, questionBody: String, lectureChunks: List<LectureChunk>
        ): Result<GeneratedTextResult> = Result.success(GeneratedTextResult("", false))
        override suspend fun refineFacultyDraft(
            questionTitle: String, questionBody: String, currentDraft: String, instruction: String, lectureChunks: List<LectureChunk>
        ): Result<GeneratedTextResult> = Result.success(GeneratedTextResult("", false))
        override suspend fun generateStruggleReportAnalysis(
            systemPrompt: String, analyticsPrompt: String
        ): Result<GeneratedTextResult> = Result.success(
            GeneratedTextResult(
                text = remoteJsonResponse.orEmpty(),
                isFromRemoteModel = remoteJsonResponse != null
            )
        )
    }
}
