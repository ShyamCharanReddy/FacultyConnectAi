package com.facultyconnect.ai.di

import android.content.Context
import androidx.room.Room
import com.facultyconnect.ai.data.local.AppDatabase
import com.facultyconnect.ai.data.local.dao.AnnouncementDao
import com.facultyconnect.ai.data.local.dao.AnswerDao
import com.facultyconnect.ai.data.local.dao.FolderCommentDao
import com.facultyconnect.ai.data.local.dao.LectureChunkDao
import com.facultyconnect.ai.data.local.dao.QuestionDao
import com.facultyconnect.ai.data.local.dao.StudentQueryLogDao
import com.facultyconnect.ai.data.local.dao.StudyMaterialDao
import com.facultyconnect.ai.data.local.dao.SubjectDao
import com.facultyconnect.ai.data.local.dao.UserDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            AppDatabase.DATABASE_NAME
        )
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    @Provides
    fun provideQuestionDao(database: AppDatabase): QuestionDao = database.questionDao()

    @Provides
    fun provideAnswerDao(database: AppDatabase): AnswerDao = database.answerDao()

    @Provides
    fun provideLectureChunkDao(database: AppDatabase): LectureChunkDao = database.lectureChunkDao()

    @Provides
    fun provideUserDao(database: AppDatabase): UserDao = database.userDao()

    @Provides
    fun provideSubjectDao(database: AppDatabase): SubjectDao = database.subjectDao()

    @Provides
    fun provideStudyMaterialDao(database: AppDatabase): StudyMaterialDao = database.studyMaterialDao()

    @Provides
    fun provideFolderCommentDao(database: AppDatabase): FolderCommentDao = database.folderCommentDao()

    @Provides
    fun provideStudentQueryLogDao(database: AppDatabase): StudentQueryLogDao =
        database.studentQueryLogDao()

    @Provides
    fun provideAnnouncementDao(database: AppDatabase): AnnouncementDao =
        database.announcementDao()
}
