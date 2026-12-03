package com.facultyconnect.ai.di

import com.facultyconnect.ai.BuildConfig
import com.facultyconnect.ai.data.remote.GeminiEmbeddingApi
import com.facultyconnect.ai.data.remote.GeminiProxyApi
import com.facultyconnect.ai.data.remote.SupabaseAccountApi
import com.facultyconnect.ai.data.remote.SupabaseAuthApi
import com.facultyconnect.ai.data.remote.SupabaseRestApi
import com.facultyconnect.ai.data.repository.SupabaseSyncRepositoryImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/"
    private const val OFFLINE_SUPABASE_PLACEHOLDER_URL = "https://offline.supabase.local/"

    @Provides
    @Named("supabaseUrl")
    fun provideSupabaseUrl(): String =
        SupabaseSyncRepositoryImpl.normalizeSupabaseUrl(BuildConfig.SUPABASE_URL)

    @Provides
    @Named("supabaseAnonKey")
    fun provideSupabaseAnonKey(): String = BuildConfig.SUPABASE_ANON_KEY.trim()

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }
        return OkHttpClient.Builder()
            .addInterceptor(loggingInterceptor)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(
        okHttpClient: OkHttpClient,
        json: Json
    ): Retrofit {
        return Retrofit.Builder()
            .baseUrl(GEMINI_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Provides
    @Singleton
    fun provideGeminiEmbeddingApi(retrofit: Retrofit): GeminiEmbeddingApi {
        return retrofit.create(GeminiEmbeddingApi::class.java)
    }

    @Provides
    @Singleton
    @Named("supabaseRetrofit")
    fun provideSupabaseRetrofit(
        okHttpClient: OkHttpClient,
        json: Json,
        @Named("supabaseUrl") supabaseUrl: String
    ): Retrofit {
        val normalizedUrl = SupabaseSyncRepositoryImpl.normalizeSupabaseUrl(supabaseUrl)
        val isAllowedUrl = normalizedUrl.startsWith("https://") ||
            (BuildConfig.DEBUG && normalizedUrl.startsWith("http://"))
        val baseUrl = if (isAllowedUrl) {
            "$normalizedUrl/"
        } else {
            OFFLINE_SUPABASE_PLACEHOLDER_URL
        }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Provides
    @Singleton
    fun provideSupabaseRestApi(
        @Named("supabaseRetrofit") retrofit: Retrofit
    ): SupabaseRestApi {
        return retrofit.create(SupabaseRestApi::class.java)
    }

    @Provides
    @Singleton
    fun provideSupabaseAuthApi(
        @Named("supabaseRetrofit") retrofit: Retrofit
    ): SupabaseAuthApi {
        return retrofit.create(SupabaseAuthApi::class.java)
    }

    @Provides
    @Singleton
    fun provideGeminiProxyApi(
        @Named("supabaseRetrofit") retrofit: Retrofit
    ): GeminiProxyApi {
        return retrofit.create(GeminiProxyApi::class.java)
    }

    @Provides
    @Singleton
    fun provideSupabaseAccountApi(
        @Named("supabaseRetrofit") retrofit: Retrofit
    ): SupabaseAccountApi {
        return retrofit.create(SupabaseAccountApi::class.java)
    }
}
