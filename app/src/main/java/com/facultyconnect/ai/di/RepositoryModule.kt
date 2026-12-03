package com.facultyconnect.ai.di

import com.facultyconnect.ai.data.local.LocalWorkspaceCleaner
import com.facultyconnect.ai.data.local.SeedEmbeddingSynchronizer
import com.facultyconnect.ai.data.local.UserPreferencesManager
import com.facultyconnect.ai.data.repository.AiRepositoryImpl
import com.facultyconnect.ai.data.repository.AnnouncementsRepositoryImpl
import com.facultyconnect.ai.data.repository.AuthRepositoryImpl
import com.facultyconnect.ai.data.repository.FolderCommentRepositoryImpl
import com.facultyconnect.ai.data.repository.LectureRepositoryImpl
import com.facultyconnect.ai.data.repository.QueryLogRepositoryImpl
import com.facultyconnect.ai.data.repository.QuestionRepositoryImpl
import com.facultyconnect.ai.data.repository.StudyMaterialRepositoryImpl
import com.facultyconnect.ai.data.repository.SubjectRepositoryImpl
import com.facultyconnect.ai.data.repository.SupabaseSyncRepositoryImpl
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.AnnouncementsRepository
import com.facultyconnect.ai.domain.repository.AuthRepository
import com.facultyconnect.ai.domain.repository.EmbeddingCache
import com.facultyconnect.ai.domain.repository.FolderCommentRepository
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.domain.repository.QueryLogRepository
import com.facultyconnect.ai.domain.repository.QuestionRepository
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.StudyMaterialRepository
import com.facultyconnect.ai.domain.repository.SubjectRepository
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import com.facultyconnect.ai.domain.repository.WorkspaceCleaner
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindQuestionRepository(
        impl: QuestionRepositoryImpl
    ): QuestionRepository

    @Binds
    @Singleton
    abstract fun bindLectureRepository(
        impl: LectureRepositoryImpl
    ): LectureRepository

    @Binds
    @Singleton
    abstract fun bindAiRepository(
        impl: AiRepositoryImpl
    ): AiRepository

    @Binds
    @Singleton
    abstract fun bindSeedSynchronizer(
        impl: SeedEmbeddingSynchronizer
    ): SeedSynchronizer

    @Binds
    @Singleton
    abstract fun bindAuthRepository(
        impl: AuthRepositoryImpl
    ): AuthRepository

    @Binds
    @Singleton
    abstract fun bindSessionPreferences(
        impl: UserPreferencesManager
    ): SessionPreferences

    @Binds
    @Singleton
    abstract fun bindEmbeddingCache(
        impl: UserPreferencesManager
    ): EmbeddingCache

    @Binds
    @Singleton
    abstract fun bindStudyMaterialRepository(
        impl: StudyMaterialRepositoryImpl
    ): StudyMaterialRepository

    @Binds
    @Singleton
    abstract fun bindQueryLogRepository(
        impl: QueryLogRepositoryImpl
    ): QueryLogRepository

    @Binds
    @Singleton
    abstract fun bindSubjectRepository(
        impl: SubjectRepositoryImpl
    ): SubjectRepository

    @Binds
    @Singleton
    abstract fun bindFolderCommentRepository(
        impl: FolderCommentRepositoryImpl
    ): FolderCommentRepository

    @Binds
    @Singleton
    abstract fun bindAnnouncementsRepository(
        impl: AnnouncementsRepositoryImpl
    ): AnnouncementsRepository

    @Binds
    @Singleton
    abstract fun bindSupabaseSyncRepository(
        impl: SupabaseSyncRepositoryImpl
    ): SupabaseSyncRepository

    @Binds
    @Singleton
    abstract fun bindWorkspaceCleaner(
        impl: LocalWorkspaceCleaner
    ): WorkspaceCleaner
}
