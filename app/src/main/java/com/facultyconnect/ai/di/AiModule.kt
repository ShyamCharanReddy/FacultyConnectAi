package com.facultyconnect.ai.di

import com.facultyconnect.ai.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named

@Module
@InstallIn(SingletonComponent::class)
object AiModule {

    @Provides
    @Named("geminiApiKey")
    fun provideGeminiApiKey(): String = BuildConfig.GEMINI_API_KEY

    @Provides
    @Named("facultyInviteCode")
    fun provideFacultyInviteCode(): String = BuildConfig.FACULTY_INVITE_CODE
}
