package com.facultyconnect.ai.data.remote.dto

import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.domain.model.QuestionStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseSubjectDto(
    val code: String,
    val name: String,
    val description: String = "",
    @SerialName("created_by") val createdBy: String,
    @SerialName("created_at") val createdAt: Long
)

@Serializable
data class SupabaseStudyMaterialDto(
    val id: String,
    @SerialName("subject_code") val subjectCode: String,
    @SerialName("subject_name") val subjectName: String,
    @SerialName("folder_category") val folderCategory: String,
    val title: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("file_extension") val fileExtension: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("content_body") val contentBody: String,
    @SerialName("local_uri") val localUri: String? = null,
    @SerialName("storage_url") val storageUrl: String? = null,
    @SerialName("file_size_label") val fileSizeLabel: String = "1 KB",
    @SerialName("uploaded_by") val uploadedBy: String,
    @SerialName("updated_at") val updatedAt: Long
)

@Serializable
data class SupabaseQuestionDto(
    val id: String,
    @SerialName("course_code") val courseCode: String,
    val title: String,
    val body: String,
    @SerialName("author_name") val authorName: String,
    @SerialName("author_id") val authorId: String? = null,
    @SerialName("created_at") val createdAt: Long,
    val status: String,
    val embedding: List<Float> = emptyList()
)

@Serializable
data class SupabaseAnswerDto(
    val id: String,
    @SerialName("question_id") val questionId: String,
    @SerialName("author_name") val authorName: String,
    @SerialName("author_id") val authorId: String? = null,
    val content: String,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("is_ai_draft") val isAiDraft: Boolean = false,
    @SerialName("is_approved") val isApproved: Boolean = false,
    @SerialName("cited_sources") val citedSources: List<String> = emptyList()
)

@Serializable
data class SupabaseFolderCommentDto(
    val id: String,
    @SerialName("subject_code") val subjectCode: String,
    @SerialName("folder_category") val folderCategory: String,
    @SerialName("author_name") val authorName: String,
    @SerialName("author_id") val authorId: String? = null,
    @SerialName("author_role") val authorRole: String,
    @SerialName("message_text") val messageText: String,
    @SerialName("image_uri") val imageUri: String? = null,
    @SerialName("created_at") val createdAt: Long
)

@Serializable
data class SupabaseAnnouncementDto(
    val id: String,
    @SerialName("subject_code") val subjectCode: String,
    val title: String,
    val body: String,
    val priority: String,
    @SerialName("is_pinned") val isPinned: Boolean = false,
    @SerialName("allow_student_comments") val allowStudentComments: Boolean = true,
    @SerialName("attachment_name") val attachmentName: String? = null,
    @SerialName("attachment_uri") val attachmentUri: String? = null,
    @SerialName("author_name") val authorName: String,
    @SerialName("created_at") val createdAt: Long
)

@Serializable
data class SupabaseAnnouncementCommentDto(
    val id: String,
    @SerialName("announcement_id") val announcementId: String,
    @SerialName("author_name") val authorName: String,
    @SerialName("author_id") val authorId: String? = null,
    @SerialName("author_role") val authorRole: String,
    @SerialName("comment_text") val commentText: String,
    @SerialName("created_at") val createdAt: Long
)

@Serializable
data class SupabaseStudentQueryLogDto(
    val id: String,
    @SerialName("subject_code") val subjectCode: String,
    @SerialName("student_name") val studentName: String,
    @SerialName("author_id") val authorId: String? = null,
    @SerialName("query_text") val queryText: String,
    @SerialName("matched_lecture_title") val matchedLectureTitle: String? = null,
    @SerialName("similarity_score") val similarityScore: Float = 0f,
    @SerialName("is_question_submission") val isQuestionSubmission: Boolean = false,
    val timestamp: Long
)

fun SubjectEntity.toSupabaseDto(): SupabaseSubjectDto = SupabaseSubjectDto(
    code = code,
    name = name,
    description = description,
    createdBy = createdBy,
    createdAt = createdAt
)

fun SupabaseSubjectDto.toEntity(): SubjectEntity = SubjectEntity(
    code = code,
    name = name,
    description = description,
    createdBy = createdBy,
    createdAt = createdAt
)

fun StudyMaterialEntity.toSupabaseDto(storageUrl: String? = null): SupabaseStudyMaterialDto =
    SupabaseStudyMaterialDto(
        id = id,
        subjectCode = subjectCode,
        subjectName = subjectName,
        folderCategory = folderCategory,
        title = title,
        fileName = fileName,
        fileExtension = fileExtension,
        mimeType = mimeType,
        contentBody = contentBody,
        localUri = localUri,
        storageUrl = storageUrl,
        fileSizeLabel = fileSizeLabel,
        uploadedBy = uploadedBy,
        updatedAt = updatedAt
    )

fun SupabaseStudyMaterialDto.toEntity(existingLocalUri: String? = null): StudyMaterialEntity = StudyMaterialEntity(
    id = id,
    subjectCode = subjectCode,
    subjectName = subjectName,
    folderCategory = folderCategory,
    title = title,
    fileName = fileName,
    fileExtension = fileExtension,
    mimeType = mimeType,
    contentBody = contentBody,
    localUri = existingLocalUri?.takeIf { it.startsWith("content://") } ?: storageUrl ?: localUri,
    fileSizeLabel = fileSizeLabel,
    uploadedBy = uploadedBy,
    updatedAt = updatedAt,
    isDownloaded = false
)

fun QuestionEntity.toSupabaseDto(fallbackAuthorId: String? = null): SupabaseQuestionDto = SupabaseQuestionDto(
    id = id,
    courseCode = courseCode,
    title = title,
    body = body,
    authorName = authorName,
    authorId = authorId ?: fallbackAuthorId,
    createdAt = createdAt,
    status = status.name,
    embedding = embedding
)

fun SupabaseQuestionDto.toEntity(): QuestionEntity = QuestionEntity(
    id = id,
    courseCode = courseCode,
    title = title,
    body = body,
    authorName = authorName,
    authorId = authorId,
    createdAt = createdAt,
    status = QuestionStatus.entries.firstOrNull { it.name == status } ?: QuestionStatus.PENDING_REVIEW,
    embedding = embedding
)

fun AnswerEntity.toSupabaseDto(fallbackAuthorId: String? = null): SupabaseAnswerDto = SupabaseAnswerDto(
    id = id,
    questionId = questionId,
    authorName = authorName,
    authorId = authorId ?: fallbackAuthorId,
    content = content,
    createdAt = createdAt,
    isAiDraft = isAiDraft,
    isApproved = isApproved,
    citedSources = citedSources
)

fun SupabaseAnswerDto.toEntity(): AnswerEntity = AnswerEntity(
    id = id,
    questionId = questionId,
    authorName = authorName,
    authorId = authorId,
    content = content,
    createdAt = createdAt,
    isAiDraft = isAiDraft,
    isApproved = isApproved,
    citedSources = citedSources
)

fun FolderCommentEntity.toSupabaseDto(fallbackAuthorId: String? = null): SupabaseFolderCommentDto = SupabaseFolderCommentDto(
    id = id,
    subjectCode = subjectCode,
    folderCategory = folderCategory,
    authorName = authorName,
    authorId = authorId ?: fallbackAuthorId,
    authorRole = authorRole,
    messageText = messageText,
    imageUri = imageUri,
    createdAt = createdAt
)

fun SupabaseFolderCommentDto.toEntity(): FolderCommentEntity = FolderCommentEntity(
    id = id,
    subjectCode = subjectCode,
    folderCategory = folderCategory,
    authorName = authorName,
    authorId = authorId,
    authorRole = authorRole,
    messageText = messageText,
    imageUri = imageUri,
    createdAt = createdAt
)

fun AnnouncementEntity.toSupabaseDto(): SupabaseAnnouncementDto = SupabaseAnnouncementDto(
    id = id,
    subjectCode = subjectCode,
    title = title,
    body = body,
    priority = priority,
    isPinned = isPinned,
    allowStudentComments = allowStudentComments,
    attachmentName = attachmentName,
    attachmentUri = attachmentUri,
    authorName = authorName,
    createdAt = createdAt
)

fun SupabaseAnnouncementDto.toEntity(existingIsRead: Boolean = false): AnnouncementEntity =
    AnnouncementEntity(
        id = id,
        subjectCode = subjectCode,
        title = title,
        body = body,
        priority = priority,
        isPinned = isPinned,
        allowStudentComments = allowStudentComments,
        attachmentName = attachmentName,
        attachmentUri = attachmentUri,
        authorName = authorName,
        createdAt = createdAt,
        isReadByStudent = existingIsRead
    )

fun AnnouncementCommentEntity.toSupabaseDto(fallbackAuthorId: String? = null): SupabaseAnnouncementCommentDto =
    SupabaseAnnouncementCommentDto(
        id = id,
        announcementId = announcementId,
        authorName = authorName,
        authorId = authorId ?: fallbackAuthorId,
        authorRole = authorRole,
        commentText = commentText,
        createdAt = createdAt
    )

fun SupabaseAnnouncementCommentDto.toEntity(): AnnouncementCommentEntity =
    AnnouncementCommentEntity(
        id = id,
        announcementId = announcementId,
        authorName = authorName,
        authorId = authorId,
        authorRole = authorRole,
        commentText = commentText,
        createdAt = createdAt
    )

fun StudentQueryLogEntity.toSupabaseDto(fallbackAuthorId: String? = null): SupabaseStudentQueryLogDto =
    SupabaseStudentQueryLogDto(
        id = id,
        subjectCode = subjectCode,
        studentName = studentName,
        authorId = authorId ?: fallbackAuthorId,
        queryText = queryText,
        matchedLectureTitle = matchedLectureTitle,
        similarityScore = similarityScore,
        isQuestionSubmission = isQuestionSubmission,
        timestamp = timestamp
    )

fun SupabaseStudentQueryLogDto.toEntity(): StudentQueryLogEntity =
    StudentQueryLogEntity(
        id = id,
        subjectCode = subjectCode,
        studentName = studentName,
        authorId = authorId,
        queryText = queryText,
        matchedLectureTitle = matchedLectureTitle,
        similarityScore = similarityScore,
        isQuestionSubmission = isQuestionSubmission,
        timestamp = timestamp
    )
