package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.domain.model.FolderComment
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.FolderCommentRepository
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.util.runSuspendCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FolderCommentRepositoryImpl @Inject constructor(
    private val folderCommentDao: FolderCommentDao,
    private val databaseSeeder: DatabaseSeeder,
    private val supabaseSyncRepository: SupabaseSyncRepository,
    private val sessionPreferences: SessionPreferences
) : FolderCommentRepository {

    constructor(
        folderCommentDao: FolderCommentDao,
        databaseSeeder: DatabaseSeeder
    ) : this(folderCommentDao, databaseSeeder, NoOpSupabaseSyncRepository, EmptyPrefs)

    constructor(
        folderCommentDao: FolderCommentDao,
        databaseSeeder: DatabaseSeeder,
        supabaseSyncRepository: SupabaseSyncRepository
    ) : this(folderCommentDao, databaseSeeder, supabaseSyncRepository, EmptyPrefs)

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
    ): Result<FolderComment> = runSuspendCatching {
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
            authorId = sessionPreferences.currentUserIdFlow.first(),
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
        supabaseSyncRepository.deleteRemoteFolderComment(commentId)
    }

    companion object {
        const val ALL_FOLDERS_KEY = "ALL"

        private object EmptyPrefs : SessionPreferences {
            override val currentUserIdFlow: Flow<String?> = flowOf(null)
            override val userRoleFlow: Flow<UserRole> = flowOf(UserRole.STUDENT)
            override val accessTokenFlow: Flow<String?> = flowOf(null)
            override suspend fun getAccessToken(): String? = null
            override suspend fun getRefreshToken(): String? = null
            override suspend fun saveSession(userId: String, role: UserRole) = Unit
            override suspend fun saveAuthTokens(accessToken: String?, refreshToken: String?) = Unit
            override suspend fun clearSession() = Unit
        }
    }
}
