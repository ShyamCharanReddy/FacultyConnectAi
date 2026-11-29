package com.facultyconnect.ai.data.local

import androidx.room.TypeConverter
import com.facultyconnect.ai.domain.model.QuestionStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Room type converters for Float embedding vectors, cited source lists, and QuestionStatus enums.
 */
class Converters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromFloatList(value: List<Float>): String {
        if (value.isEmpty()) return ""
        return value.joinToString(separator = ",")
    }

    @TypeConverter
    fun toFloatList(value: String): List<Float> {
        if (value.isBlank()) return emptyList()
        return value.split(",").mapNotNull { it.trim().toFloatOrNull() }
    }

    @TypeConverter
    fun fromStringList(value: List<String>): String {
        return json.encodeToString(value)
    }

    @TypeConverter
    fun toStringList(value: String): List<String> {
        if (value.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(value) }.getOrDefault(emptyList())
    }

    @TypeConverter
    fun fromQuestionStatus(status: QuestionStatus): String = status.name

    @TypeConverter
    fun toQuestionStatus(value: String): QuestionStatus {
        return QuestionStatus.entries.firstOrNull { it.name == value }
            ?: QuestionStatus.PENDING_REVIEW
    }
}
