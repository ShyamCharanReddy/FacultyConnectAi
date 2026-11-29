package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.FolderComment
import com.facultyconnect.ai.domain.model.UserRole
import kotlinx.coroutines.flow.Flow

interface FolderCommentRepository {
    fun observeComments(subjectCode: String, folderCategory: String): Flow<List<FolderComment>>
    fun observeCommentsForSubject(subjectCode: String): Flow<List<FolderComment>>
    suspend fun addComment(
        subjectCode: String,
        folderCategory: String,
        authorName: String,
        authorRole: UserRole,
        messageText: String,
        imageUri: String?
    ): Result<FolderComment>
    suspend fun deleteComment(commentId: String)
}
