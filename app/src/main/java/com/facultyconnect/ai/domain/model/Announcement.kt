package com.facultyconnect.ai.domain.model

enum class AnnouncementPriority(val displayLabel: String) {
    URGENT("Urgent"),
    ASSIGNMENT("Assignment"),
    GENERAL("General");

    companion object {
        fun fromStorageKey(value: String): AnnouncementPriority =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: GENERAL
    }
}

data class Announcement(
    val id: String,
    val subjectCode: String, // "ALL" or specific course code like "CS101"
    val title: String,
    val body: String,
    val priority: AnnouncementPriority,
    val isPinned: Boolean,
    val allowStudentComments: Boolean,
    val attachmentName: String? = null,
    val attachmentUri: String? = null,
    val authorName: String,
    val createdAt: Long,
    val isReadByStudent: Boolean = false
)

data class AnnouncementComment(
    val id: String,
    val announcementId: String,
    val authorName: String,
    val authorRole: UserRole,
    val commentText: String,
    val createdAt: Long
)

data class AnnouncementThread(
    val announcement: Announcement,
    val comments: List<AnnouncementComment> = emptyList()
)
