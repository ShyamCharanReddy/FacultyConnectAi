package com.facultyconnect.ai.domain.usecase

import com.facultyconnect.ai.domain.model.LectureChunk
import com.facultyconnect.ai.domain.repository.LectureRepository
import com.facultyconnect.ai.util.runSuspendCatching
import javax.inject.Inject

/**
 * Ingests lecture slides or notes, chunks them (500–800 chars, 100-char overlap),
 * embeds each chunk, and persists them in Room for local RAG search.
 */
class IngestLectureNotesUseCase @Inject constructor(
    private val lectureRepository: LectureRepository
) {
    suspend operator fun invoke(
        courseCode: String,
        lectureTitle: String,
        rawNotes: String
    ): Result<List<LectureChunk>> = runSuspendCatching {
        require(courseCode.isNotBlank()) { "Course code cannot be empty" }
        require(lectureTitle.isNotBlank()) { "Lecture title cannot be empty" }
        require(rawNotes.isNotBlank()) { "Lecture notes cannot be empty" }
        lectureRepository.ingestLectureNotes(
            courseCode = courseCode.trim().uppercase(),
            lectureTitle = lectureTitle.trim(),
            rawNotes = rawNotes.trim()
        )
    }
}
