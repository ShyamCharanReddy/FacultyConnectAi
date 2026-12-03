package com.facultyconnect.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.facultyconnect.ai.data.local.entity.LectureChunkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LectureChunkDao {
    @Query("SELECT * FROM lecture_chunks ORDER BY courseCode ASC, lectureTitle ASC")
    fun observeAllChunks(): Flow<List<LectureChunkEntity>>

    @Query("SELECT * FROM lecture_chunks WHERE courseCode = :courseCode ORDER BY lectureTitle ASC")
    fun observeChunksByCourse(courseCode: String): Flow<List<LectureChunkEntity>>

    @Query("SELECT * FROM lecture_chunks")
    suspend fun getAllChunks(): List<LectureChunkEntity>

    @Query("SELECT * FROM lecture_chunks WHERE courseCode = :courseCode")
    suspend fun getChunksByCourse(courseCode: String): List<LectureChunkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunk(chunk: LectureChunkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunks(chunks: List<LectureChunkEntity>)

    @Query("UPDATE lecture_chunks SET embedding = :embedding, embeddingSpace = :embeddingSpace WHERE id = :chunkId")
    suspend fun updateChunkEmbedding(chunkId: String, embedding: List<Float>, embeddingSpace: String)

    @Query("DELETE FROM lecture_chunks WHERE materialId = :materialId")
    suspend fun deleteChunksByMaterialId(materialId: String)

    @Query("DELETE FROM lecture_chunks WHERE courseCode = :courseCode")
    suspend fun deleteChunksByCourse(courseCode: String)

    @Query("SELECT COUNT(*) FROM lecture_chunks")
    suspend fun countChunks(): Int
}
