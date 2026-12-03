package com.facultyconnect.ai.data.repository

import com.facultyconnect.ai.BuildConfig
import com.facultyconnect.ai.data.local.UserPreferencesManager
import com.facultyconnect.ai.data.remote.GeminiEmbeddingApi
import com.facultyconnect.ai.data.remote.GeminiProxyApi
import com.facultyconnect.ai.data.remote.TokenRefreshManager
import com.facultyconnect.ai.data.remote.dto.EmbeddingContent
import com.facultyconnect.ai.data.remote.dto.EmbeddingPart
import com.facultyconnect.ai.data.remote.dto.EmbeddingRequest
import com.facultyconnect.ai.data.remote.dto.GeminiProxyRequest
import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.repository.AiRepository
import com.facultyconnect.ai.domain.repository.EmbeddingCache
import com.facultyconnect.ai.domain.repository.EmbeddingResult
import com.facultyconnect.ai.domain.repository.EmbeddingSpaces
import com.facultyconnect.ai.domain.repository.GeneratedTextResult
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.util.VectorUtils
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import com.google.ai.client.generativeai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Collections
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class AiRepositoryImpl @Inject constructor(
    @param:Named("geminiApiKey") private val apiKey: String,
    private val geminiEmbeddingApi: GeminiEmbeddingApi,
    private val embeddingCache: EmbeddingCache,
    private val geminiProxyApi: GeminiProxyApi,
    private val sessionPreferences: SessionPreferences,
    private val tokenRefreshManager: TokenRefreshManager?,
    @param:Named("supabaseUrl") private val supabaseUrl: String,
    @param:Named("supabaseAnonKey") private val supabaseAnonKey: String
) : AiRepository {

    constructor(
        apiKey: String,
        geminiEmbeddingApi: GeminiEmbeddingApi,
        embeddingCache: EmbeddingCache,
        geminiProxyApi: GeminiProxyApi,
        sessionPreferences: SessionPreferences,
        supabaseUrl: String,
        supabaseAnonKey: String
    ) : this(
        apiKey = apiKey,
        geminiEmbeddingApi = geminiEmbeddingApi,
        embeddingCache = embeddingCache,
        geminiProxyApi = geminiProxyApi,
        sessionPreferences = sessionPreferences,
        tokenRefreshManager = null,
        supabaseUrl = supabaseUrl,
        supabaseAnonKey = supabaseAnonKey
    )

    constructor(
        apiKey: String,
        geminiEmbeddingApi: GeminiEmbeddingApi,
        preferencesManager: UserPreferencesManager
    ) : this(
        apiKey = apiKey,
        geminiEmbeddingApi = geminiEmbeddingApi,
        embeddingCache = preferencesManager,
        geminiProxyApi = NoOpGeminiProxyApi,
        sessionPreferences = preferencesManager,
        tokenRefreshManager = null,
        supabaseUrl = "",
        supabaseAnonKey = ""
    )

    private val normalizedSupabaseUrl: String
        get() = SupabaseSyncRepositoryImpl.normalizeSupabaseUrl(supabaseUrl)

    private val isSupabaseProxyConfigured: Boolean
        get() = (normalizedSupabaseUrl.startsWith("https://") ||
            (BuildConfig.DEBUG && normalizedSupabaseUrl.startsWith("http://"))) &&
            supabaseAnonKey.isNotBlank()

    override val isApiKeyConfigured: Boolean
        get() = apiKey.isNotBlank() || isSupabaseProxyConfigured

    private val memoryRemoteCache: MutableMap<String, List<Float>> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, List<Float>>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Float>>?): Boolean =
                    size > MAX_MEMORY_CACHE_ENTRIES
            }
        )

    private val memoryOfflineCache: MutableMap<String, List<Float>> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, List<Float>>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Float>>?): Boolean =
                    size > MAX_MEMORY_CACHE_ENTRIES
            }
        )

    private val cacheLoadMutex = Mutex()
    @Volatile
    private var loadedPersistedCache = false

    override suspend fun embedText(text: String, isDocument: Boolean): EmbeddingResult =
        withContext(Dispatchers.IO) {
            val normalizedText = normalizeKey(text)
            if (normalizedText.isBlank()) {
                return@withContext EmbeddingResult(
                    vector = List(768) { 0f },
                    isRemote = false
                )
            }

            if (isApiKeyConfigured) {
                val remoteVector = tryRemoteEmbedOnly(normalizedText, isDocument)
                if (remoteVector != null) {
                    return@withContext EmbeddingResult(
                        vector = remoteVector,
                        isRemote = true,
                        space = EmbeddingSpaces.REMOTE_GEMINI
                    )
                }
            }

            val fallback = memoryOfflineCache.getOrPut(normalizedText) {
                VectorUtils.generateDeterministicEmbedding(normalizedText)
            }
            EmbeddingResult(
                vector = fallback,
                isRemote = false,
                space = EmbeddingSpaces.LOCAL_TRIGRAM
            )
        }

    override suspend fun embedForSpace(
        text: String,
        expectRemote: Boolean,
        isDocument: Boolean
    ): EmbeddingResult = withContext(Dispatchers.IO) {
        if (!expectRemote) {
            val normalizedText = normalizeKey(text)
            if (normalizedText.isBlank()) {
                return@withContext EmbeddingResult(
                    vector = List(768) { 0f },
                    isRemote = false,
                    space = EmbeddingSpaces.LOCAL_TRIGRAM
                )
            }
            val fallback = memoryOfflineCache.getOrPut(normalizedText) {
                VectorUtils.generateDeterministicEmbedding(normalizedText)
            }
            return@withContext EmbeddingResult(
                vector = fallback,
                isRemote = false,
                space = EmbeddingSpaces.LOCAL_TRIGRAM
            )
        }
        embedText(text, isDocument)
    }

    override suspend fun tryRemoteEmbedOnly(text: String, isDocument: Boolean): List<Float>? =
        withContext(Dispatchers.IO) {
            if (!isApiKeyConfigured) return@withContext null
            val normalizedText = normalizeKey(text)
            if (normalizedText.isBlank()) return@withContext null

            ensurePersistedCacheLoaded()

            val cacheKey = "${if (isDocument) "doc" else "qry"}:$normalizedText"
            memoryRemoteCache[cacheKey]?.let { return@withContext it }

            return@withContext try {
                val proxyVector = tryEmbedViaEdgeProxy(normalizedText, isDocument)
                if (proxyVector != null) {
                    memoryRemoteCache[cacheKey] = proxyVector
                    embeddingCache.cacheEmbedding(cacheKey, proxyVector)
                    return@withContext proxyVector
                }

                if (apiKey.isBlank()) return@withContext null

                val response = geminiEmbeddingApi.embedContent(
                    apiKey = apiKey,
                    request = EmbeddingRequest(
                        model = "models/text-embedding-004",
                        content = EmbeddingContent(
                            parts = listOf(EmbeddingPart(text = normalizedText))
                        ),
                        taskType = if (isDocument) "RETRIEVAL_DOCUMENT" else "RETRIEVAL_QUERY"
                    )
                )
                val normalized = VectorUtils.normalize(response.embedding.values)
                if (normalized.isNotEmpty()) {
                    memoryRemoteCache[cacheKey] = normalized
                    embeddingCache.cacheEmbedding(cacheKey, normalized)
                    normalized
                } else {
                    null
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
        }

    override suspend fun generateAcademicFirstDraft(
        questionTitle: String,
        questionBody: String,
        lectureChunks: List<LectureChunk>
    ): Result<GeneratedTextResult> = withContext(Dispatchers.IO) {
        val contextBlock = if (lectureChunks.isEmpty()) {
            "No matching lecture excerpts found."
        } else {
            lectureChunks.joinToString("\n\n") { chunk ->
                "[${chunk.lectureTitle}]\n${chunk.content}"
            }
        }

        val systemPrompt = buildString {
            append("You are an academic teaching assistant. Answer the student's question concisely using only the lecture excerpts provided below. ")
            append("Cite the lecture title. If the context does not contain the answer, explicitly state that faculty clarification is needed.")
            append("\n\nContext:\n")
            append(contextBlock)
        }

        val userPrompt = buildString {
            append("Question Title: ").append(questionTitle.trim())
            if (questionBody.isNotBlank()) {
                append("\nDetails: ").append(questionBody.trim())
            }
        }

        if (isApiKeyConfigured) {
            val remoteText = tryGenerateWithFlashFallback(systemPrompt, userPrompt)
            if (remoteText != null) {
                return@withContext Result.success(
                    GeneratedTextResult(text = remoteText, isFromRemoteModel = true)
                )
            }
        }

        // Graceful offline / unconfigured-key fallback grounded directly in Room-retrieved lecture excerpts.
        val offlineFallback = buildGroundedOfflineDraft(
            questionTitle = questionTitle,
            lectureChunks = lectureChunks,
            apiKeyMissing = !isApiKeyConfigured
        )
        Result.success(
            GeneratedTextResult(text = offlineFallback, isFromRemoteModel = false)
        )
    }

    override suspend fun refineFacultyDraft(
        questionTitle: String,
        questionBody: String,
        currentDraft: String,
        instruction: String,
        lectureChunks: List<LectureChunk>
    ): Result<GeneratedTextResult> = withContext(Dispatchers.IO) {
        val contextBlock = lectureChunks.joinToString("\n\n") { chunk ->
            "[${chunk.lectureTitle}]\n${chunk.content}"
        }

        val systemPrompt = buildString {
            append("You are assisting a university professor in refining an answer to a student question. ")
            append("Keep the response accurate, supportive, and grounded in the provided lecture notes when applicable.")
            if (contextBlock.isNotBlank()) {
                append("\n\nLecture Context:\n").append(contextBlock)
            }
        }

        val userPrompt = """
            Student Question: $questionTitle
            $questionBody

            Current Draft:
            $currentDraft

            Refinement Instruction: $instruction

            Return only the updated reply text ready to send to the student.
        """.trimIndent()

        if (isApiKeyConfigured) {
            val remoteText = tryGenerateWithFlashFallback(systemPrompt, userPrompt)
            if (remoteText != null) {
                return@withContext Result.success(
                    GeneratedTextResult(text = remoteText, isFromRemoteModel = true)
                )
            }
        }

        val offlineRefined = applyOfflineDraftRefinement(currentDraft, instruction)
        Result.success(
            GeneratedTextResult(text = offlineRefined, isFromRemoteModel = false)
        )
    }

    override suspend fun generateStruggleReportAnalysis(
        systemPrompt: String,
        analyticsPrompt: String
    ): Result<GeneratedTextResult> = generateJsonFromFlash(systemPrompt, analyticsPrompt)

    override suspend fun generateUnitQuizJson(
        systemPrompt: String,
        quizPrompt: String
    ): Result<GeneratedTextResult> = generateJsonFromFlash(systemPrompt, quizPrompt)

    private suspend fun generateJsonFromFlash(
        systemPrompt: String,
        userPrompt: String
    ): Result<GeneratedTextResult> = withContext(Dispatchers.IO) {
        if (isApiKeyConfigured) {
            val remoteText = tryGenerateWithFlashFallback(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                jsonMode = true
            )
            if (remoteText != null) {
                return@withContext Result.success(
                    GeneratedTextResult(text = remoteText, isFromRemoteModel = true)
                )
            }
        }
        Result.success(
            GeneratedTextResult(text = "", isFromRemoteModel = false)
        )
    }

    private suspend fun tryGenerateWithFlashFallback(
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean = false
    ): String? {
        val proxyText = tryGenerateViaEdgeProxy(systemPrompt, userPrompt, jsonMode)
        if (proxyText != null) {
            return proxyText
        }
        if (apiKey.isBlank()) return null

        val config = if (jsonMode) {
            generationConfig {
                temperature = 0.35f
                responseMimeType = "application/json"
            }
        } else {
            null
        }
        for (modelName in FLASH_MODEL_CANDIDATES) {
            try {
                val model = GenerativeModel(
                    modelName = modelName,
                    apiKey = apiKey,
                    generationConfig = config,
                    systemInstruction = content { text(systemPrompt) }
                )
                val response = model.generateContent(userPrompt)
                val text = response.text?.trim()
                if (!text.isNullOrBlank()) {
                    return text
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Try the next Flash model candidate or fall back cleanly offline.
            }
        }
        return null
    }

    private suspend fun tryGenerateViaEdgeProxy(
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean
    ): String? {
        if (!isSupabaseProxyConfigured) return null
        val jwt = sessionPreferences.getAccessToken()?.takeIf { it.isNotBlank() } ?: return null
        val request = GeminiProxyRequest(
            action = "generateContent",
            model = FLASH_MODEL_CANDIDATES.first(),
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = if (jsonMode) 0.35f else null,
            responseMimeType = if (jsonMode) "application/json" else null
        )
        return try {
            var response = geminiProxyApi.invokeProxy(
                bearerAuth = "Bearer $jwt",
                apiKey = supabaseAnonKey,
                request = request
            )
            if (response.code() == 401 && tokenRefreshManager != null) {
                val refreshed = tokenRefreshManager.refreshAccessToken(jwt)
                if (refreshed != null) {
                    response = geminiProxyApi.invokeProxy(
                        bearerAuth = "Bearer $refreshed",
                        apiKey = supabaseAnonKey,
                        request = request
                    )
                }
            }
            if (response.isSuccessful) {
                response.body()?.text?.trim()?.takeIf { it.isNotBlank() }
            } else {
                // 404 (not deployed) or upstream error falls back cleanly to direct API / offline
                null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun tryEmbedViaEdgeProxy(text: String, isDocument: Boolean): List<Float>? {
        if (!isSupabaseProxyConfigured) return null
        val jwt = sessionPreferences.getAccessToken()?.takeIf { it.isNotBlank() } ?: return null
        val request = GeminiProxyRequest(
            action = "embedContent",
            model = "models/text-embedding-004",
            text = text,
            taskType = if (isDocument) "RETRIEVAL_DOCUMENT" else "RETRIEVAL_QUERY"
        )
        return try {
            var response = geminiProxyApi.invokeProxy(
                bearerAuth = "Bearer $jwt",
                apiKey = supabaseAnonKey,
                request = request
            )
            if (response.code() == 401 && tokenRefreshManager != null) {
                val refreshed = tokenRefreshManager.refreshAccessToken(jwt)
                if (refreshed != null) {
                    response = geminiProxyApi.invokeProxy(
                        bearerAuth = "Bearer $refreshed",
                        apiKey = supabaseAnonKey,
                        request = request
                    )
                }
            }
            if (response.isSuccessful) {
                val rawValues = response.body()?.values.orEmpty()
                VectorUtils.normalize(rawValues).takeIf { it.isNotEmpty() }
            } else {
                null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun ensurePersistedCacheLoaded() {
        if (loadedPersistedCache) return
        cacheLoadMutex.withLock {
            if (!loadedPersistedCache) {
                val persisted = embeddingCache.getCachedEmbeddings()
                memoryRemoteCache.putAll(persisted)
                loadedPersistedCache = true
            }
        }
    }

    private fun buildGroundedOfflineDraft(
        questionTitle: String,
        lectureChunks: List<LectureChunk>,
        apiKeyMissing: Boolean
    ): String {
        if (lectureChunks.isEmpty()) {
            return "No matching lecture notes were found locally for \"$questionTitle\". Faculty clarification is needed."
        }
        val topChunk = lectureChunks.first()
        val citations = lectureChunks.map { it.lectureTitle }.distinct().joinToString("; ")
        val modeNote = if (apiKeyMissing) {
            "(Offline mode — connect & sign in for live AI responses)"
        } else {
            "(Offline cached preview — network unavailable)"
        }
        return buildString {
            append("Based on **${topChunk.lectureTitle}**:\n\n")
            append(topChunk.content)
            append("\n\nCited Lecture Sources: $citations")
            append("\n\n$modeNote")
        }
    }

    private fun applyOfflineDraftRefinement(currentDraft: String, instruction: String): String {
        val cleanDraft = currentDraft.trim()
        val lower = instruction.lowercase()
        return when {
            "concise" in lower || "shorter" in lower -> {
                val sentences = cleanDraft.split(Regex("(?<=[.!?])\\s+"))
                val shortened = sentences.take(2).joinToString(" ").ifBlank { cleanDraft }
                shortened
            }
            "hw2" in lower || "homework" in lower -> {
                if ("HW2" in cleanDraft) cleanDraft
                else "$cleanDraft\n\nPlease also review Homework 2 (HW2) for worked examples reinforcing this concept."
            }
            "office hours" in lower -> {
                if ("office hours" in cleanDraft.lowercase()) cleanDraft
                else "$cleanDraft\n\nIf anything remains unclear, please stop by during upcoming office hours so we can walk through it together."
            }
            else -> "$cleanDraft\n\n[Faculty note: $instruction]"
        }
    }

    private fun normalizeKey(text: String): String {
        return text.trim().replace(Regex("\\s+"), " ")
    }

    companion object {
        private const val MAX_MEMORY_CACHE_ENTRIES = 256
        private val FLASH_MODEL_CANDIDATES = listOf(
            "gemini-2.5-flash",
            "gemini-1.5-flash"
        )

        private object NoOpGeminiProxyApi : GeminiProxyApi {
            override suspend fun invokeProxy(
                bearerAuth: String,
                apiKey: String,
                request: GeminiProxyRequest
            ) = retrofit2.Response.success(
                com.facultyconnect.ai.data.remote.dto.GeminiProxyResponse()
            )
        }
    }
}
