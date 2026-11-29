package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.Question
import com.facultyconnect.ai.domain.repository.AiRepository
import javax.inject.Inject

/**
 * Refines an existing AI or faculty draft reply using quick instructions
 * (e.g., "Make it more concise", "Add reference to HW2", "Ask student to attend office hours").
 */
class GenerateFacultyReplyDraftUseCase @Inject constructor(
    private val aiRepository: AiRepository,
    private val searchLectureContextUseCase: SearchLectureContextUseCase
) {
    suspend operator fun invoke(
        question: Question,
        currentDraft: String,
        instruction: String
    ): Result<String> {
        val queryText = "${question.title}\n${question.body}"
        val relevantChunks = searchLectureContextUseCase(
            queryText = queryText,
            courseCode = question.courseCode,
            topK = SearchLectureContextUseCase.DEFAULT_TOP_K
        ).map { it.chunk }

        return aiRepository.refineFacultyDraft(
            questionTitle = question.title,
            questionBody = question.body,
            currentDraft = currentDraft,
            instruction = instruction,
            lectureChunks = relevantChunks
        ).map { it.text }
    }
}
