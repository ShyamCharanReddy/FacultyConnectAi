package com.facultyconnect.ai.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentTextExtractorTest {

    @Test
    fun `extractPptxText extracts naturally ordered multi-slide XML runs`() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            // Write slides out of numeric order (slide10, slide2, slide1) to verify natural sort
            zip.putNextEntry(ZipEntry("ppt/slides/slide10.xml"))
            zip.write(
                """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp><p:txBody>
                    <a:p><a:r><a:t>Conclusion and Summary</a:t></a:r></a:p>
                  </p:txBody></p:sp></p:spTree></p:cSld>
                </p:sld>
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("ppt/slides/slide2.xml"))
            zip.write(
                """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp><p:txBody>
                    <a:p><a:r><a:t>AVL</a:t></a:r><a:r><a:t>Rotations</a:t></a:r></a:p>
                    <a:p><a:r><a:t>Balance factor stays in {-1, 0, +1}</a:t></a:r></a:p>
                  </p:txBody></p:sp></p:spTree></p:cSld>
                </p:sld>
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("ppt/slides/slide1.xml"))
            zip.write(
                """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp><p:txBody>
                    <a:p><a:r><a:t>CS101 Trees Overview</a:t></a:r></a:p>
                  </p:txBody></p:sp></p:spTree></p:cSld>
                </p:sld>
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
        }

        val extracted = DocumentTextExtractor.extractFromStream(
            inputStream = ByteArrayInputStream(baos.toByteArray()),
            mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            fileName = "Lecture_Trees.pptx"
        )

        val idx1 = extracted.indexOf("Slide 1:")
        val idx2 = extracted.indexOf("Slide 2:")
        val idx10 = extracted.indexOf("Slide 10:")
        assertTrue(idx1 >= 0 && idx2 > idx1 && idx10 > idx2)
        assertTrue(extracted.contains("CS101 Trees Overview"))
        assertTrue(extracted.contains("AVL Rotations"))
        assertTrue(extracted.contains("Balance factor stays in {-1, 0, +1}"))
        assertTrue(extracted.contains("Conclusion and Summary"))
    }

    @Test
    fun `extractDocxText extracts word paragraphs from DocumentBinaryGenerator and custom docx`() {
        val generatedDocx = DocumentBinaryGenerator.generateDocxBytes(
            title = "Jetpack Compose UDF",
            subtitle = "CSE226 Unit 1",
            bodyText = "State flows down from ViewModel.\nEvents flow up from Composables."
        )

        val extracted = DocumentTextExtractor.extractFromStream(
            inputStream = ByteArrayInputStream(generatedDocx),
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            fileName = "Compose_Notes.docx"
        )

        assertTrue(extracted.contains("Jetpack Compose UDF"))
        assertTrue(extracted.contains("State flows down from ViewModel."))
        assertTrue(extracted.contains("Events flow up from Composables."))
    }

    @Test
    fun `extractPdfText handles generated PDFs and FlateDecode compressed streams`() {
        val generatedPdf = DocumentBinaryGenerator.generatePdfBytes(
            title = "Asymptotic Big-O",
            subtitle = "CS101 Unit 1",
            bodyText = "Binary search halves the search interval in O(log n) steps."
        )
        val extractedGenerated = DocumentTextExtractor.extractFromStream(
            inputStream = ByteArrayInputStream(generatedPdf),
            mimeType = "application/pdf",
            fileName = "BigO.pdf"
        )
        assertTrue(extractedGenerated.contains("Page 1:"))
        assertTrue(extractedGenerated.contains("Asymptotic Big-O"))
        assertTrue(extractedGenerated.contains("Binary search halves the search interval"))

        // Build minimal PDF containing a FlateDecode compressed content stream
        val contentOp = "BT /F1 12 Tf 50 700 Td (Gradient Descent Minimizes Loss) Tj ET"
        val compressed = ByteArrayOutputStream().also { out ->
            DeflaterOutputStream(out).use { it.write(contentOp.toByteArray(Charsets.ISO_8859_1)) }
        }.toByteArray()
        val pdfBytes = buildList<Byte> {
            addAll("%PDF-1.4\n1 0 obj << /Length ${compressed.size} /Filter /FlateDecode >>\nstream\n".toByteArray(Charsets.ISO_8859_1).toList())
            addAll(compressed.toList())
            addAll("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1).toList())
        }.toByteArray()

        val extractedFlate = DocumentTextExtractor.extractFromStream(
            inputStream = ByteArrayInputStream(pdfBytes),
            mimeType = "application/pdf",
            fileName = "ML_Compressed.pdf"
        )
        assertTrue(extractedFlate.contains("Page 1:"))
        assertTrue(extractedFlate.contains("Gradient Descent Minimizes Loss"))
    }

    @Test
    fun `malformed streams do not throw and plain text respects max character cap`() {
        val corruptBytes = byteArrayOf(0x50, 0x4B, 0x00, 0x11, 0x22, 0x33)
        val corruptPptx = DocumentTextExtractor.extractFromStream(
            inputStream = ByteArrayInputStream(corruptBytes),
            mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            fileName = "Broken.pptx"
        )
        assertEquals("", corruptPptx)

        val oversizedText = "A".repeat(DocumentTextExtractor.MAX_EXTRACTED_CHARS + 500)
        val capped = DocumentTextExtractor.extractFromStream(
            inputStream = ByteArrayInputStream(oversizedText.toByteArray()),
            mimeType = "text/plain",
            fileName = "Huge.txt"
        )
        assertEquals(DocumentTextExtractor.MAX_EXTRACTED_CHARS, capped.length)
    }
}
