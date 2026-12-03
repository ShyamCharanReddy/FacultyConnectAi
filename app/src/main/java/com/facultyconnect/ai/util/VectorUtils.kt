package com.facultyconnect.ai.util

import kotlin.math.sqrt

object VectorUtils {
    /**
     * Computes the cosine similarity between two FloatArray vectors.
     * Returns a float value between -1.0 and 1.0 (or 0.0 for empty/mismatched sizes).
     */
    fun cosineSimilarity(vectorA: FloatArray, vectorB: FloatArray): Float {
        if (vectorA.size != vectorB.size || vectorA.isEmpty()) return 0.0f
        var dotProduct = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in vectorA.indices) {
            val a = vectorA[i]
            val b = vectorB[i]
            if (!a.isFinite() || !b.isFinite()) return 0.0f
            val ad = a.toDouble()
            val bd = b.toDouble()
            dotProduct += ad * bd
            normA += ad * ad
            normB += bd * bd
        }
        val denominator = sqrt(normA) * sqrt(normB)
        if (denominator <= 0.0 || !denominator.isFinite()) return 0.0f
        return (dotProduct / denominator).toFloat().coerceIn(-1.0f, 1.0f)
    }

    /**
     * Overload for List<Float> cosine similarity computation.
     */
    fun cosineSimilarity(vectorA: List<Float>, vectorB: List<Float>): Float {
        if (vectorA.size != vectorB.size || vectorA.isEmpty()) return 0.0f
        var dotProduct = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in vectorA.indices) {
            val a = vectorA[i]
            val b = vectorB[i]
            if (!a.isFinite() || !b.isFinite()) return 0.0f
            val ad = a.toDouble()
            val bd = b.toDouble()
            dotProduct += ad * bd
            normA += ad * ad
            normB += bd * bd
        }
        val denominator = sqrt(normA) * sqrt(normB)
        if (denominator <= 0.0 || !denominator.isFinite()) return 0.0f
        return (dotProduct / denominator).toFloat().coerceIn(-1.0f, 1.0f)
    }

    /**
     * Computes the dot product of two equal-length List<Float> vectors.
     * For L2-normalized vectors, dotProduct equals cosine similarity.
     */
    fun dotProduct(vectorA: List<Float>, vectorB: List<Float>): Float {
        if (vectorA.size != vectorB.size || vectorA.isEmpty()) return 0.0f
        var sum = 0.0f
        for (i in vectorA.indices) {
            sum += vectorA[i] * vectorB[i]
        }
        return sum
    }

    /**
     * Normalizes a float vector to unit length (L2 norm).
     */
    fun normalize(vector: FloatArray): FloatArray {
        var norm = 0.0f
        for (v in vector) {
            norm += v * v
        }
        val length = sqrt(norm.toDouble()).toFloat()
        if (length == 0.0f) return vector
        return FloatArray(vector.size) { i -> vector[i] / length }
    }

    /**
     * Normalizes a List<Float> vector to unit length (L2 norm).
     */
    fun normalize(vector: List<Float>): List<Float> {
        if (vector.isEmpty()) return vector
        var norm = 0.0f
        for (v in vector) {
            norm += v * v
        }
        val length = sqrt(norm.toDouble()).toFloat()
        if (length == 0.0f) return vector
        return vector.map { it / length }
    }

    /**
     * Generates a deterministic normalized 768-dimensional float embedding
     * from text for offline fallback and unit testing.
     */
    fun generateDeterministicEmbedding(text: String, dimension: Int = 768): List<Float> {
        val array = FloatArray(dimension)
        if (text.isBlank()) return array.toList()

        val tokens = text.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        for (token in tokens) {
            val hash = token.hashCode()
            val baseIdx = Math.floorMod(hash, dimension)
            for (step in 0 until 5) {
                val idx = (baseIdx + step * 31) % dimension
                array[idx] += 1.0f / (step + 1)
            }
        }

        // Also add character trigrams for substring and fuzzy matching
        val cleaned = text.lowercase().replace(Regex("\\s+"), " ")
        if (cleaned.length >= 3) {
            for (i in 0 until cleaned.length - 2) {
                val tri = cleaned.substring(i, i + 3)
                val triHash = tri.hashCode()
                val idx = Math.floorMod(triHash, dimension)
                array[idx] += 0.5f
            }
        }

        return normalize(array).toList()
    }
}
