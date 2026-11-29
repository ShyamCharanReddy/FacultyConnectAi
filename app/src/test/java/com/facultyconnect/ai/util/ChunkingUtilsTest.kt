package com.facultyconnect.ai.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkingUtilsTest {

    @Test
    fun `chunkText returns empty list for blank text`() {
        assertTrue(ChunkingUtils.chunkText("   \n\t ").isEmpty())
    }

    @Test
    fun `chunkText keeps short notes in single chunk`() {
        val text = "Big-O ignores constant factors as input grows toward infinity."
        val chunks = ChunkingUtils.chunkText(text, chunkSize = 650, overlap = 100)
        assertEquals(1, chunks.size)
        assertEquals(text, chunks.first().text)
        assertEquals(0, chunks.first().index)
    }

    @Test
    fun `chunkText splits long lecture text into overlapping bounded chunks`() {
        val sentence = "Balanced binary search trees maintain logarithmic height across insertions and deletions. "
        val longText = buildString {
            repeat(30) { append(sentence) }
        }

        val chunks = ChunkingUtils.chunkText(longText, chunkSize = 650, overlap = 100)

        assertTrue(chunks.size >= 4)
        chunks.forEachIndexed { idx, chunk ->
            assertEquals(idx, chunk.index)
            assertTrue(chunk.text.length <= 650)
            assertTrue(chunk.text.isNotBlank())
        }
        // Adjacent chunks should overlap in character positions.
        for (i in 1 until chunks.size) {
            assertTrue(chunks[i].charStart < chunks[i - 1].charEnd)
        }
    }
}
