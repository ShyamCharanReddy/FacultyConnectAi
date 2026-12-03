package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.dao.AnnouncementDao
import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.data.local.entity.toEntity
import com.facultyconnect.ai.domain.model.Announcement
import com.facultyconnect.ai.domain.model.AnnouncementPriority
import com.facultyconnect.ai.domain.model.AnnouncementThread
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.AnnouncementsRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnnouncementsRepositoryImpl @Inject constructor(
    private val announcementDao: AnnouncementDao,
    private val seedSynchronizer: SeedSynchronizer,
    private val supabaseSyncRepository: SupabaseSyncRepository,
    private val sessionPreferences: SessionPreferences
) : AnnouncementsRepository {

    constructor(
        announcementDao: AnnouncementDao,
        seedSynchronizer: SeedSynchronizer
    ) : this(announcementDao, seedSynchronizer, NoOpSupabaseSyncRepository, EmptyPrefs)

    constructor(
        announcementDao: AnnouncementDao,
        seedSynchronizer: SeedSynchronizer,
        supabaseSyncRepository: SupabaseSyncRepository
    ) : this(announcementDao, seedSynchronizer, supabaseSyncRepository, EmptyPrefs)

    override fun observeUnreadCount(): Flow<Int> =
        announcementDao.observeUnreadCount()
            .onStart { seedSynchronizer.ensureReady() }

    override fun observeAnnouncementThreads(subjectCode: String?): Flow<List<AnnouncementThread>> {
        val announcementsFlow = if (subjectCode.isNullOrBlank() || subjectCode.equals("ALL", ignoreCase = true)) {
            announcementDao.observeAllAnnouncements()
        } else {
            announcementDao.observeAnnouncementsBySubject(subjectCode.trim().uppercase())
        }
        return combine(
            announcementsFlow,
            announcementDao.observeAllComments()
        ) { announcements, comments ->
            val commentsByAnnouncementId = comments
                .map { it.toDomain() }
                .groupBy { it.announcementId }
            announcements
                .map { it.toDomain() }
                .sortedWith(
                    compareByDescending<Announcement> { it.isPinned }
                        .thenByDescending { it.createdAt }
                )
                .map { announcement ->
                    AnnouncementThread(
                        announcement = announcement,
                        comments = commentsByAnnouncementId[announcement.id].orEmpty()
                    )
                }
        }.onStart { seedSynchronizer.ensureReady() }
    }

    override suspend fun createAnnouncement(
        subjectCode: String,
        title: String,
        body: String,
        priority: AnnouncementPriority,
        isPinned: Boolean,
        allowStudentComments: Boolean,
        attachmentName: String?,
        attachmentUri: String?,
        authorName: String
    ): Result<Announcement> {
        seedSynchronizer.ensureReady()
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanTitle.isBlank() || cleanBody.isBlank()) {
            return Result.failure(IllegalArgumentException("Title and message cannot be empty."))
        }
        val cleanSubject = subjectCode.trim().uppercase().ifBlank { "ALL" }
        val entity = AnnouncementEntity(
            id = "ann-${UUID.randomUUID()}",
            subjectCode = cleanSubject,
            title = cleanTitle,
            body = cleanBody,
            priority = priority.name,
            isPinned = isPinned,
            allowStudentComments = allowStudentComments,
            attachmentName = attachmentName?.takeIf { it.isNotBlank() },
            attachmentUri = attachmentUri?.takeIf { it.isNotBlank() },
            authorName = authorName.trim().ifBlank { "Faculty" },
            createdAt = System.currentTimeMillis(),
            isReadByStudent = false
        )
        announcementDao.insertAnnouncement(entity)
        supabaseSyncRepository?.pushAnnouncement(entity)
        return Result.success(entity.toDomain())
    }

    override suspend fun updateAnnouncement(announcement: Announcement): Result<Announcement> {
        seedSynchronizer.ensureReady()
        val cleanTitle = announcement.title.trim()
        val cleanBody = announcement.body.trim()
        if (cleanTitle.isBlank() || cleanBody.isBlank()) {
            return Result.failure(IllegalArgumentException("Title and message cannot be empty."))
        }
        val entity = announcement.copy(
            subjectCode = announcement.subjectCode.trim().uppercase().ifBlank { "ALL" },
            title = cleanTitle,
            body = cleanBody
        ).toEntity()
        announcementDao.insertAnnouncement(entity)
        supabaseSyncRepository?.pushAnnouncement(entity)
        return Result.success(entity.toDomain())
    }

    override suspend fun deleteAnnouncement(announcementId: String): Result<Unit> {
        announcementDao.deleteAnnouncementById(announcementId)
        supabaseSyncRepository?.deleteRemoteAnnouncement(announcementId)
        return Result.success(Unit)
    }

    override suspend fun markAsRead(announcementId: String) {
        announcementDao.markAsRead(announcementId)
    }

    override suspend fun markAllAsRead() {
        announcementDao.markAllAsRead()
    }

    override suspend fun addComment(
        announcementId: String,
        authorName: String,
        authorRole: UserRole,
        commentText: String
    ): Result<Unit> {
        val cleanText = commentText.trim()
        if (cleanText.isBlank()) {
            return Result.failure(IllegalArgumentException("Reply cannot be empty."))
        }
        val announcement = announcementDao.getAnnouncementById(announcementId)
            ?: return Result.failure(IllegalStateException("Announcement not found."))
        if (authorRole == UserRole.STUDENT && !announcement.allowStudentComments) {
            return Result.failure(IllegalStateException("One-way faculty announcement — replies are disabled."))
        }
        val entity = AnnouncementCommentEntity(
            id = "ann-cmt-${UUID.randomUUID()}",
            announcementId = announcementId,
            authorName = authorName.trim().ifBlank { authorRole.name },
            authorId = sessionPreferences.currentUserIdFlow.first(),
            authorRole = authorRole.name,
            commentText = cleanText,
            createdAt = System.currentTimeMillis()
        )
        announcementDao.insertComment(entity)
        supabaseSyncRepository.pushAnnouncementComment(entity)
        return Result.success(Unit)
    }

    private companion object EmptyPrefs : SessionPreferences {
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
