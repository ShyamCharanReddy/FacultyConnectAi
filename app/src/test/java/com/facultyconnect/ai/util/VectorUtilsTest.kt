package com.facultyconnect.ai.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class VectorUtilsTest {

    @Test
    fun `cosineSimilarity returns 1 for identical FloatArray vectors`() {
        val v = floatArrayOf(1f, 2f, 3f)
        assertEquals(1.0f, VectorUtils.cosineSimilarity(v, v), 1e-5f)
    }

    @Test
    fun `cosineSimilarity returns 0 for orthogonal List vectors`() {
        val a = listOf(1f, 0f, 0f)
        val b = listOf(0f, 1f, 0f)
        assertEquals(0.0f, VectorUtils.cosineSimilarity(a, b), 1e-5f)
    }

    @Test
    fun `cosineSimilarity returns -1 for opposite vectors`() {
        val a = floatArrayOf(3f, -4f)
        val b = floatArrayOf(-3f, 4f)
        assertEquals(-1.0f, VectorUtils.cosineSimilarity(a, b), 1e-5f)
    }

    @Test
    fun `cosineSimilarity returns 0 for empty or mismatched vectors`() {
        assertEquals(0.0f, VectorUtils.cosineSimilarity(floatArrayOf(), floatArrayOf()), 1e-5f)
        assertEquals(0.0f, VectorUtils.cosineSimilarity(listOf(1f, 2f), listOf(1f)), 1e-5f)
    }

    @Test
    fun `normalize produces unit length vector`() {
        val normalized = VectorUtils.normalize(listOf(3f, 4f))
        val magnitude = sqrt(normalized.sumOf { (it * it).toDouble() }).toFloat()
        assertEquals(1.0f, magnitude, 1e-5f)
        assertEquals(0.6f, normalized[0], 1e-5f)
        assertEquals(0.8f, normalized[1], 1e-5f)
    }

    @Test
    fun `generateDeterministicEmbedding produces 768-dim unit vector and high similarity for matching text`() {
        val v1 = VectorUtils.generateDeterministicEmbedding("Why do we drop constants in Big-O notation?")
        val v2 = VectorUtils.generateDeterministicEmbedding("Why do we drop constants in Big-O notation?")
        val v3 = VectorUtils.generateDeterministicEmbedding("Photosynthesis in chloroplasts and ATP synthesis")

        assertEquals(768, v1.size)
        assertEquals(1.0f, VectorUtils.cosineSimilarity(v1, v2), 1e-5f)
        assertTrue(VectorUtils.cosineSimilarity(v1, v3) < 0.5f)
        assertTrue(VectorUtils.generateDeterministicEmbedding("   ").all { it == 0.0f })
    }

    @Test
    fun `cosineSimilarity rejects NaN or Infinite inputs and clamps result to finite range`() {
        assertEquals(0.0f, VectorUtils.cosineSimilarity(listOf(Float.NaN, 1f), listOf(1f, 1f)), 1e-5f)
        assertEquals(0.0f, VectorUtils.cosineSimilarity(floatArrayOf(Float.POSITIVE_INFINITY, 1f), floatArrayOf(1f, 1f)), 1e-5f)
        val sim = VectorUtils.cosineSimilarity(listOf(1e20f, 1e20f), listOf(1e20f, 1e20f))
        assertTrue(sim.isFinite() && sim in -1.0f..1.0f)
    }
}
