package com.facultyconnect.ai.util

import com.facultyconnect.ai.domain.model.FolderCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CitationParserTest {

    @Test
    fun `parses 3-segment chatbot citation into subject, folder, and title`() {
        val parsed = CitationParser.parse("CS101 • Unit 2 • Lecture1_Complexity_Slides.pptx")!!
        assertEquals("CS101", parsed.subjectCode)
        assertEquals(FolderCategory.UNIT_2, parsed.folderCategory)
        assertEquals("Lecture1_Complexity_Slides.pptx", parsed.materialTitle)
    }

    @Test
    fun `parses 2-segment answer citation using fallback subject code`() {
        val parsed = CitationParser.parse(
            label = "Unit 3 • Room_Hilt_Guide.pdf",
            fallbackSubjectCode = "cs302"
        )!!
        assertEquals("CS302", parsed.subjectCode)
        assertEquals(FolderCategory.UNIT_3, parsed.folderCategory)
        assertEquals("Room_Hilt_Guide.pdf", parsed.materialTitle)
    }

    @Test
    fun `parses single material label safely`() {
        val parsed = CitationParser.parse("AVL_Trees_Notes.md", fallbackSubjectCode = "CS201")!!
        assertEquals("CS201", parsed.subjectCode)
        assertNull(parsed.folderCategory)
        assertEquals("AVL_Trees_Notes.md", parsed.materialTitle)
    }

    @Test
    fun `3-segment label whose first segment is not a subject code preserves fallbackSubjectCode`() {
        val parsed = CitationParser.parse(
            label = "Unit 1 • Sorting • Intro Slides.pptx",
            fallbackSubjectCode = "CS101"
        )!!
        assertEquals("CS101", parsed.subjectCode)
        assertEquals(FolderCategory.UNIT_1, parsed.folderCategory)
        assertEquals("Sorting • Intro Slides.pptx", parsed.materialTitle)
    }
}
