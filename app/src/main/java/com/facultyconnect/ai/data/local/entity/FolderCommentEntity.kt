package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.FolderComment
import com.facultyconnect.ai.domain.model.UserRole

@Entity(tableName = "folder_comments")
data class FolderCommentEntity(
    @PrimaryKey val id: String,
    val subjectCode: String,
    val folderCategory: String,
    val authorName: String,
    val authorId: String? = null,
    val authorRole: String, // "STUDENT" | "FACULTY"
    val messageText: String,
    val imageUri: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

fun FolderCommentEntity.toDomain(): FolderComment = FolderComment(
    id = id,
    subjectCode = subjectCode,
    folderCategory = folderCategory,
    authorName = authorName,
    authorId = authorId,
    authorRole = UserRole.entries.firstOrNull { it.name == authorRole } ?: UserRole.STUDENT,
    messageText = messageText,
    imageUri = imageUri,
    createdAt = createdAt
)

fun FolderComment.toEntity(): FolderCommentEntity = FolderCommentEntity(
    id = id,
    subjectCode = subjectCode,
    folderCategory = folderCategory,
    authorName = authorName,
    authorId = authorId,
    authorRole = authorRole.name,
    messageText = messageText,
    imageUri = imageUri,
    createdAt = createdAt
)
