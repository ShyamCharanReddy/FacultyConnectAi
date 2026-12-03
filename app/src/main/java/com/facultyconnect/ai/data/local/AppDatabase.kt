package com.facultyconnect.ai.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

@Database(
    entities = [
        QuestionEntity::class,
        AnswerEntity::class,
        LectureChunkEntity::class,
        UserEntity::class,
        SubjectEntity::class,
        StudyMaterialEntity::class,
        FolderCommentEntity::class,
        StudentQueryLogEntity::class,
        AnnouncementEntity::class,
        AnnouncementCommentEntity::class
    ],
    version = 7,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun questionDao(): QuestionDao
    abstract fun answerDao(): AnswerDao
    abstract fun lectureChunkDao(): LectureChunkDao
    abstract fun userDao(): UserDao
    abstract fun subjectDao(): SubjectDao
    abstract fun studyMaterialDao(): StudyMaterialDao
    abstract fun folderCommentDao(): FolderCommentDao
    abstract fun studentQueryLogDao(): StudentQueryLogDao
    abstract fun announcementDao(): AnnouncementDao

    companion object {
        const val DATABASE_NAME = "faculty_connect_ai.db"

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE questions ADD COLUMN authorId TEXT")
                db.execSQL("ALTER TABLE questions ADD COLUMN embeddingSpace TEXT NOT NULL DEFAULT 'local-trigram-v1'")
                db.execSQL("ALTER TABLE answers ADD COLUMN authorId TEXT")
                db.execSQL("ALTER TABLE folder_comments ADD COLUMN authorId TEXT")
                db.execSQL("ALTER TABLE announcement_comments ADD COLUMN authorId TEXT")
                db.execSQL("ALTER TABLE lecture_chunks ADD COLUMN embeddingSpace TEXT NOT NULL DEFAULT 'local-trigram-v1'")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE student_query_logs ADD COLUMN authorId TEXT")
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_5_6, MIGRATION_6_7)
    }
}
