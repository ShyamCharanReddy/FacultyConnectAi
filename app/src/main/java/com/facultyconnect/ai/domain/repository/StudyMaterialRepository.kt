package com.facultyconnect.ai.domain.repository

import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import kotlinx.coroutines.flow.Flow

interface StudyMaterialRepository {
    fun observeAllMaterials(): Flow<List<StudyMaterial>>
    fun observeMaterialsBySubject(subjectCode: String): Flow<List<StudyMaterial>>
    fun observeMaterialsBySubjectAndFolder(
        subjectCode: String,
        folderCategory: FolderCategory
    ): Flow<List<StudyMaterial>>
    suspend fun getMaterialsBySubject(subjectCode: String): List<StudyMaterial>
    suspend fun getMaterialsBySubjectAndFolder(
        subjectCode: String,
        folderCategory: FolderCategory
    ): List<StudyMaterial>
    suspend fun getMaterialById(id: String): StudyMaterial?
    suspend fun uploadMaterial(
        subjectCode: String,
        subjectName: String,
        folderCategory: FolderCategory,
        title: String,
        fileName: String,
        fileExtension: String,
        mimeType: String,
        contentBody: String,
        localUri: String?,
        fileSizeLabel: String,
        uploadedBy: String
    ): Result<StudyMaterial>
    suspend fun updateMaterial(
        materialId: String,
        folderCategory: FolderCategory,
        title: String,
        fileName: String,
        fileExtension: String,
        mimeType: String,
        contentBody: String,
        localUri: String?,
        fileSizeLabel: String
    ): Result<StudyMaterial>
    suspend fun deleteMaterial(materialId: String): Result<Unit>
    suspend fun markDownloaded(materialId: String)
    suspend fun downloadRemoteMaterialBytes(material: StudyMaterial): ByteArray? = null
    suspend fun ensureSeeded()
}
