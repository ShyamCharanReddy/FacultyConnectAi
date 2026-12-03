package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.dao.AnnouncementDao
import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.domain.model.AnnouncementPriority
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementsRepositoryImplTest {

    private val noOpSynchronizer = object : SeedSynchronizer {
        override suspend fun ensureReady() = Unit
    }

    @Test
    fun `pinned announcements sort above newer unpinned announcements`() = runTest {
        val dao = FakeAnnouncementDao()
        val repo = AnnouncementsRepositoryImpl(dao, noOpSynchronizer)

        val normal = repo.createAnnouncement(
            subjectCode = "CS101",
            title = "Regular Lecture Update",
            body = "Slides uploaded.",
            priority = AnnouncementPriority.GENERAL,
            isPinned = false,
            allowStudentComments = true,
            attachmentName = null,
            attachmentUri = null,
            authorName = "Prof. Sharma"
        ).getOrThrow()

        val pinned = repo.createAnnouncement(
            subjectCode = "CS101",
            title = "Pinned Exam Room",
            body = "Hall LH-204.",
            priority = AnnouncementPriority.URGENT,
            isPinned = true,
            allowStudentComments = false,
            attachmentName = null,
            attachmentUri = null,
            authorName = "Prof. Sharma"
        ).getOrThrow()

        val threads = repo.observeAnnouncementThreads("CS101").first()
        assertEquals(2, threads.size)
        assertEquals(pinned.id, threads.first().announcement.id)
        assertEquals(normal.id, threads.last().announcement.id)
    }

    @Test
    fun `one-way announcement rejects student comments while interactive announcement accepts them`() = runTest {
        val dao = FakeAnnouncementDao()
        val repo = AnnouncementsRepositoryImpl(dao, noOpSynchronizer)

        val oneWay = repo.createAnnouncement(
            subjectCode = "ALL",
            title = "Campus Holiday",
            body = "No classes tomorrow.",
            priority = AnnouncementPriority.GENERAL,
            isPinned = false,
            allowStudentComments = false,
            attachmentName = null,
            attachmentUri = null,
            authorName = "Prof. Sharma"
        ).getOrThrow()

        val interactive = repo.createAnnouncement(
            subjectCode = "CSE226",
            title = "Lab Submission Thread",
            body = "Ask questions below.",
            priority = AnnouncementPriority.ASSIGNMENT,
            isPinned = false,
            allowStudentComments = true,
            attachmentName = null,
            attachmentUri = null,
            authorName = "Prof. Sharma"
        ).getOrThrow()

        val rejected = repo.addComment(oneWay.id, "Aarav", UserRole.STUDENT, "Is lab open?")
        assertTrue(rejected.isFailure)

        val accepted = repo.addComment(interactive.id, "Aarav", UserRole.STUDENT, "Can we submit PDF?")
        assertTrue(accepted.isSuccess)

        val threads = repo.observeAnnouncementThreads("CSE226").first()
        val interactiveThread = threads.first { it.announcement.id == interactive.id }
        assertEquals(1, interactiveThread.comments.size)
        assertEquals("Can we submit PDF?", interactiveThread.comments.first().commentText)
    }

    @Test
    fun `markAllAsRead resets unread badge count to zero`() = runTest {
        val dao = FakeAnnouncementDao()
        val repo = AnnouncementsRepositoryImpl(dao, noOpSynchronizer)

        repo.createAnnouncement(
            subjectCode = "CS101",
            title = "Notice 1",
            body = "Body 1",
            priority = AnnouncementPriority.GENERAL,
            isPinned = false,
            allowStudentComments = true,
            attachmentName = null,
            attachmentUri = null,
            authorName = "Prof. Sharma"
        )
        repo.createAnnouncement(
            subjectCode = "AI301",
            title = "Notice 2",
            body = "Body 2",
            priority = AnnouncementPriority.URGENT,
            isPinned = true,
            allowStudentComments = false,
            attachmentName = null,
            attachmentUri = null,
            authorName = "Prof. Sharma"
        )

        assertEquals(2, repo.observeUnreadCount().first())
        repo.markAllAsRead()
        assertEquals(0, repo.observeUnreadCount().first())
    }

    private class FakeAnnouncementDao : AnnouncementDao {
        private val announcements = MutableStateFlow<List<AnnouncementEntity>>(emptyList())
        private val comments = MutableStateFlow<List<AnnouncementCommentEntity>>(emptyList())

        override suspend fun countAnnouncements(): Int = announcements.value.size

        override fun observeUnreadCount(): Flow<Int> =
            announcements.map { list -> list.count { !it.isReadByStudent } }

        override fun observeAllAnnouncements(): Flow<List<AnnouncementEntity>> = announcements

        override fun observeAnnouncementsBySubject(subjectCode: String): Flow<List<AnnouncementEntity>> =
            announcements.map { list ->
                list.filter { it.subjectCode == "ALL" || it.subjectCode == subjectCode }
            }

        override suspend fun getAnnouncementById(id: String): AnnouncementEntity? =
            announcements.value.firstOrNull { it.id == id }

        override suspend fun getAllAnnouncements(): List<AnnouncementEntity> = announcements.value

        override suspend fun insertAnnouncement(announcement: AnnouncementEntity) {
            announcements.value = announcements.value.filterNot { it.id == announcement.id } + announcement
        }

        override suspend fun insertAnnouncements(announcements: List<AnnouncementEntity>) {
            announcements.forEach { insertAnnouncement(it) }
        }

        override suspend fun deleteAnnouncementById(announcementId: String) {
            announcements.value = announcements.value.filterNot { it.id == announcementId }
            comments.value = comments.value.filterNot { it.announcementId == announcementId }
        }

        override suspend fun markAsRead(announcementId: String) {
            announcements.value = announcements.value.map {
                if (it.id == announcementId) it.copy(isReadByStudent = true) else it
            }
        }

        override suspend fun markAllAsRead() {
            announcements.value = announcements.value.map { it.copy(isReadByStudent = true) }
        }

        override fun observeAllComments(): Flow<List<AnnouncementCommentEntity>> = comments

        override suspend fun getCommentsForAnnouncement(announcementId: String): List<AnnouncementCommentEntity> =
            comments.value.filter { it.announcementId == announcementId }

        override suspend fun getAllComments(): List<AnnouncementCommentEntity> = comments.value

        override suspend fun insertComment(comment: AnnouncementCommentEntity) {
            comments.value = comments.value.filterNot { it.id == comment.id } + comment
        }

        override suspend fun insertComments(comments: List<AnnouncementCommentEntity>) {
            comments.forEach { insertComment(it) }
        }

        override suspend fun deleteCommentById(commentId: String) {
            comments.value = comments.value.filterNot { it.id == commentId }
        }
    }
}
