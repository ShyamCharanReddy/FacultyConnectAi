package com.facultyconnect.ai.di

import com.facultyconnect.ai.BuildConfig
import com.google.ai.client.generativeai.GenerativeModel
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AiModule {

    @Provides
    @Named("geminiApiKey")
    fun provideGeminiApiKey(): String = BuildConfig.GEMINI_API_KEY

    @Provides
    @Named("facultyInviteCode")
    fun provideFacultyInviteCode(): String = BuildConfig.FACULTY_INVITE_CODE

    @Provides
    @Singleton
    fun provideDefaultGenerativeModel(
        @Named("geminiApiKey") apiKey: String
    ): GenerativeModel {
        return GenerativeModel(
            modelName = "gemini-2.5-flash",
            apiKey = apiKey
        )
    }
}
