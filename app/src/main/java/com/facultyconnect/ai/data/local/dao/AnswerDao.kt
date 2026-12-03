package com.facultyconnect.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnswerDao {
    @Query("SELECT * FROM answers WHERE questionId = :questionId ORDER BY createdAt DESC")
    fun observeAnswersForQuestion(questionId: String): Flow<List<AnswerEntity>>

    @Query("SELECT * FROM answers ORDER BY createdAt DESC")
    fun observeAllAnswers(): Flow<List<AnswerEntity>>

    @Query("SELECT * FROM answers WHERE questionId = :questionId ORDER BY isApproved DESC, createdAt DESC")
    suspend fun getAnswersForQuestion(questionId: String): List<AnswerEntity>

    @Query("SELECT * FROM answers WHERE id = :id LIMIT 1")
    suspend fun getAnswerById(id: String): AnswerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnswer(answer: AnswerEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAnswers(answers: List<AnswerEntity>)

    @Update
    suspend fun updateAnswer(answer: AnswerEntity)

    @Query("DELETE FROM answers WHERE id = :answerId")
    suspend fun deleteAnswerById(answerId: String)

    @Query("SELECT COUNT(*) FROM answers")
    suspend fun countAnswers(): Int
}
