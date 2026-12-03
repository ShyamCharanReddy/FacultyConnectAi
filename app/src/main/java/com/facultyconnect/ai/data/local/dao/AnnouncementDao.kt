package com.facultyconnect.ai.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnnouncementDao {

    @Query("SELECT COUNT(*) FROM announcements")
    suspend fun countAnnouncements(): Int

    @Query("SELECT COUNT(*) FROM announcements WHERE isReadByStudent = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM announcements ORDER BY isPinned DESC, createdAt DESC")
    fun observeAllAnnouncements(): Flow<List<AnnouncementEntity>>

    @Query(
        """
        SELECT * FROM announcements
        WHERE subjectCode = 'ALL' OR subjectCode = :subjectCode
        ORDER BY isPinned DESC, createdAt DESC
        """
    )
    fun observeAnnouncementsBySubject(subjectCode: String): Flow<List<AnnouncementEntity>>

    @Query("SELECT * FROM announcements WHERE id = :id LIMIT 1")
    suspend fun getAnnouncementById(id: String): AnnouncementEntity?

    @Query("SELECT * FROM announcements ORDER BY isPinned DESC, createdAt DESC")
    suspend fun getAllAnnouncements(): List<AnnouncementEntity>

    @Upsert
    suspend fun insertAnnouncement(announcement: AnnouncementEntity)

    @Upsert
    suspend fun insertAnnouncements(announcements: List<AnnouncementEntity>)

    @Query("DELETE FROM announcements WHERE id = :announcementId")
    suspend fun deleteAnnouncementById(announcementId: String)

    @Query("UPDATE announcements SET isReadByStudent = 1 WHERE id = :announcementId")
    suspend fun markAsRead(announcementId: String)

    @Query("UPDATE announcements SET isReadByStudent = 1 WHERE isReadByStudent = 0")
    suspend fun markAllAsRead()

    @Query("SELECT * FROM announcement_comments ORDER BY createdAt ASC")
    fun observeAllComments(): Flow<List<AnnouncementCommentEntity>>

    @Query("SELECT * FROM announcement_comments WHERE announcementId = :announcementId ORDER BY createdAt ASC")
    suspend fun getCommentsForAnnouncement(announcementId: String): List<AnnouncementCommentEntity>

    @Query("SELECT * FROM announcement_comments ORDER BY createdAt ASC")
    suspend fun getAllComments(): List<AnnouncementCommentEntity>

    @Upsert
    suspend fun insertComment(comment: AnnouncementCommentEntity)

    @Upsert
    suspend fun insertComments(comments: List<AnnouncementCommentEntity>)

    @Query("DELETE FROM announcement_comments WHERE id = :commentId")
    suspend fun deleteCommentById(commentId: String)
}
