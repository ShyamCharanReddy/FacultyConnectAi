package com.facultyconnect.ai.domain.model

data class FolderComment(
    val id: String,
    val subjectCode: String,
    val folderCategory: String, // "ALL" or FolderCategory.name
    val authorName: String,
    val authorId: String? = null,
    val authorRole: UserRole,
    val messageText: String,
    val imageUri: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
