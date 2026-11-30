package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.data.remote.GeminiEmbeddingApi
import com.facultyconnect.ai.data.remote.GeminiProxyApi
import com.facultyconnect.ai.data.remote.dto.ContentEmbedding
import com.facultyconnect.ai.data.remote.dto.EmbeddingRequest
import com.facultyconnect.ai.data.remote.dto.EmbeddingResponse
import com.facultyconnect.ai.data.remote.dto.GeminiProxyRequest
import com.facultyconnect.ai.data.remote.dto.GeminiProxyResponse
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.model.UserRole
import com.facultyconnect.ai.domain.repository.EmbeddingCache
import com.facultyconnect.ai.domain.repository.SessionPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class AiRepositoryImplTest {

    @Test
    fun `proxy routes generateUnitQuizJson and embedText via Supabase Edge Function when JWT and URL exist`() = runTest {
        val fakeProxy = FakeGeminiProxyApi(
            generateTextResult = "[{\"id\":\"q1\"}]",
            embedValues = listOf(3f, 4f)
        )
        val fakeDirectEmbed = FakeGeminiEmbeddingApi()
        val sessionPrefs = InMemorySessionPreferences(accessToken = "user-jwt-123")
        val repo = AiRepositoryImpl(
            apiKey = "",
            geminiEmbeddingApi = fakeDirectEmbed,
            embeddingCache = InMemoryEmbeddingCache(),
            geminiProxyApi = fakeProxy,
            sessionPreferences = sessionPrefs,
            supabaseUrl = "https://demo.supabase.co/",
            supabaseAnonKey = "sb_publishable_demo"
        )

        assertTrue(repo.isApiKeyConfigured)

        val quizRes = repo.generateUnitQuizJson("sys", "quiz prompt").getOrThrow()
        assertTrue(quizRes.isFromRemoteModel)
        assertEquals("[{\"id\":\"q1\"}]", quizRes.text)
        assertEquals("generateContent", fakeProxy.lastRequest?.action)
        assertEquals("Bearer user-jwt-123", fakeProxy.lastAuthHeader)

        val embedRes = repo.embedText("AVL tree rotation", isDocument = true)
        assertTrue(embedRes.isRemote)
        assertEquals(0.6f, embedRes.vector[0], 0.01f)
        assertEquals(0.8f, embedRes.vector[1], 0.01f)
        assertEquals(0, fakeDirectEmbed.callCount)
    }

    @Test
    fun `embedText falls back to direct Gemini API when proxy returns 404`() = runTest {
        val fakeProxy = FakeGeminiProxyApi(errorCode = 404)
        val fakeDirectEmbed = FakeGeminiEmbeddingApi(values = listOf(1f, 0f))
        val sessionPrefs = InMemorySessionPreferences(accessToken = "user-jwt-123")
        val repo = AiRepositoryImpl(
            apiKey = "direct-gemini-key",
            geminiEmbeddingApi = fakeDirectEmbed,
            embeddingCache = InMemoryEmbeddingCache(),
            geminiProxyApi = fakeProxy,
            sessionPreferences = sessionPrefs,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo"
        )

        val embedRes = repo.embedText("Binary search complexity", isDocument = false)
        assertTrue(embedRes.isRemote)
        assertEquals(1, fakeDirectEmbed.callCount)
        assertEquals(1.0f, embedRes.vector[0], 0.001f)
    }

    @Test
    fun `generateAcademicFirstDraft falls back cleanly offline when proxy 404s and no direct key exists`() = runTest {
        val fakeProxy = FakeGeminiProxyApi(errorCode = 404)
        val sessionPrefs = InMemorySessionPreferences(accessToken = "user-jwt-123")
        val repo = AiRepositoryImpl(
            apiKey = "",
            geminiEmbeddingApi = FakeGeminiEmbeddingApi(),
            embeddingCache = InMemoryEmbeddingCache(),
            geminiProxyApi = fakeProxy,
            sessionPreferences = sessionPrefs,
            supabaseUrl = "https://demo.supabase.co",
            supabaseAnonKey = "sb_publishable_demo"
        )

        val chunk = LectureChunk(
            id = "c1",
            courseCode = "CS101",
            lectureTitle = "Unit 1 • Lecture1.pptx",
            content = "Asymptotic notation compares growth rates as n grows large.",
            embedding = listOf(1f, 0f)
        )
        val draft = repo.generateAcademicFirstDraft(
            questionTitle = "Why Big-O drops constants?",
            questionBody = "Explain constant absorption.",
            lectureChunks = listOf(chunk)
        ).getOrThrow()

        assertFalse(draft.isFromRemoteModel)
        assertTrue(draft.text.contains("Unit 1"))
    }

    private class FakeGeminiProxyApi(
        private val generateTextResult: String? = null,
        private val embedValues: List<Float> = emptyList(),
        private val errorCode: Int? = null
    ) : GeminiProxyApi {
        var lastRequest: GeminiProxyRequest? = null
        var lastAuthHeader: String? = null

        override suspend fun invokeProxy(
            bearerAuth: String,
            apiKey: String,
            request: GeminiProxyRequest
        ): Response<GeminiProxyResponse> {
            lastAuthHeader = bearerAuth
            lastRequest = request
            if (errorCode != null) {
                return Response.error(
                    errorCode,
                    "{\"error\":\"Not deployed\"}".toResponseBody("application/json".toMediaType())
                )
            }
            return Response.success(
                GeminiProxyResponse(
                    text = if (request.action == "generateContent") generateTextResult else null,
                    values = if (request.action == "embedContent") embedValues else emptyList()
                )
            )
        }
    }

    private class FakeGeminiEmbeddingApi(
        private val values: List<Float> = listOf(1f, 0f)
    ) : GeminiEmbeddingApi {
        var callCount = 0

        override suspend fun embedContent(apiKey: String, request: EmbeddingRequest): EmbeddingResponse {
            callCount++
            return EmbeddingResponse(embedding = ContentEmbedding(values = values))
        }
    }

    private class InMemoryEmbeddingCache : EmbeddingCache {
        private val store = mutableMapOf<String, List<Float>>()
        override suspend fun getCachedEmbeddings(): Map<String, List<Float>> = store.toMap()
        override suspend fun cacheEmbedding(cacheKey: String, embedding: List<Float>) {
            store[cacheKey] = embedding
        }
    }

    private class InMemorySessionPreferences(
        accessToken: String? = null
    ) : SessionPreferences {
        private val tokenFlow = MutableStateFlow(accessToken)
        override val currentUserIdFlow: Flow<String?> = MutableStateFlow("u1")
        override val userRoleFlow: Flow<UserRole> = MutableStateFlow(UserRole.STUDENT)
        override val accessTokenFlow: Flow<String?> = tokenFlow
        override suspend fun getAccessToken(): String? = tokenFlow.value
        override suspend fun getRefreshToken(): String? = null
        override suspend fun saveSession(userId: String, role: UserRole) = Unit
        override suspend fun saveAuthTokens(accessToken: String?, refreshToken: String?) {
            tokenFlow.value = accessToken
        }
        override suspend fun clearSession() {
            tokenFlow.value = null
        }
    }
}
