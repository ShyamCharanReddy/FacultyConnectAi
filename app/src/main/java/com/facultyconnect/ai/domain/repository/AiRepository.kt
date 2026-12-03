package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.LectureChunk

object EmbeddingSpaces {
    const val REMOTE_GEMINI = "gemini-embed-004"
    const val LOCAL_TRIGRAM = "local-trigram-v1"
}

data class EmbeddingResult(
    val vector: List<Float>,
    val isRemote: Boolean,
    val space: String = if (isRemote) EmbeddingSpaces.REMOTE_GEMINI else EmbeddingSpaces.LOCAL_TRIGRAM
)

data class GeneratedTextResult(
    val text: String,
    val isFromRemoteModel: Boolean
)

interface AiRepository {
    val isApiKeyConfigured: Boolean
    suspend fun embedText(text: String, isDocument: Boolean = false): EmbeddingResult
    suspend fun embedForSpace(
        text: String,
        expectRemote: Boolean,
        isDocument: Boolean = false
    ): EmbeddingResult = embedText(text, isDocument)
    suspend fun tryRemoteEmbedOnly(text: String, isDocument: Boolean = false): List<Float>?
    suspend fun generateAcademicFirstDraft(
        questionTitle: String,
        questionBody: String,
        lectureChunks: List<LectureChunk>
    ): Result<GeneratedTextResult>
    suspend fun refineFacultyDraft(
        questionTitle: String,
        questionBody: String,
        currentDraft: String,
        instruction: String,
        lectureChunks: List<LectureChunk>
    ): Result<GeneratedTextResult>

    suspend fun generateStruggleReportAnalysis(
        systemPrompt: String,
        analyticsPrompt: String
    ): Result<GeneratedTextResult>

    suspend fun generateUnitQuizJson(
        systemPrompt: String,
        quizPrompt: String
    ): Result<GeneratedTextResult> = generateStruggleReportAnalysis(systemPrompt, quizPrompt)
}
