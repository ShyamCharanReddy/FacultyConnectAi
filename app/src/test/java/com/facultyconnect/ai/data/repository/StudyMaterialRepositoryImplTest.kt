package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.local.DatabaseSeeder
import com.facultyconnect.ai.data.local.dao.AnnouncementDao
import com.facultyconnect.ai.data.local.dao.AnswerDao
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.dao.LectureChunkDao
import com.facultyconnect.ai.data.local.dao.QuestionDao
import com.facultyconnect.ai.data.local.dao.StudentQueryLogDao
import com.facultyconnect.ai.data.local.dao.StudyMaterialDao
import com.facultyconnect.ai.data.local.dao.SubjectDao
import com.facultyconnect.ai.data.local.dao.UserDao
import com.facultyconnect.ai.data.local.entity.AnnouncementCommentEntity
import com.facultyconnect.ai.data.local.entity.AnnouncementEntity
import com.facultyconnect.ai.data.local.entity.AnswerEntity
import com.facultyconnect.ai.data.local.entity.FolderCommentEntity
import com.facultyconnect.ai.data.local.entity.LectureChunkEntity
import com.facultyconnect.ai.data.local.entity.QuestionEntity
import com.facultyconnect.ai.data.local.entity.StudentQueryLogEntity
import com.facultyconnect.ai.data.local.entity.StudyMaterialEntity
import com.facultyconnect.ai.data.local.entity.SubjectEntity
import com.facultyconnect.ai.data.local.entity.UserEntity
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.ScoredLectureChunk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyMaterialRepositoryImplTest {

    @Test
    fun `uploadMaterial saves PPTX or PDF to selected folder and tags RAG chunks with materialId`() = runTest {
        val materialDao = FakeStudyMaterialDao()
        val lectureRepo = RecordingLectureRepository()
        val seeder = createFakeSeeder(materialDao)
        val repo = StudyMaterialRepositoryImpl(materialDao, lectureRepo, seeder)

        val uploaded = repo.uploadMaterial(
            subjectCode = "cse226",
            subjectName = "Android App Deployment",
            folderCategory = FolderCategory.UNIT_4,
            title = "Jetpack Compose State Hoisting",
            fileName = "Unit4_Compose_State.pptx",
            fileExtension = "PPTX",
            mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            contentBody = "State hoisting moves state to a composable's caller to make components reusable and testable.",
            localUri = null,
            fileSizeLabel = "1.2 MB",
            uploadedBy = "Prof. Sharma"
        ).getOrThrow()

        assertEquals("CSE226", uploaded.subjectCode)
        assertEquals("PPTX", uploaded.fileExtension)
        assertEquals(FolderCategory.UNIT_4, uploaded.folderCategory)

        val unit4Items = repo.getMaterialsBySubjectAndFolder("CSE226", FolderCategory.UNIT_4)
        assertEquals(1, unit4Items.size)
        assertEquals("Unit4_Compose_State.pptx", unit4Items.first().fileName)

        assertTrue(repo.getMaterialsBySubjectAndFolder("CSE226", FolderCategory.UNIT_1).isEmpty())
        assertEquals(1, lectureRepo.ingestedCalls.size)
        assertEquals(uploaded.id, lectureRepo.ingestedCalls.first().materialId)
    }

    @Test
    fun `updateMaterial moves folder and re-indexes RAG chunks, deleteMaterial cleans up vectors`() = runTest {
        val materialDao = FakeStudyMaterialDao()
        val lectureRepo = RecordingLectureRepository()
        val seeder = createFakeSeeder(materialDao)
        val repo = StudyMaterialRepositoryImpl(materialDao, lectureRepo, seeder)

        val saved = repo.uploadMaterial(
            subjectCode = "AI301",
            subjectName = "Machine Learning",
            folderCategory = FolderCategory.UNIT_1,
            title = "Gradient Descent",
            fileName = "Unit1_GD.pdf",
            fileExtension = "PDF",
            mimeType = "application/pdf",
            contentBody = "Initial gradient descent notes.",
            localUri = null,
            fileSizeLabel = "800 KB",
            uploadedBy = "Prof. Sharma"
        ).getOrThrow()

        val updated = repo.updateMaterial(
            materialId = saved.id,
            folderCategory = FolderCategory.UNIT_2,
            title = "Gradient Descent & Adam",
            fileName = "Unit2_Optimizers.pdf",
            fileExtension = "PDF",
            mimeType = "application/pdf",
            contentBody = "Updated optimizer notes covering SGD and Adam.",
            localUri = null,
            fileSizeLabel = "920 KB"
        ).getOrThrow()

        assertEquals(FolderCategory.UNIT_2, updated.folderCategory)
        assertEquals("Unit2_Optimizers.pdf", updated.fileName)
        assertEquals(listOf(saved.id), lectureRepo.deletedMaterialIds)
        assertEquals(2, lectureRepo.ingestedCalls.size)

        repo.deleteMaterial(saved.id).getOrThrow()
        assertNull(repo.getMaterialById(saved.id))
        assertEquals(2, lectureRepo.deletedMaterialIds.size)
    }

    @Test
    fun `markDownloaded updates material downloaded state reactively`() = runTest {
        val materialDao = FakeStudyMaterialDao()
        val lectureRepo = RecordingLectureRepository()
        val seeder = createFakeSeeder(materialDao)
        val repo = StudyMaterialRepositoryImpl(materialDao, lectureRepo, seeder)

        val saved = repo.uploadMaterial(
            subjectCode = "CS101",
            subjectName = "Data Structures",
            folderCategory = FolderCategory.MISCELLANEOUS,
            title = "Syllabus 2026",
            fileName = "Syllabus_2026.pdf",
            fileExtension = "PDF",
            mimeType = "application/pdf",
            contentBody = "Submit labs weekly.",
            localUri = null,
            fileSizeLabel = "310 KB",
            uploadedBy = "Prof. Sharma"
        ).getOrThrow()

        assertTrue(!saved.isDownloaded)
        repo.markDownloaded(saved.id)

        val updated = repo.observeMaterialsBySubjectAndFolder("CS101", FolderCategory.MISCELLANEOUS).first()
        assertEquals(1, updated.size)
        assertTrue(updated.first().isDownloaded)
    }

    private fun createFakeSeeder(materialDao: FakeStudyMaterialDao): DatabaseSeeder {
        return DatabaseSeeder(
            lectureChunkDao = object : LectureChunkDao {
                override fun observeAllChunks(): Flow<List<LectureChunkEntity>> = flowOf(emptyList())
                override fun observeChunksByCourse(courseCode: String): Flow<List<LectureChunkEntity>> = flowOf(emptyList())
                override suspend fun getAllChunks(): List<LectureChunkEntity> = emptyList()
                override suspend fun getChunksByCourse(courseCode: String): List<LectureChunkEntity> = emptyList()
                override suspend fun insertChunk(chunk: LectureChunkEntity) = Unit
                override suspend fun insertChunks(chunks: List<LectureChunkEntity>) = Unit
                override suspend fun updateChunkEmbedding(chunkId: String, embedding: List<Float>, embeddingSpace: String) = Unit
                override suspend fun deleteChunksByMaterialId(materialId: String) = Unit
                override suspend fun deleteChunksByCourse(courseCode: String) = Unit
                override suspend fun countChunks(): Int = 1
            },
            questionDao = object : QuestionDao {
                override fun observeAllQuestions(): Flow<List<QuestionEntity>> = flowOf(emptyList())
                override fun observeQuestionsByStatus(status: QuestionStatus): Flow<List<QuestionEntity>> = flowOf(emptyList())
                override fun observeQuestionById(id: String): Flow<QuestionEntity?> = flowOf(null)
                override suspend fun getQuestionById(id: String): QuestionEntity? = null
                override suspend fun getAllQuestions(): List<QuestionEntity> = emptyList()
                override suspend fun getAnsweredQuestionsByCourse(courseCode: String): List<QuestionEntity> = emptyList()
                override suspend fun getAllAnsweredQuestions(): List<QuestionEntity> = emptyList()
                override suspend fun insertQuestion(question: QuestionEntity) = Unit
                override suspend fun insertQuestions(questions: List<QuestionEntity>) = Unit
                override suspend fun updateQuestionStatus(questionId: String, status: QuestionStatus) = Unit
                override suspend fun updateQuestionEmbedding(questionId: String, embedding: List<Float>, embeddingSpace: String) = Unit
                override suspend fun deleteQuestionById(questionId: String) = Unit
                override suspend fun countQuestions(): Int = 1
            },
            answerDao = object : AnswerDao {
                override fun observeAnswersForQuestion(questionId: String): Flow<List<AnswerEntity>> = flowOf(emptyList())
                override fun observeAllAnswers(): Flow<List<AnswerEntity>> = flowOf(emptyList())
                override suspend fun getAnswersForQuestion(questionId: String): List<AnswerEntity> = emptyList()
                override suspend fun getAnswerById(id: String): AnswerEntity? = null
                override suspend fun insertAnswer(answer: AnswerEntity) = Unit
                override suspend fun insertAnswers(answers: List<AnswerEntity>) = Unit
                override suspend fun updateAnswer(answer: AnswerEntity) = Unit
                override suspend fun deleteAnswerById(answerId: String) = Unit
                override suspend fun countAnswers(): Int = 1
            },
            userDao = object : UserDao {
                override suspend fun insertUser(user: UserEntity): Long = 1L
                override suspend fun upsertUser(user: UserEntity): Long = 1L
                override suspend fun insertUsers(users: List<UserEntity>) = Unit
                override suspend fun getUserByEmail(email: String): UserEntity? = null
                override suspend fun getUserById(id: String): UserEntity? = null
                override fun observeUserById(id: String): Flow<UserEntity?> = flowOf(null)
                override suspend fun countUsers(): Int = 1
            },
            subjectDao = object : SubjectDao {
                override fun observeAllSubjects(): Flow<List<SubjectEntity>> = flowOf(emptyList())
                override suspend fun getAllSubjects(): List<SubjectEntity> = emptyList()
                override suspend fun getSubjectByCode(code: String): SubjectEntity? = null
                override suspend fun insertSubject(subject: SubjectEntity) = Unit
                override suspend fun insertSubjects(subjects: List<SubjectEntity>) = Unit
                override suspend fun deleteSubjectByCode(code: String) = Unit
                override suspend fun countSubjects(): Int = 1
            },
            studyMaterialDao = materialDao,
            folderCommentDao = object : FolderCommentDao {
                override fun observeComments(subjectCode: String, folderCategory: String): Flow<List<FolderCommentEntity>> = flowOf(emptyList())
                override fun observeCommentsForSubject(subjectCode: String): Flow<List<FolderCommentEntity>> = flowOf(emptyList())
                override suspend fun insertComment(comment: FolderCommentEntity) = Unit
                override suspend fun insertComments(comments: List<FolderCommentEntity>) = Unit
                override suspend fun deleteCommentById(commentId: String) = Unit
                override suspend fun deleteCommentsBySubject(subjectCode: String) = Unit
                override suspend fun countComments(): Int = 1
            },
            studentQueryLogDao = object : StudentQueryLogDao {
                override fun observeLogsBySubject(subjectCode: String): Flow<List<StudentQueryLogEntity>> = flowOf(emptyList())
                override suspend fun getLogsBySubject(subjectCode: String): List<StudentQueryLogEntity> = emptyList()
                override suspend fun getAllLogs(): List<StudentQueryLogEntity> = emptyList()
                override suspend fun insertLog(log: StudentQueryLogEntity) = Unit
                override suspend fun insertLogs(logs: List<StudentQueryLogEntity>) = Unit
                override suspend fun countLogs(): Int = 1
            },
            announcementDao = object : AnnouncementDao {
                override suspend fun countAnnouncements(): Int = 1
                override fun observeUnreadCount(): Flow<Int> = flowOf(0)
                override fun observeAllAnnouncements(): Flow<List<AnnouncementEntity>> = flowOf(emptyList())
                override fun observeAnnouncementsBySubject(subjectCode: String): Flow<List<AnnouncementEntity>> = flowOf(emptyList())
                override suspend fun getAnnouncementById(id: String): AnnouncementEntity? = null
                override suspend fun getAllAnnouncements(): List<AnnouncementEntity> = emptyList()
                override suspend fun insertAnnouncement(announcement: AnnouncementEntity) = Unit
                override suspend fun insertAnnouncements(announcements: List<AnnouncementEntity>) = Unit
                override suspend fun deleteAnnouncementById(announcementId: String) = Unit
                override suspend fun markAsRead(announcementId: String) = Unit
                override suspend fun markAllAsRead() = Unit
                override fun observeAllComments(): Flow<List<AnnouncementCommentEntity>> = flowOf(emptyList())
                override suspend fun getCommentsForAnnouncement(announcementId: String): List<AnnouncementCommentEntity> = emptyList()
                override suspend fun getAllComments(): List<AnnouncementCommentEntity> = emptyList()
                override suspend fun insertComment(comment: AnnouncementCommentEntity) = Unit
                override suspend fun insertComments(comments: List<AnnouncementCommentEntity>) = Unit
                override suspend fun deleteCommentById(commentId: String) = Unit
            }
        )
    }

    private class FakeStudyMaterialDao : StudyMaterialDao {
        private val items = MutableStateFlow<List<StudyMaterialEntity>>(emptyList())

        override fun observeAllMaterials(): Flow<List<StudyMaterialEntity>> = items
        override fun observeMaterialsBySubject(subjectCode: String): Flow<List<StudyMaterialEntity>> =
            items.map { list -> list.filter { it.subjectCode == subjectCode } }

        override fun observeMaterialsBySubjectAndFolder(
            subjectCode: String,
            folderCategory: String
        ): Flow<List<StudyMaterialEntity>> =
            items.map { list ->
                list.filter { it.subjectCode == subjectCode && it.folderCategory == folderCategory }
            }

        override suspend fun getMaterialsBySubject(subjectCode: String): List<StudyMaterialEntity> =
            items.value.filter { it.subjectCode == subjectCode }

        override suspend fun getMaterialsBySubjectAndFolder(
            subjectCode: String,
            folderCategory: String
        ): List<StudyMaterialEntity> =
            items.value.filter { it.subjectCode == subjectCode && it.folderCategory == folderCategory }

        override suspend fun getMaterialById(id: String): StudyMaterialEntity? =
            items.value.firstOrNull { it.id == id }

        override suspend fun insertMaterial(material: StudyMaterialEntity) {
            items.value = items.value.filterNot { it.id == material.id } + material
        }

        override suspend fun insertMaterials(materials: List<StudyMaterialEntity>) {
            items.value = items.value + materials
        }

        override suspend fun updateMaterial(material: StudyMaterialEntity) {
            items.value = items.value.map { if (it.id == material.id) material else it }
        }

        override suspend fun deleteMaterialById(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }

        override suspend fun deleteMaterialsBySubject(subjectCode: String) {
            items.value = items.value.filterNot { it.subjectCode == subjectCode }
        }

        override suspend fun updateDownloadedState(materialId: String, downloaded: Boolean) {
            items.value = items.value.map {
                if (it.id == materialId) it.copy(isDownloaded = downloaded) else it
            }
        }

        override suspend fun countMaterials(): Int = 1
    }

    private class RecordingLectureRepository : LectureRepository {
        data class IngestRecord(val courseCode: String, val title: String, val rawNotes: String, val materialId: String?)

        val ingestedCalls = mutableListOf<IngestRecord>()
        val deletedMaterialIds = mutableListOf<String>()

        override fun observeLectureChunks(courseCode: String?): Flow<List<LectureChunk>> = flowOf(emptyList())
        override suspend fun getLectureChunks(courseCode: String?): List<LectureChunk> = emptyList()
        override suspend fun ingestLectureNotes(
            courseCode: String,
            lectureTitle: String,
            rawNotes: String,
            materialId: String?
        ): List<LectureChunk> {
            ingestedCalls.add(IngestRecord(courseCode, lectureTitle, rawNotes, materialId))
            return emptyList()
        }

        override suspend fun deleteChunksByMaterialId(materialId: String) {
            deletedMaterialIds.add(materialId)
        }

        override suspend fun deleteChunksByCourse(courseCode: String) = Unit

        override suspend fun searchRelevantChunks(
            queryEmbedding: List<Float>,
            courseCode: String,
            topK: Int
        ): List<ScoredLectureChunk> = emptyList()

        override suspend fun ensureSeeded() = Unit
        override suspend fun upgradeSeedChunkEmbeddingsIfNeeded(embedFn: suspend (String) -> List<Float>?) = Unit
    }
}
