package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.SyncStatus
import kotlinx.coroutines.flow.StateFlow

interface SupabaseSyncRepository {
    val isConfigured: Boolean
    val syncStatus: StateFlow<SyncStatus>

    suspend fun syncNow(): Result<Unit>

    suspend fun pushSubject(subject: SubjectEntity)
    suspend fun deleteRemoteSubject(code: String)

    suspend fun pushStudyMaterial(material: StudyMaterialEntity)
    suspend fun deleteRemoteStudyMaterial(id: String)
    suspend fun deleteRemoteStudyMaterial(id: String, fileName: String?) = deleteRemoteStudyMaterial(id)
    suspend fun downloadRemoteMaterialBytes(material: StudyMaterial): ByteArray? = null

    suspend fun pushQuestion(question: QuestionEntity)
    suspend fun deleteRemoteQuestion(id: String) = Unit
    suspend fun pushAnswer(answer: AnswerEntity)

    suspend fun pushFolderComment(comment: FolderCommentEntity)
    suspend fun deleteRemoteFolderComment(id: String) = Unit

    suspend fun pushAnnouncement(announcement: AnnouncementEntity)
    suspend fun deleteRemoteAnnouncement(id: String)
    suspend fun pushAnnouncementComment(comment: AnnouncementCommentEntity)
    suspend fun pushQueryLog(log: StudentQueryLogEntity) = Unit

    suspend fun pushPublicUserProfile(
        id: String,
        fullName: String,
        email: String,
        role: String,
        departmentOrCourse: String,
        createdAt: Long,
        bearerToken: String? = null
    )
}
