package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.Announcement
import com.facultyconnect.ai.domain.model.AnnouncementPriority
import com.facultyconnect.ai.domain.model.AnnouncementThread
import com.facultyconnect.ai.domain.model.UserRole
import kotlinx.coroutines.flow.Flow

interface AnnouncementsRepository {
    fun observeUnreadCount(): Flow<Int>
    fun observeAnnouncementThreads(subjectCode: String? = null): Flow<List<AnnouncementThread>>

    suspend fun createAnnouncement(
        subjectCode: String,
        title: String,
        body: String,
        priority: AnnouncementPriority,
        isPinned: Boolean,
        allowStudentComments: Boolean,
        attachmentName: String?,
        attachmentUri: String?,
        authorName: String
    ): Result<Announcement>

    suspend fun updateAnnouncement(announcement: Announcement): Result<Announcement>
    suspend fun deleteAnnouncement(announcementId: String): Result<Unit>
    suspend fun markAsRead(announcementId: String)
    suspend fun markAllAsRead()

    suspend fun addComment(
        announcementId: String,
        authorName: String,
        authorRole: UserRole,
        commentText: String
    ): Result<Unit>
}
