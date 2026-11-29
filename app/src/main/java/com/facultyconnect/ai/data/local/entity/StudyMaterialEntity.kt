package com.facultyconnect.ai.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial

@Entity(tableName = "study_materials")
data class StudyMaterialEntity(
    @PrimaryKey val id: String,
    val subjectCode: String,
    val subjectName: String,
    val folderCategory: String, // "UNIT_1" .. "UNIT_5", "MISCELLANEOUS"
    val title: String,
    val fileName: String,
    val fileExtension: String, // "PPTX", "PDF", "DOCX", "TXT"
    val mimeType: String,
    val contentBody: String,
    val localUri: String? = null,
    val fileSizeLabel: String,
    val uploadedBy: String,
    val updatedAt: Long,
    val isDownloaded: Boolean = false
)

fun StudyMaterialEntity.toDomain(): StudyMaterial = StudyMaterial(
    id = id,
    subjectCode = subjectCode,
    subjectName = subjectName,
    folderCategory = FolderCategory.fromStorageKey(folderCategory),
    title = title,
    fileName = fileName,
    fileExtension = fileExtension,
    mimeType = mimeType,
    contentBody = contentBody,
    localUri = localUri,
    fileSizeLabel = fileSizeLabel,
    uploadedBy = uploadedBy,
    updatedAt = updatedAt,
    isDownloaded = isDownloaded
)

fun StudyMaterial.toEntity(): StudyMaterialEntity = StudyMaterialEntity(
    id = id,
    subjectCode = subjectCode,
    subjectName = subjectName,
    folderCategory = folderCategory.name,
    title = title,
    fileName = fileName,
    fileExtension = fileExtension,
    mimeType = mimeType,
    contentBody = contentBody,
    localUri = localUri,
    fileSizeLabel = fileSizeLabel,
    uploadedBy = uploadedBy,
    updatedAt = updatedAt,
    isDownloaded = isDownloaded
)
