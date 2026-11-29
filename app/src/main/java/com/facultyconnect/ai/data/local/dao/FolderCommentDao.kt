package com.facultyconnect.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderCommentDao {
    @Query(
        """
        SELECT * FROM folder_comments
        WHERE subjectCode = :subjectCode AND folderCategory = :folderCategory
        ORDER BY createdAt DESC
        """
    )
    fun observeComments(subjectCode: String, folderCategory: String): Flow<List<FolderCommentEntity>>

    @Query("SELECT * FROM folder_comments WHERE subjectCode = :subjectCode ORDER BY createdAt DESC")
    fun observeCommentsForSubject(subjectCode: String): Flow<List<FolderCommentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertComment(comment: FolderCommentEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertComments(comments: List<FolderCommentEntity>)

    @Query("DELETE FROM folder_comments WHERE id = :commentId")
    suspend fun deleteCommentById(commentId: String)

    @Query("DELETE FROM folder_comments WHERE subjectCode = :subjectCode")
    suspend fun deleteCommentsBySubject(subjectCode: String)

    @Query("SELECT COUNT(*) FROM folder_comments")
    suspend fun countComments(): Int
}
