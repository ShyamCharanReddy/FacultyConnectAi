package com.facultyconnect.ai.data.local

import com.facultyconnect.ai.BuildConfig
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
import com.facultyconnect.ai.domain.model.AnnouncementPriority
import com.facultyconnect.ai.domain.model.FolderCategory
import com.facultyconnect.ai.domain.model.QuestionStatus
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.util.PasswordHasher
import com.facultyconnect.ai.util.VectorUtils
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Idempotently pre-seeds Room with demo Student/Faculty accounts, 3 subjects (CS101, CSE226, AI301),
 * PPTX/PDF study materials, lecture RAG chunks, answered questions, query logs, folder comments,
 * and course announcements.
 */
@Singleton
class DatabaseSeeder(
    private val lectureChunkDao: LectureChunkDao,
    private val questionDao: QuestionDao,
    private val answerDao: AnswerDao,
    private val userDao: UserDao,
    private val subjectDao: SubjectDao,
    private val studyMaterialDao: StudyMaterialDao,
    private val folderCommentDao: FolderCommentDao,
    private val studentQueryLogDao: StudentQueryLogDao,
    private val announcementDao: AnnouncementDao,
    private val allowSampleSeeding: Boolean
) {
    @Inject
    constructor(
        lectureChunkDao: LectureChunkDao,
        questionDao: QuestionDao,
        answerDao: AnswerDao,
        userDao: UserDao,
        subjectDao: SubjectDao,
        studyMaterialDao: StudyMaterialDao,
        folderCommentDao: FolderCommentDao,
        studentQueryLogDao: StudentQueryLogDao,
        announcementDao: AnnouncementDao
    ) : this(
        lectureChunkDao = lectureChunkDao,
        questionDao = questionDao,
        answerDao = answerDao,
        userDao = userDao,
        subjectDao = subjectDao,
        studyMaterialDao = studyMaterialDao,
        folderCommentDao = folderCommentDao,
        studentQueryLogDao = studentQueryLogDao,
        announcementDao = announcementDao,
        allowSampleSeeding = BuildConfig.DEBUG
    )

    private val seedMutex = Mutex()

    suspend fun ensureSeeded() {
        if (!allowSampleSeeding) return
        seedMutex.withLock {
            if (userDao.countUsers() == 0) {
                userDao.insertUsers(createSeedUsers())
            }
            if (subjectDao.countSubjects() == 0) {
                subjectDao.insertSubjects(createSeedSubjects())
            }
            if (studyMaterialDao.countMaterials() == 0) {
                studyMaterialDao.insertMaterials(createSeedStudyMaterials())
            }
            if (lectureChunkDao.countChunks() == 0) {
                lectureChunkDao.insertChunks(createSeedLectureChunks())
            }
            if (questionDao.countQuestions() == 0) {
                questionDao.insertQuestions(createSeedQuestions())
                answerDao.insertAnswers(createSeedAnswers())
            }
            if (folderCommentDao.countComments() == 0) {
                folderCommentDao.insertComments(createSeedFolderComments())
            }
            if (studentQueryLogDao.countLogs() == 0) {
                studentQueryLogDao.insertLogs(createSeedQueryLogs())
            }
            if (announcementDao.countAnnouncements() == 0) {
                announcementDao.insertAnnouncements(createSeedAnnouncements())
                announcementDao.insertComments(createSeedAnnouncementComments())
            }
        }
    }

    private fun createSeedUsers(): List<UserEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            UserEntity(
                id = "seed-user-student-1",
                fullName = "Aarav Verma",
                email = DEMO_STUDENT_EMAIL,
                passwordHash = PasswordHasher.hashPassword(DEMO_STUDENT_PASSWORD),
                role = UserRole.STUDENT.name,
                departmentOrCourse = "CS101",
                createdAt = now - 86_400_000L
            ),
            UserEntity(
                id = "seed-user-faculty-1",
                fullName = "Prof. Sharma",
                email = DEMO_FACULTY_EMAIL,
                passwordHash = PasswordHasher.hashPassword(DEMO_FACULTY_PASSWORD),
                role = UserRole.FACULTY.name,
                departmentOrCourse = "CS101",
                createdAt = now - 86_400_000L
            )
        )
    }

    private fun createSeedSubjects(): List<SubjectEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            SubjectEntity(
                code = "CS101",
                name = "Data Structures & Algorithms",
                description = "Asymptotic complexity, trees, graphs, and dynamic programming.",
                createdBy = "Prof. Sharma",
                createdAt = now - 300_000_000L
            ),
            SubjectEntity(
                code = "CSE226",
                name = "Android App Deployment",
                description = "Jetpack Compose, Hilt DI, Room persistence, and Play Store delivery.",
                createdBy = "Prof. Sharma",
                createdAt = now - 200_000_000L
            ),
            SubjectEntity(
                code = "AI301",
                name = "Machine Learning",
                description = "Supervised learning, gradient descent, neural networks, and RAG embeddings.",
                createdBy = "Prof. Sharma",
                createdAt = now - 100_000_000L
            )
        )
    }

    private fun createSeedStudyMaterials(): List<StudyMaterialEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            // CS101
            StudyMaterialEntity(
                id = "seed-mat-cs101-u1",
                subjectCode = "CS101",
                subjectName = "Data Structures & Algorithms",
                folderCategory = FolderCategory.UNIT_1.name,
                title = "Unit 1: Asymptotic Complexity & Big-O Slides",
                fileName = "Lecture1_Complexity_Slides.pptx",
                fileExtension = "PPTX",
                mimeType = MIME_PPTX,
                contentBody = CS101_UNIT1_TEXT,
                fileSizeLabel = "1.4 MB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 172_800_000L
            ),
            StudyMaterialEntity(
                id = "seed-mat-cs101-u2",
                subjectCode = "CS101",
                subjectName = "Data Structures & Algorithms",
                folderCategory = FolderCategory.UNIT_2.name,
                title = "Unit 2: Binary Search Trees & AVL Rotations Handout",
                fileName = "Unit2_Trees_Handout.pdf",
                fileExtension = "PDF",
                mimeType = MIME_PDF,
                contentBody = CS101_UNIT2_TEXT,
                fileSizeLabel = "820 KB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 129_600_000L
            ),
            StudyMaterialEntity(
                id = "seed-mat-cs101-u3",
                subjectCode = "CS101",
                subjectName = "Data Structures & Algorithms",
                folderCategory = FolderCategory.UNIT_3.name,
                title = "Unit 3: Dynamic Programming & Memoization Slides",
                fileName = "Unit3_DP_Memoization.pptx",
                fileExtension = "PPTX",
                mimeType = MIME_PPTX,
                contentBody = CS101_UNIT3_TEXT,
                fileSizeLabel = "1.1 MB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 86_400_000L
            ),
            StudyMaterialEntity(
                id = "seed-mat-cs101-misc",
                subjectCode = "CS101",
                subjectName = "Data Structures & Algorithms",
                folderCategory = FolderCategory.MISCELLANEOUS.name,
                title = "CS101 Course Syllabus & Lab Guidelines",
                fileName = "Syllabus_2026.pdf",
                fileExtension = "PDF",
                mimeType = MIME_PDF,
                contentBody = "CS101 Course Syllabus & Lab Evaluation Guidelines (2026)\n" +
                    "- Labs: Weekly coding assignments due Fridays 11:59 PM.\n" +
                    "- HW2 Focus: AVL Tree Rotations (LL/RR/LR/RL) & Time Complexity Proofs.\n" +
                    "- Office Hours: Tuesdays & Thursdays 4:00 PM - 5:30 PM (Room 304).\n" +
                    "- Grading: 40% Assignments & Labs, 25% Midterm, 35% Final Exam.",
                fileSizeLabel = "410 KB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 259_200_000L
            ),
            // CSE226
            StudyMaterialEntity(
                id = "seed-mat-cse226-u1",
                subjectCode = "CSE226",
                subjectName = "Android App Deployment",
                folderCategory = FolderCategory.UNIT_1.name,
                title = "Unit 1: Jetpack Compose State & Recomposition Slides",
                fileName = "Unit1_Compose_State.pptx",
                fileExtension = "PPTX",
                mimeType = MIME_PPTX,
                contentBody = CSE226_UNIT1_TEXT,
                fileSizeLabel = "1.6 MB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 150_000_000L
            ),
            StudyMaterialEntity(
                id = "seed-mat-cse226-u2",
                subjectCode = "CSE226",
                subjectName = "Android App Deployment",
                folderCategory = FolderCategory.UNIT_2.name,
                title = "Unit 2: Room Persistence & Hilt Architecture Guide",
                fileName = "Unit2_Room_Hilt_Guide.pdf",
                fileExtension = "PDF",
                mimeType = MIME_PDF,
                contentBody = CSE226_UNIT2_TEXT,
                fileSizeLabel = "950 KB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 95_000_000L
            ),
            StudyMaterialEntity(
                id = "seed-mat-cse226-misc",
                subjectCode = "CSE226",
                subjectName = "Android App Deployment",
                folderCategory = FolderCategory.MISCELLANEOUS.name,
                title = "CSE226 Project Rubric & Release Checklist",
                fileName = "CSE226_Release_Checklist.pdf",
                fileExtension = "PDF",
                mimeType = MIME_PDF,
                contentBody = "CSE226 Android App Deployment Checklist:\n" +
                    "- Enable R8 shrinking & resource optimization for release builds.\n" +
                    "- Sign Android App Bundle (.aab) with Play App Signing key.\n" +
                    "- Target Android 14+ (API 34+) and verify permissions on Scoped Storage.",
                fileSizeLabel = "340 KB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 210_000_000L
            ),
            // AI301
            StudyMaterialEntity(
                id = "seed-mat-ai301-u1",
                subjectCode = "AI301",
                subjectName = "Machine Learning",
                folderCategory = FolderCategory.UNIT_1.name,
                title = "Unit 1: Gradient Descent & Linear Models Slides",
                fileName = "Unit1_Gradient_Descent_Slides.pptx",
                fileExtension = "PPTX",
                mimeType = MIME_PPTX,
                contentBody = AI301_UNIT1_TEXT,
                fileSizeLabel = "1.8 MB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 140_000_000L
            ),
            StudyMaterialEntity(
                id = "seed-mat-ai301-u2",
                subjectCode = "AI301",
                subjectName = "Machine Learning",
                folderCategory = FolderCategory.UNIT_2.name,
                title = "Unit 2: Vector Embeddings & Cosine Similarity Notes",
                fileName = "Unit2_Embeddings_RAG.pdf",
                fileExtension = "PDF",
                mimeType = MIME_PDF,
                contentBody = AI301_UNIT2_TEXT,
                fileSizeLabel = "1.1 MB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 80_000_000L
            ),
            StudyMaterialEntity(
                id = "seed-mat-ai301-misc",
                subjectCode = "AI301",
                subjectName = "Machine Learning",
                folderCategory = FolderCategory.MISCELLANEOUS.name,
                title = "AI301 Lab Dataset & Evaluation Metrics",
                fileName = "AI301_Lab_Metrics.pdf",
                fileExtension = "PDF",
                mimeType = MIME_PDF,
                contentBody = "AI301 Evaluation Metrics Reference:\n" +
                    "- Classification: Precision, Recall, F1-Score, ROC-AUC.\n" +
                    "- Regression: MSE, RMSE, MAE, R-squared.\n" +
                    "- Retrieval: Recall@K, MRR, and Cosine Similarity Thresholding.",
                fileSizeLabel = "290 KB",
                uploadedBy = "Prof. Sharma",
                updatedAt = now - 190_000_000L
            )
        )
    }

    private fun createSeedLectureChunks(): List<LectureChunkEntity> {
        return listOf(
            LectureChunkEntity(
                id = "seed-chunk-cs101-1",
                courseCode = "CS101",
                lectureTitle = "Unit 1 • Lecture1_Complexity_Slides.pptx",
                content = CS101_UNIT1_TEXT,
                embedding = VectorUtils.generateDeterministicEmbedding(
                    "Unit 1 • Lecture1_Complexity_Slides.pptx\n$CS101_UNIT1_TEXT"
                ),
                materialId = "seed-mat-cs101-u1"
            ),
            LectureChunkEntity(
                id = "seed-chunk-cs101-2",
                courseCode = "CS101",
                lectureTitle = "Unit 2 • Unit2_Trees_Handout.pdf",
                content = CS101_UNIT2_TEXT,
                embedding = VectorUtils.generateDeterministicEmbedding(
                    "Unit 2 • Unit2_Trees_Handout.pdf\n$CS101_UNIT2_TEXT"
                ),
                materialId = "seed-mat-cs101-u2"
            ),
            LectureChunkEntity(
                id = "seed-chunk-cs101-3",
                courseCode = "CS101",
                lectureTitle = "Unit 3 • Unit3_DP_Memoization.pptx",
                content = CS101_UNIT3_TEXT,
                embedding = VectorUtils.generateDeterministicEmbedding(
                    "Unit 3 • Unit3_DP_Memoization.pptx\n$CS101_UNIT3_TEXT"
                ),
                materialId = "seed-mat-cs101-u3"
            ),
            LectureChunkEntity(
                id = "seed-chunk-cse226-1",
                courseCode = "CSE226",
                lectureTitle = "Unit 1 • Unit1_Compose_State.pptx",
                content = CSE226_UNIT1_TEXT,
                embedding = VectorUtils.generateDeterministicEmbedding(
                    "Unit 1 • Unit1_Compose_State.pptx\n$CSE226_UNIT1_TEXT"
                ),
                materialId = "seed-mat-cse226-u1"
            ),
            LectureChunkEntity(
                id = "seed-chunk-cse226-2",
                courseCode = "CSE226",
                lectureTitle = "Unit 2 • Unit2_Room_Hilt_Guide.pdf",
                content = CSE226_UNIT2_TEXT,
                embedding = VectorUtils.generateDeterministicEmbedding(
                    "Unit 2 • Unit2_Room_Hilt_Guide.pdf\n$CSE226_UNIT2_TEXT"
                ),
                materialId = "seed-mat-cse226-u2"
            ),
            LectureChunkEntity(
                id = "seed-chunk-ai301-1",
                courseCode = "AI301",
                lectureTitle = "Unit 1 • Unit1_Gradient_Descent_Slides.pptx",
                content = AI301_UNIT1_TEXT,
                embedding = VectorUtils.generateDeterministicEmbedding(
                    "Unit 1 • Unit1_Gradient_Descent_Slides.pptx\n$AI301_UNIT1_TEXT"
                ),
                materialId = "seed-mat-ai301-u1"
            ),
            LectureChunkEntity(
                id = "seed-chunk-ai301-2",
                courseCode = "AI301",
                lectureTitle = "Unit 2 • Unit2_Embeddings_RAG.pdf",
                content = AI301_UNIT2_TEXT,
                embedding = VectorUtils.generateDeterministicEmbedding(
                    "Unit 2 • Unit2_Embeddings_RAG.pdf\n$AI301_UNIT2_TEXT"
                ),
                materialId = "seed-mat-ai301-u2"
            )
        )
    }

    private fun createSeedQuestions(): List<QuestionEntity> {
        val now = System.currentTimeMillis()
        val q1Title = "Why do we drop constants and lower-order terms in Big-O notation?"
        val q1Body = "In Lecture 1, why is an algorithm with 3n^2 + 4n + 10 steps written simply as O(n^2)?"
        val q2Title = "When should I use memoization vs tabulation in Dynamic Programming?"
        val q2Body = "How do top-down memoization and bottom-up tabulation differ in Dynamic Programming, and which one avoids recursion stack overflow?"

        return listOf(
            QuestionEntity(
                id = "seed-q-1",
                courseCode = "CS101",
                title = q1Title,
                body = q1Body,
                authorName = "Aarav Verma",
                createdAt = now - 7_200_000L,
                status = QuestionStatus.RESOLVED,
                embedding = VectorUtils.generateDeterministicEmbedding("$q1Title\n$q1Body")
            ),
            QuestionEntity(
                id = "seed-q-2",
                courseCode = "CS101",
                title = q2Title,
                body = q2Body,
                authorName = "Meera Nair",
                createdAt = now - 3_600_000L,
                status = QuestionStatus.RESOLVED,
                embedding = VectorUtils.generateDeterministicEmbedding("$q2Title\n$q2Body")
            )
        )
    }

    private fun createSeedAnswers(): List<AnswerEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            AnswerEntity(
                id = "seed-a-1",
                questionId = "seed-q-1",
                authorName = "Prof. Sharma",
                content = "Big-O captures asymptotic growth as input size n becomes very large. Formally, f(n) = O(g(n)) means f(n) <= c * g(n) for some constant c > 0 and all n >= n0. For 3n^2 + 4n + 10, the n^2 term dominates for large n while the constant 3 is absorbed into c, so the bound simplifies cleanly to O(n^2).",
                createdAt = now - 6_800_000L,
                isAiDraft = false,
                isApproved = true,
                citedSources = listOf("Unit 1 • Lecture1_Complexity_Slides.pptx")
            ),
            AnswerEntity(
                id = "seed-a-2",
                questionId = "seed-q-2",
                authorName = "Prof. Sharma",
                content = "Top-down memoization uses recursion plus a cache, which is intuitive and computes only the subproblems actually needed, though deep recursion can hit call-stack limits. Bottom-up tabulation fills an iterative table from base cases upward, avoiding recursion stack overflow and minimizing function-call overhead.",
                createdAt = now - 3_200_000L,
                isAiDraft = false,
                isApproved = true,
                citedSources = listOf("Unit 3 • Unit3_DP_Memoization.pptx")
            )
        )
    }

    private fun createSeedFolderComments(): List<FolderCommentEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            FolderCommentEntity(
                id = "seed-cmt-1",
                subjectCode = "CS101",
                folderCategory = FolderCategory.UNIT_2.name,
                authorName = "Prof. Sharma",
                authorRole = UserRole.FACULTY.name,
                messageText = "Uploaded Unit 2 AVL tree handout 📄 Please pay close attention to LR and RL double rotations before HW2! 💡",
                createdAt = now - 10_800_000L
            ),
            FolderCommentEntity(
                id = "seed-cmt-2",
                subjectCode = "CS101",
                folderCategory = FolderCategory.UNIT_2.name,
                authorName = "Aarav Verma",
                authorRole = UserRole.STUDENT.name,
                messageText = "Thanks Professor! Slide 2's balance factor formula cleared up my doubt 🙌",
                createdAt = now - 5_400_000L
            ),
            FolderCommentEntity(
                id = "seed-cmt-3",
                subjectCode = "CSE226",
                folderCategory = FolderCategory.UNIT_1.name,
                authorName = "Prof. Sharma",
                authorRole = UserRole.FACULTY.name,
                messageText = "State hoisting examples are in Lecture 1 PPTX — try asking the AI Assistant if anything is unclear! 🔥",
                createdAt = now - 7_200_000L
            )
        )
    }

    private fun createSeedQueryLogs(): List<StudentQueryLogEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            StudentQueryLogEntity(
                id = "seed-log-1",
                subjectCode = "CS101",
                studentName = "Aarav Verma",
                queryText = "Why do we drop constants and lower-order terms in Big-O notation?",
                matchedLectureTitle = "Unit 1 • Lecture1_Complexity_Slides.pptx",
                similarityScore = 0.89f,
                isQuestionSubmission = true,
                timestamp = now - 7_200_000L
            ),
            StudentQueryLogEntity(
                id = "seed-log-2",
                subjectCode = "CS101",
                studentName = "Meera Nair",
                queryText = "When should I use memoization vs tabulation in Dynamic Programming?",
                matchedLectureTitle = "Unit 3 • Unit3_DP_Memoization.pptx",
                similarityScore = 0.87f,
                isQuestionSubmission = true,
                timestamp = now - 3_600_000L
            ),
            StudentQueryLogEntity(
                id = "seed-log-3",
                subjectCode = "CS101",
                studentName = "Aarav Verma",
                queryText = "How do LR and RL double rotations work in AVL trees when balance factor becomes +2?",
                matchedLectureTitle = "Unit 2 • Unit2_Trees_Handout.pdf",
                similarityScore = 0.64f,
                isQuestionSubmission = false,
                timestamp = now - 2_400_000L
            ),
            StudentQueryLogEntity(
                id = "seed-log-4",
                subjectCode = "CS101",
                studentName = "Rohan Kulkarni",
                queryText = "Why does unbalanced BST degrade to O(n) on sorted insertions?",
                matchedLectureTitle = "Unit 2 • Unit2_Trees_Handout.pdf",
                similarityScore = 0.68f,
                isQuestionSubmission = false,
                timestamp = now - 1_800_000L
            )
        )
    }

    private fun createSeedAnnouncements(): List<AnnouncementEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            AnnouncementEntity(
                id = "seed-ann-1",
                subjectCode = "CS101",
                title = "Midterm Exam Room & Syllabus Schedule (Units 1–3)",
                body = "The CS101 Midterm Exam will be held in Lecture Hall LH-204 from 10:00 AM to 11:30 AM. Coverage includes Unit 1 (Big-O Asymptotic Complexity), Unit 2 (BST & AVL Tree Rotations), and Unit 3 (DP Memoization vs Tabulation). Closed-book; bring only your student ID card.",
                priority = AnnouncementPriority.URGENT.name,
                isPinned = true,
                allowStudentComments = false,
                attachmentName = "Midterm_Instructions_CS101.pdf",
                attachmentUri = null,
                authorName = "Prof. Sharma",
                createdAt = now - 3_600_000L,
                isReadByStudent = false
            ),
            AnnouncementEntity(
                id = "seed-ann-2",
                subjectCode = "CSE226",
                title = "Assignment 2: Jetpack Compose + Room Offline Architecture",
                body = "Submit your CSE226 Assignment 2 repository link by Sunday 11:59 PM. Ensure your app demonstrates Unidirectional Data Flow with StateFlow, Room DAO Flow queries, and Hilt injection. Feel free to ask clarification questions in the thread below!",
                priority = AnnouncementPriority.ASSIGNMENT.name,
                isPinned = false,
                allowStudentComments = true,
                attachmentName = "Assignment2_Rubric.pdf",
                attachmentUri = null,
                authorName = "Prof. Sharma",
                createdAt = now - 1_800_000L,
                isReadByStudent = false
            )
        )
    }

    private fun createSeedAnnouncementComments(): List<AnnouncementCommentEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            AnnouncementCommentEntity(
                id = "seed-ann-cmt-1",
                announcementId = "seed-ann-2",
                authorName = "Aarav Verma",
                authorRole = UserRole.STUDENT.name,
                commentText = "Professor, should we also include unit tests for our Room repositories in the Assignment 2 submission?",
                createdAt = now - 900_000L
            ),
            AnnouncementCommentEntity(
                id = "seed-ann-cmt-2",
                announcementId = "seed-ann-2",
                authorName = "Prof. Sharma",
                authorRole = UserRole.FACULTY.name,
                commentText = "Yes — please include at least 2 repository unit tests covering offline DAO fallback.",
                createdAt = now - 600_000L
            )
        )
    }

    companion object {
        const val DEMO_STUDENT_EMAIL = "student@facultyconnect.edu"
        val DEMO_STUDENT_PASSWORD: String
            get() = if (BuildConfig.DEBUG) "Student@123" else ""
        const val DEMO_FACULTY_EMAIL = "sharma@facultyconnect.edu"
        val DEMO_FACULTY_PASSWORD: String
            get() = if (BuildConfig.DEBUG) "Faculty@123" else ""

        private const val MIME_PPTX =
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        private const val MIME_PDF = "application/pdf"

        private const val CS101_UNIT1_TEXT =
            "Asymptotic complexity measures how runtime or memory grows as input size n approaches infinity. " +
                "In Big-O notation, f(n) = O(g(n)) means there exist positive constants c and n0 such that f(n) <= c * g(n) for all n >= n0. " +
                "Because constant multipliers and lower-order terms become negligible for large n, expressions like 3n^2 + 4n + 10 simplify to O(n^2). " +
                "Common classes include O(1) array indexing, O(log n) binary search, O(n) linear scan, O(n log n) merge sort, and O(n^2) nested loops."

        private const val CS101_UNIT2_TEXT =
            "A Binary Search Tree (BST) maintains the invariant that every key in the left subtree is smaller than the node key " +
                "and every key in the right subtree is larger. While balanced BST operations take O(log n) time, inserting sorted data into an unbalanced BST " +
                "creates a skewed tree with O(n) worst-case height. AVL trees enforce balance by keeping every node's balance factor (leftHeight - rightHeight) " +
                "within {-1, 0, +1} using single (LL, RR) and double (LR, RL) rotations after insertions and deletions."

        private const val CS101_UNIT3_TEXT =
            "Dynamic Programming (DP) solves optimization and counting problems exhibiting two properties: optimal substructure " +
                "and overlapping subproblems. Top-down memoization keeps the natural recursive structure and caches computed subproblem results in a map or array, " +
                "computing only reachable states while using recursion call stack space. Bottom-up tabulation fills a DP table iteratively from base cases upward, " +
                "avoiding recursion stack overflow and reducing function-call overhead in problems like Fibonacci and 0/1 Knapsack."

        private const val CSE226_UNIT1_TEXT =
            "Jetpack Compose uses declarative UI where composables emit UI hierarchies from immutable State. " +
                "State hoisting moves state up to a caller by replacing internal mutableStateOf with a value parameter and an event callback (onValueChange). " +
                "Unidirectional Data Flow (UDF) keeps ViewModels exposing StateFlow while UI sends user events upward, preventing inconsistent UI state during recomposition."

        private const val CSE226_UNIT2_TEXT =
            "Room provides compile-time SQL verification over SQLite using @Entity, @Dao, and @Database abstractions. " +
                "Returning Kotlin Flow from DAO queries creates a Single Source of Truth (SSOT) that automatically updates Compose UI via collectAsStateWithLifecycle. " +
                "Dagger-Hilt injects @Singleton repositories, Room DAOs, and @HiltViewModel instances across screens cleanly."

        private const val AI301_UNIT1_TEXT =
            "Gradient Descent minimizes a differentiable loss function L(w) by iteratively updating parameters in the negative gradient direction: " +
                "w := w - eta * grad(L(w)), where eta is the learning rate. Batch, Stochastic (SGD), and Mini-Batch Gradient Descent trade off update variance against step speed."

        private const val AI301_UNIT2_TEXT =
            "Vector embeddings map text passages into dense floating-point vectors so semantic similarity can be measured via Cosine Similarity: " +
                "(A dot B) / (||A|| * ||B||). In Retrieval-Augmented Generation (RAG), Top-K lecture chunks are retrieved via vector search and supplied as grounded LLM context."
    }
}
