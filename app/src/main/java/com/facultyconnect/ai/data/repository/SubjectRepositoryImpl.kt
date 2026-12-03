package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.dao.LectureChunkDao
import com.facultyconnect.ai.data.local.dao.StudyMaterialDao
import com.facultyconnect.ai.data.local.dao.SubjectDao
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.data.local.entity.toDomain
import com.facultyconnect.ai.domain.model.Subject
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.util.runSuspendCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SubjectRepositoryImpl @Inject constructor(
    private val subjectDao: SubjectDao,
    private val studyMaterialDao: StudyMaterialDao,
    private val folderCommentDao: FolderCommentDao,
    private val lectureChunkDao: LectureChunkDao,
    private val databaseSeeder: DatabaseSeeder,
    private val supabaseSyncRepository: SupabaseSyncRepository
) : SubjectRepository {

    constructor(
        subjectDao: SubjectDao,
        studyMaterialDao: StudyMaterialDao,
        folderCommentDao: FolderCommentDao,
        lectureChunkDao: LectureChunkDao,
        databaseSeeder: DatabaseSeeder
    ) : this(
        subjectDao = subjectDao,
        studyMaterialDao = studyMaterialDao,
        folderCommentDao = folderCommentDao,
        lectureChunkDao = lectureChunkDao,
        databaseSeeder = databaseSeeder,
        supabaseSyncRepository = NoOpSupabaseSyncRepository
    )

    override fun observeAllSubjects(): Flow<List<Subject>> {
        return subjectDao.observeAllSubjects().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getAllSubjects(): List<Subject> {
        databaseSeeder.ensureSeeded()
        return subjectDao.getAllSubjects().map { it.toDomain() }
    }

    override suspend fun createSubject(
        code: String,
        name: String,
        description: String,
        createdBy: String
    ): Result<Subject> = runSuspendCatching {
        databaseSeeder.ensureSeeded()
        val cleanCode = code.trim().uppercase()
        val cleanName = name.trim().ifBlank { cleanCode }
        require(cleanCode.isNotBlank()) { "Subject code cannot be empty." }

        val entity = SubjectEntity(
            code = cleanCode,
            name = cleanName,
            description = description.trim(),
            createdBy = createdBy.ifBlank { "Faculty" },
            createdAt = System.currentTimeMillis()
        )
        subjectDao.insertSubject(entity)
        supabaseSyncRepository.pushSubject(entity)
        entity.toDomain()
    }

    override suspend fun deleteSubject(code: String): Result<Unit> = runSuspendCatching {
        databaseSeeder.ensureSeeded()
        val cleanCode = code.trim().uppercase()
        subjectDao.deleteSubjectByCode(cleanCode)
        studyMaterialDao.deleteMaterialsBySubject(cleanCode)
        folderCommentDao.deleteCommentsBySubject(cleanCode)
        lectureChunkDao.deleteChunksByCourse(cleanCode)
        supabaseSyncRepository.deleteRemoteSubject(cleanCode)
    }

    override suspend fun ensureSeeded() {
        databaseSeeder.ensureSeeded()
    }
}
