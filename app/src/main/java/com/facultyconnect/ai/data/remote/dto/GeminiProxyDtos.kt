package com.facultyconnect.ai.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class GeminiProxyRequest(
    val action: String,
    val model: String? = null,
    val systemPrompt: String? = null,
    val userPrompt: String? = null,
    val temperature: Float? = null,
    val responseMimeType: String? = null,
    val text: String? = null,
    val taskType: String? = null
)

@Serializable
data class GeminiProxyResponse(
    val text: String? = null,
    val values: List<Float> = emptyList(),
    val error: String? = null
)
