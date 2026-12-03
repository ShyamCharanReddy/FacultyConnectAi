package com.facultyconnect.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.domain.model.QuestionStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface QuestionDao {
    @Query("SELECT * FROM questions ORDER BY createdAt DESC")
    fun observeAllQuestions(): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions WHERE status = :status ORDER BY createdAt DESC")
    fun observeQuestionsByStatus(status: QuestionStatus): Flow<List<QuestionEntity>>

    @Query("SELECT * FROM questions WHERE id = :id LIMIT 1")
    fun observeQuestionById(id: String): Flow<QuestionEntity?>

    @Query("SELECT * FROM questions WHERE id = :id LIMIT 1")
    suspend fun getQuestionById(id: String): QuestionEntity?

    @Query("SELECT * FROM questions ORDER BY createdAt DESC")
    suspend fun getAllQuestions(): List<QuestionEntity>

    @Query(
        """
        SELECT DISTINCT q.* FROM questions q
        INNER JOIN answers a ON q.id = a.questionId
        WHERE q.courseCode = :courseCode
        ORDER BY q.createdAt DESC
        """
    )
    suspend fun getAnsweredQuestionsByCourse(courseCode: String): List<QuestionEntity>

    @Query(
        """
        SELECT DISTINCT q.* FROM questions q
        INNER JOIN answers a ON q.id = a.questionId
        ORDER BY q.createdAt DESC
        """
    )
    suspend fun getAllAnsweredQuestions(): List<QuestionEntity>

    @Upsert
    suspend fun insertQuestion(question: QuestionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertQuestions(questions: List<QuestionEntity>)

    @Query("UPDATE questions SET status = :status WHERE id = :questionId")
    suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus)

    @Query("UPDATE questions SET embedding = :embedding, embeddingSpace = :embeddingSpace WHERE id = :questionId")
    suspend fun updateQuestionEmbedding(questionId: String, embedding: List<Float>, embeddingSpace: String)

    @Query("DELETE FROM questions WHERE id = :questionId")
    suspend fun deleteQuestionById(questionId: String)

    @Query("SELECT COUNT(*) FROM questions")
    suspend fun countQuestions(): Int
}
