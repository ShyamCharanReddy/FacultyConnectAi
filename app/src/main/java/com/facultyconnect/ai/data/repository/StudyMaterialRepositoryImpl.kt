package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.StudyMaterialDao
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.data.local.entity.toEntity
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.StudyMaterial
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.StudyMaterialRepository
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.util.MaterialExportHelper
import com.facultyconnect.ai.util.runSuspendCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StudyMaterialRepositoryImpl @Inject constructor(
    private val studyMaterialDao: StudyMaterialDao,
    private val lectureRepository: LectureRepository,
    private val databaseSeeder: DatabaseSeeder,
    private val supabaseSyncRepository: SupabaseSyncRepository
) : StudyMaterialRepository {

    constructor(
        studyMaterialDao: StudyMaterialDao,
        lectureRepository: LectureRepository,
        databaseSeeder: DatabaseSeeder
    ) : this(studyMaterialDao, lectureRepository, databaseSeeder, NoOpSupabaseSyncRepository)

    override fun observeAllMaterials(): Flow<List<StudyMaterial>> {
        return studyMaterialDao.observeAllMaterials().map { list -> list.map { it.toDomain() } }
    }

    override fun observeMaterialsBySubject(subjectCode: String): Flow<List<StudyMaterial>> {
        return studyMaterialDao.observeMaterialsBySubject(subjectCode)
            .map { list -> list.map { it.toDomain() } }
    }

    override fun observeMaterialsBySubjectAndFolder(
        subjectCode: String,
        folderCategory: FolderCategory
    ): Flow<List<StudyMaterial>> {
        return studyMaterialDao.observeMaterialsBySubjectAndFolder(subjectCode, folderCategory.name)
            .map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getMaterialsBySubject(subjectCode: String): List<StudyMaterial> {
        databaseSeeder.ensureSeeded()
        return studyMaterialDao.getMaterialsBySubject(subjectCode).map { it.toDomain() }
    }

    override suspend fun getMaterialsBySubjectAndFolder(
        subjectCode: String,
        folderCategory: FolderCategory
    ): List<StudyMaterial> {
        databaseSeeder.ensureSeeded()
        return studyMaterialDao.getMaterialsBySubjectAndFolder(subjectCode, folderCategory.name)
            .map { it.toDomain() }
    }

    override suspend fun getMaterialById(id: String): StudyMaterial? {
        databaseSeeder.ensureSeeded()
        return studyMaterialDao.getMaterialById(id)?.toDomain()
    }

    override suspend fun uploadMaterial(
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
    ): Result<StudyMaterial> = runSuspendCatching {
        databaseSeeder.ensureSeeded()

        val cleanCode = subjectCode.trim().uppercase()
        val cleanSubjectName = subjectName.trim().ifBlank { cleanCode }
        val cleanTitle = title.trim()
        val cleanContent = contentBody.trim()

        require(cleanCode.isNotBlank()) { "Subject code is required." }
        require(cleanTitle.isNotBlank()) { "Material title is required." }
        require(cleanContent.isNotBlank() || !localUri.isNullOrBlank()) {
            "Provide lecture notes text or select a file."
        }

        val resolvedExtension = fileExtension.trim().uppercase().ifBlank {
            MaterialExportHelper.inferExtension(fileName, mimeType)
        }
        val resolvedFileName = fileName.trim().ifBlank {
            val base = cleanTitle.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
            "$base.${resolvedExtension.lowercase()}"
        }
        val resolvedMime = mimeType.ifBlank { MaterialExportHelper.inferMimeType(resolvedFileName) }
        val effectiveTextForRag = cleanContent.ifBlank {
            "$cleanTitle ($resolvedFileName) uploaded to ${folderCategory.displayName} for $cleanCode."
        }
        val resolvedSizeLabel = fileSizeLabel.ifBlank {
            MaterialExportHelper.formatByteSize(effectiveTextForRag.toByteArray().size.toLong())
        }

        val material = StudyMaterial(
            id = "mat-${UUID.randomUUID()}",
            subjectCode = cleanCode,
            subjectName = cleanSubjectName,
            folderCategory = folderCategory,
            title = cleanTitle,
            fileName = resolvedFileName,
            fileExtension = resolvedExtension,
            mimeType = resolvedMime,
            contentBody = effectiveTextForRag,
            localUri = localUri,
            fileSizeLabel = resolvedSizeLabel,
            uploadedBy = uploadedBy.ifBlank { "Faculty" },
            updatedAt = System.currentTimeMillis(),
            isDownloaded = false
        )

        val entity = material.toEntity()
        studyMaterialDao.insertMaterial(entity)

        // Automatically chunk, embed, and persist into LectureChunkEntity tagged with materialId.
        lectureRepository.ingestLectureNotes(
            courseCode = cleanCode,
            lectureTitle = "${folderCategory.displayName} • $resolvedFileName",
            rawNotes = effectiveTextForRag,
            materialId = material.id
        )
        supabaseSyncRepository.pushStudyMaterial(entity)

        material
    }

    override suspend fun updateMaterial(
        materialId: String,
        folderCategory: FolderCategory,
        title: String,
        fileName: String,
        fileExtension: String,
        mimeType: String,
        contentBody: String,
        localUri: String?,
        fileSizeLabel: String
    ): Result<StudyMaterial> = runSuspendCatching {
        databaseSeeder.ensureSeeded()
        val existing = studyMaterialDao.getMaterialById(materialId)?.toDomain()
            ?: throw IllegalArgumentException("Study material not found.")

        val cleanTitle = title.trim().ifBlank { existing.title }
        val resolvedExtension = fileExtension.trim().uppercase().ifBlank { existing.fileExtension }
        val resolvedFileName = fileName.trim().ifBlank { existing.fileName }
        val resolvedMime = mimeType.ifBlank { MaterialExportHelper.inferMimeType(resolvedFileName) }
        val effectiveBody = contentBody.trim().ifBlank { existing.contentBody }
        val updated = existing.copy(
            folderCategory = folderCategory,
            title = cleanTitle,
            fileName = resolvedFileName,
            fileExtension = resolvedExtension,
            mimeType = resolvedMime,
            contentBody = effectiveBody,
            localUri = localUri ?: existing.localUri,
            fileSizeLabel = fileSizeLabel.ifBlank { existing.fileSizeLabel },
            updatedAt = System.currentTimeMillis()
        )

        val updatedEntity = updated.toEntity()
        studyMaterialDao.updateMaterial(updatedEntity)

        // Re-sync associated RAG vectors for this material cleanly.
        lectureRepository.deleteChunksByMaterialId(materialId)
        lectureRepository.ingestLectureNotes(
            courseCode = updated.subjectCode,
            lectureTitle = "${folderCategory.displayName} • ${updated.fileName}",
            rawNotes = updated.contentBody,
            materialId = updated.id
        )
        supabaseSyncRepository.pushStudyMaterial(updatedEntity)

        updated
    }

    override suspend fun deleteMaterial(materialId: String): Result<Unit> = runSuspendCatching {
        databaseSeeder.ensureSeeded()
        val existing = studyMaterialDao.getMaterialById(materialId)
        studyMaterialDao.deleteMaterialById(materialId)
        lectureRepository.deleteChunksByMaterialId(materialId)
        supabaseSyncRepository.deleteRemoteStudyMaterial(materialId, existing?.fileName)
    }

    override suspend fun markDownloaded(materialId: String) {
        studyMaterialDao.updateDownloadedState(materialId, downloaded = true)
    }

    override suspend fun downloadRemoteMaterialBytes(material: StudyMaterial): ByteArray? {
        return supabaseSyncRepository.downloadRemoteMaterialBytes(material)
    }

    override suspend fun ensureSeeded() {
        databaseSeeder.ensureSeeded()
    }
}
