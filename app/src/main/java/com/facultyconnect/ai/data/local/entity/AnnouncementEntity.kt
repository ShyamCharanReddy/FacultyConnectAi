package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.Announcement
import com.facultyconnect.ai.domain.model.AnnouncementComment
import com.facultyconnect.ai.domain.model.AnnouncementPriority
import com.facultyconnect.ai.domain.model.UserRole

@Entity(tableName = "announcements")
data class AnnouncementEntity(
    @PrimaryKey val id: String,
    val subjectCode: String,
    val title: String,
    val body: String,
    val priority: String,
    val isPinned: Boolean,
    val allowStudentComments: Boolean,
    val attachmentName: String? = null,
    val attachmentUri: String? = null,
    val authorName: String,
    val createdAt: Long,
    val isReadByStudent: Boolean = false
)

@Entity(
    tableName = "announcement_comments",
    foreignKeys = [
        ForeignKey(
            entity = AnnouncementEntity::class,
            parentColumns = ["id"],
            childColumns = ["announcementId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["announcementId"])]
)
data class AnnouncementCommentEntity(
    @PrimaryKey val id: String,
    val announcementId: String,
    val authorName: String,
    val authorId: String? = null,
    val authorRole: String,
    val commentText: String,
    val createdAt: Long
)

fun AnnouncementEntity.toDomain(): Announcement = Announcement(
    id = id,
    subjectCode = subjectCode,
    title = title,
    body = body,
    priority = AnnouncementPriority.fromStorageKey(priority),
    isPinned = isPinned,
    allowStudentComments = allowStudentComments,
    attachmentName = attachmentName,
    attachmentUri = attachmentUri,
    authorName = authorName,
    createdAt = createdAt,
    isReadByStudent = isReadByStudent
)

fun Announcement.toEntity(): AnnouncementEntity = AnnouncementEntity(
    id = id,
    subjectCode = subjectCode,
    title = title,
    body = body,
    priority = priority.name,
    isPinned = isPinned,
    allowStudentComments = allowStudentComments,
    attachmentName = attachmentName,
    attachmentUri = attachmentUri,
    authorName = authorName,
    createdAt = createdAt,
    isReadByStudent = isReadByStudent
)

fun AnnouncementCommentEntity.toDomain(): AnnouncementComment = AnnouncementComment(
    id = id,
    announcementId = announcementId,
    authorName = authorName,
    authorRole = UserRole.entries.firstOrNull { it.name == authorRole } ?: UserRole.STUDENT,
    commentText = commentText,
    createdAt = createdAt
)

fun AnnouncementComment.toEntity(): AnnouncementCommentEntity = AnnouncementCommentEntity(
    id = id,
    announcementId = announcementId,
    authorName = authorName,
    authorRole = authorRole.name,
    commentText = commentText,
    createdAt = createdAt
)
