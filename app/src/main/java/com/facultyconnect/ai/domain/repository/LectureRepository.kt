package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.LectureChunk
import kotlinx.coroutines.flow.Flow

data class ScoredLectureChunk(
    val chunk: LectureChunk,
    val score: Float
)

interface LectureRepository {
    fun observeLectureChunks(courseCode: String? = null): Flow<List<LectureChunk>>
    suspend fun getLectureChunks(courseCode: String? = null): List<LectureChunk>
    suspend fun ingestLectureNotes(
        courseCode: String,
        lectureTitle: String,
        rawNotes: String,
        materialId: String? = null
    ): List<LectureChunk>
    suspend fun deleteChunksByMaterialId(materialId: String)
    suspend fun deleteChunksByCourse(courseCode: String)
    suspend fun searchRelevantChunks(
        queryEmbedding: List<Float>,
        courseCode: String,
        topK: Int = 3
    ): List<ScoredLectureChunk>
    suspend fun searchRelevantChunksInSpace(
        queryEmbedding: List<Float>,
        querySpace: String,
        fallbackOfflineQueryEmbedding: List<Float>? = null,
        courseCode: String,
        topK: Int = 3
    ): List<ScoredLectureChunk> = searchRelevantChunks(queryEmbedding, courseCode, topK)
    suspend fun ensureSeeded()
    suspend fun upgradeSeedChunkEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?)
}
