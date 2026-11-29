package com.facultyconnect.ai.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class DocumentBinaryGeneratorTest {

    @Test
    fun `generatePdfBytes emits valid PDF-1_4 structure with xref and EOF`() {
        val bytes = DocumentBinaryGenerator.generatePdfBytes(
            title = "Unit 2: Trees & AVL (LL/RR)",
            subtitle = "CS101 • Data Structures",
            bodyText = "AVL trees keep balance factor in {-1, 0, +1}.\n".repeat(45)
        )
        val text = bytes.toString(Charsets.US_ASCII)

        assertTrue(text.startsWith("%PDF-1.4\n"))
        assertTrue(text.contains("xref\n"))
        assertTrue(text.contains("trailer\n"))
        assertTrue(text.contains("startxref\n"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("Unit 2: Trees & AVL \\(LL/RR\\)"))
    }

    @Test
    fun `generatePptxBytes emits valid OOXML zip with slides containing lecture text`() {
        val bytes = DocumentBinaryGenerator.generatePptxBytes(
            title = "Lecture 1: Big-O & Complexity",
            subtitle = "CS101 • Unit 1",
            bodyText = "Asymptotic growth ignores constants.\nO(n log n) merge sort beats O(n^2)."
        )

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        assertTrue("[Content_Types].xml" in entries)
        assertTrue("_rels/.rels" in entries)
        assertTrue("ppt/presentation.xml" in entries)
        assertTrue("ppt/slides/slide1.xml" in entries)
        assertTrue("ppt/slides/slide2.xml" in entries)
        assertTrue(entries["ppt/slides/slide1.xml"]!!.contains("Big-O &amp; Complexity"))
        assertTrue(entries["ppt/slides/slide2.xml"]!!.contains("Asymptotic growth ignores constants."))
    }
}
