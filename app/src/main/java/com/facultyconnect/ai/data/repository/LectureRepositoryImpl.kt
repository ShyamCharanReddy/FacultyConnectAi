package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.LectureChunkDao
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.data.local.entity.toEntity
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.EmbeddingSpaces
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import com.facultyconnect.ai.util.ChunkingUtils
import com.facultyconnect.ai.util.VectorUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LectureRepositoryImpl @Inject constructor(
    private val lectureChunkDao: LectureChunkDao,
    private val aiRepository: AiRepository,
    private val databaseSeeder: DatabaseSeeder
) : LectureRepository {

    override fun observeLectureChunks(courseCode: String?): Flow<List<LectureChunk>> {
        val flow = if (courseCode.isNullOrBlank()) {
            lectureChunkDao.observeAllChunks()
        } else {
            lectureChunkDao.observeChunksByCourse(courseCode)
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getLectureChunks(courseCode: String?): List<LectureChunk> {
        databaseSeeder.ensureSeeded()
        val entities = if (courseCode.isNullOrBlank()) {
            lectureChunkDao.getAllChunks()
        } else {
            lectureChunkDao.getChunksByCourse(courseCode)
        }
        return entities.map { it.toDomain() }
    }

    override suspend fun ingestLectureNotes(
        courseCode: String,
        lectureTitle: String,
        rawNotes: String,
        materialId: String?
    ): List<LectureChunk> {
        databaseSeeder.ensureSeeded()
        val textChunks = ChunkingUtils.chunkText(
            text = rawNotes,
            chunkSize = 650,
            overlap = 100
        )
        if (textChunks.isEmpty()) return emptyList()

        val lectureChunks = textChunks.map { chunk ->
            val embeddingText = "$lectureTitle\n${chunk.text}"
            val embedResult = aiRepository.embedText(embeddingText, isDocument = true)
            LectureChunk(
                id = "${courseCode.lowercase()}-${UUID.randomUUID()}",
                courseCode = courseCode,
                lectureTitle = lectureTitle,
                content = chunk.text,
                embedding = embedResult.vector,
                materialId = materialId,
                embeddingSpace = embedResult.space
            )
        }

        lectureChunkDao.insertChunks(lectureChunks.map { it.toEntity() })

        return lectureChunks
    }

    override suspend fun deleteChunksByMaterialId(materialId: String) {
        lectureChunkDao.deleteChunksByMaterialId(materialId)
    }

    override suspend fun deleteChunksByCourse(courseCode: String) {
        lectureChunkDao.deleteChunksByCourse(courseCode)
    }

    override suspend fun searchRelevantChunks(
        queryEmbedding: List<Float>,
        courseCode: String,
        topK: Int
    ): List<ScoredLectureChunk> = searchRelevantChunksInSpace(
        queryEmbedding = queryEmbedding,
        querySpace = EmbeddingSpaces.LOCAL_TRIGRAM,
        fallbackOfflineQueryEmbedding = null,
        courseCode = courseCode,
        topK = topK
    )

    override suspend fun searchRelevantChunksInSpace(
        queryEmbedding: List<Float>,
        querySpace: String,
        fallbackOfflineQueryEmbedding: List<Float>?,
        courseCode: String,
        topK: Int
    ): List<ScoredLectureChunk> {
        databaseSeeder.ensureSeeded()
        if (queryEmbedding.isEmpty()) return emptyList()

        val chunks = if (courseCode.isBlank()) {
            lectureChunkDao.getAllChunks()
        } else {
            lectureChunkDao.getChunksByCourse(courseCode).ifEmpty {
                lectureChunkDao.getAllChunks()
            }
        }.map { it.toDomain() }

        return chunks
            .mapNotNull { chunk ->
                val similarity = when {
                    chunk.embeddingSpace == querySpace ->
                        VectorUtils.cosineSimilarity(queryEmbedding, chunk.embedding)
                    querySpace == EmbeddingSpaces.LOCAL_TRIGRAM -> {
                        val offlineChunkVec = VectorUtils.generateDeterministicEmbedding(
                            "${chunk.lectureTitle}\n${chunk.content}"
                        )
                        VectorUtils.cosineSimilarity(queryEmbedding, offlineChunkVec)
                    }
                    fallbackOfflineQueryEmbedding != null -> {
                        val offlineChunkVec = if (chunk.embeddingSpace == EmbeddingSpaces.LOCAL_TRIGRAM &&
                            chunk.embedding.isNotEmpty()
                        ) {
                            chunk.embedding
                        } else {
                            VectorUtils.generateDeterministicEmbedding("${chunk.lectureTitle}\n${chunk.content}")
                        }
                        VectorUtils.cosineSimilarity(fallbackOfflineQueryEmbedding, offlineChunkVec)
                    }
                    else -> null
                }
                similarity?.let { ScoredLectureChunk(chunk = chunk, score = it) }
            }
            .sortedByDescending { it.score }
            .take(topK)
    }

    override suspend fun ensureSeeded() {
        databaseSeeder.ensureSeeded()
    }

    override suspend fun upgradeSeedChunkEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) {
        val seedChunks = lectureChunkDao.getAllChunks().filter { it.id.startsWith("seed-chunk-") }
        for (chunk in seedChunks) {
            val remoteVector = embedFn("${chunk.lectureTitle}\n${chunk.content}") ?: return
            lectureChunkDao.updateChunkEmbedding(chunk.id, remoteVector, EmbeddingSpaces.REMOTE_GEMINI)
        }
    }
}
