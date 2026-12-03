package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.Answer
import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.util.runSuspendCatching
import java.util.UUID
import javax.inject.Inject

/**
 * Orchestrates the student submission flow:
 * 1. Persists the question locally with status PENDING_REVIEW.
 * 2. Searches Top-3 matching lecture chunks via cosine similarity.
 * 3. Calls Gemini Flash with lecture-grounded system instructions.
 * 4. Persists the AI first-draft answer (isAiDraft = true) and marks status AI_DRAFT_READY.
 */
class GenerateAiFirstDraftUseCase @Inject constructor(
    private val questionRepository: QuestionRepository,
    private val aiRepository: AiRepository,
    private val searchLectureContextUseCase: SearchLectureContextUseCase,
    private val queryLogRepository: QueryLogRepository,
    private val seedSynchronizer: SeedSynchronizer
) {
    suspend operator fun invoke(
        courseCode: String,
        title: String,
        body: String,
        authorName: String = "Student"
    ): Result<Question> = runSuspendCatching {
        val cleanCourse = courseCode.trim().uppercase()
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        require(cleanCourse.isNotBlank()) { "Course code is required." }
        require(cleanTitle.isNotBlank()) { "Question title is required." }

        seedSynchronizer.ensureReady()

        val queryText = listOf(cleanTitle, cleanBody)
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val questionEmbedResult = aiRepository.embedText(queryText, isDocument = false)

        val question = Question(
            id = "q-${UUID.randomUUID()}",
            courseCode = cleanCourse,
            title = cleanTitle,
            body = cleanBody,
            authorName = authorName.ifBlank { "Student" },
            createdAt = System.currentTimeMillis(),
            status = QuestionStatus.PENDING_REVIEW,
            embedding = questionEmbedResult.vector,
            embeddingSpace = questionEmbedResult.space
        )

        // Step 1: Save question immediately with PENDING_REVIEW as SSOT in Room.
        questionRepository.saveQuestion(question)

        // Step 2: Retrieve Top-3 relevant lecture chunks using the already-computed embedding.
        val topMatches = searchLectureContextUseCase(
            queryText = queryText,
            courseCode = cleanCourse,
            topK = SearchLectureContextUseCase.DEFAULT_TOP_K,
            precomputedEmbedding = questionEmbedResult.vector,
            precomputedSpace = questionEmbedResult.space
        )
        val lectureChunks = topMatches.map { it.chunk }

        // Log student question submission & RAG confidence for faculty Struggle Report analytics.
        queryLogRepository.logQuery(
            subjectCode = cleanCourse,
            studentName = question.authorName,
            queryText = queryText,
            matchedLectureTitle = topMatches.firstOrNull()?.chunk?.lectureTitle,
            similarityScore = topMatches.firstOrNull()?.score ?: 0f,
            isQuestionSubmission = true
        )

        // Step 3: Call Gemini Flash (with graceful offline fallback if offline/no key).
        val draftText = aiRepository.generateAcademicFirstDraft(
            questionTitle = question.title,
            questionBody = question.body,
            lectureChunks = lectureChunks
        ).getOrElse {
            return@runSuspendCatching question
        }.text.trim()

        if (draftText.isBlank()) {
            return@runSuspendCatching question
        }

        // Step 4: Save non-empty AI first-draft answer and advance status to AI_DRAFT_READY.
        val draftAnswer = Answer(
            id = "a-${UUID.randomUUID()}",
            questionId = question.id,
            authorName = "FacultyConnect AI Assistant",
            content = draftText,
            createdAt = System.currentTimeMillis(),
            isAiDraft = true,
            isApproved = false,
            citedSources = lectureChunks.map { it.lectureTitle }.distinct()
        )
        questionRepository.saveAnswer(draftAnswer)
        questionRepository.updateQuestionStatus(question.id, QuestionStatus.AI_DRAFT_READY)

        question.copy(status = QuestionStatus.AI_DRAFT_READY)
    }
}
