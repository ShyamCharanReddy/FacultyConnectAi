package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.model.SyncState
import com.facultyconnect.ai.domain.model.SyncStatus
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object NoOpSupabaseSyncRepository : SupabaseSyncRepository {
    override val isConfigured: Boolean = false
    override val syncStatus: StateFlow<SyncStatus> = MutableStateFlow(
        SyncStatus(state = SyncState.LOCAL_OFFLINE, detail = "Offline Room cache active")
    )

    override suspend fun syncNow(): Result<Unit> = Result.success(Unit)
    override suspend fun pushSubject(subject: SubjectEntity) = Unit
    override suspend fun deleteRemoteSubject(code: String) = Unit
    override suspend fun pushStudyMaterial(material: StudyMaterialEntity) = Unit
    override suspend fun deleteRemoteStudyMaterial(id: String) = Unit
    override suspend fun deleteRemoteStudyMaterial(id: String, fileName: String?) = Unit
    override suspend fun downloadRemoteMaterialBytes(material: StudyMaterial): ByteArray? = null
    override suspend fun pushQuestion(question: QuestionEntity) = Unit
    override suspend fun deleteRemoteQuestion(id: String) = Unit
    override suspend fun pushAnswer(answer: AnswerEntity) = Unit
    override suspend fun pushFolderComment(comment: FolderCommentEntity) = Unit
    override suspend fun deleteRemoteFolderComment(id: String) = Unit
    override suspend fun pushAnnouncement(announcement: AnnouncementEntity) = Unit
    override suspend fun deleteRemoteAnnouncement(id: String) = Unit
    override suspend fun pushAnnouncementComment(comment: AnnouncementCommentEntity) = Unit
    override suspend fun pushQueryLog(log: StudentQueryLogEntity) = Unit
    override suspend fun pushPublicUserProfile(
        id: String,
        fullName: String,
        email: String,
        role: String,
        departmentOrCourse: String,
        createdAt: Long,
        bearerToken: String?
    ) = Unit
}
