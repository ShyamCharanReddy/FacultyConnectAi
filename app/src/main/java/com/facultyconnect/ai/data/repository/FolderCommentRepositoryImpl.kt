package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.domain.model.FolderComment
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.FolderCommentRepository
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FolderCommentRepositoryImpl @Inject constructor(
    private val folderCommentDao: FolderCommentDao,
    private val databaseSeeder: DatabaseSeeder,
    private val supabaseSyncRepository: SupabaseSyncRepository
) : FolderCommentRepository {

    constructor(
        folderCommentDao: FolderCommentDao,
        databaseSeeder: DatabaseSeeder
    ) : this(folderCommentDao, databaseSeeder, NoOpSupabaseSyncRepository)

    override fun observeComments(
        subjectCode: String,
        folderCategory: String
    ): Flow<List<FolderComment>> {
        val flow = if (folderCategory == ALL_FOLDERS_KEY) {
            folderCommentDao.observeCommentsForSubject(subjectCode)
        } else {
            folderCommentDao.observeComments(subjectCode, folderCategory)
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeCommentsForSubject(subjectCode: String): Flow<List<FolderComment>> {
        return folderCommentDao.observeCommentsForSubject(subjectCode)
            .map { list -> list.map { it.toDomain() } }
    }

    override suspend fun addComment(
        subjectCode: String,
        folderCategory: String,
        authorName: String,
        authorRole: UserRole,
        messageText: String,
        imageUri: String?
    ): Result<FolderComment> = runCatching {
        databaseSeeder.ensureSeeded()
        val cleanText = messageText.trim()
        require(cleanText.isNotBlank() || !imageUri.isNullOrBlank()) {
            "Enter a message or attach an image."
        }
        val entity = FolderCommentEntity(
            id = "cmt-${UUID.randomUUID()}",
            subjectCode = subjectCode.trim().uppercase(),
            folderCategory = folderCategory.ifBlank { ALL_FOLDERS_KEY },
            authorName = authorName.ifBlank { authorRole.label },
            authorRole = authorRole.name,
            messageText = cleanText,
            imageUri = imageUri,
            createdAt = System.currentTimeMillis()
        )
        folderCommentDao.insertComment(entity)
        supabaseSyncRepository.pushFolderComment(entity)
        entity.toDomain()
    }

    override suspend fun deleteComment(commentId: String) {
        folderCommentDao.deleteCommentById(commentId)
    }

    companion object {
        const val ALL_FOLDERS_KEY = "ALL"
    }
}
