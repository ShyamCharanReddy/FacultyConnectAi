package com.facultyconnect.ai.util

import com.facultyconnect.ai.domain.model.FolderCategory

data class CitationReference(
    val subjectCode: String?,
    val folderCategory: FolderCategory?,
    val materialTitle: String
)

object CitationParser {

    private val SUBJECT_CODE_REGEX = Regex("^[A-Z]{2,8}\\d{2,4}[A-Z]?$")

    fun parse(
        label: String,
        fallbackSubjectCode: String? = null
    ): CitationReference? {
        val parts = label.split("•")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (parts.isEmpty()) return null

        val cleanFallback = fallbackSubjectCode?.trim()?.uppercase()?.takeIf { it.isNotBlank() }

        return when (parts.size) {
            1 -> CitationReference(
                subjectCode = cleanFallback,
                folderCategory = null,
                materialTitle = parts[0]
            )
            2 -> {
                val folder = resolveFolder(parts[0])
                if (folder != null) {
                    CitationReference(
                        subjectCode = cleanFallback,
                        folderCategory = folder,
                        materialTitle = parts[1]
                    )
                } else {
                    val subjectCandidate = parts[0].uppercase()
                    if (SUBJECT_CODE_REGEX.matches(subjectCandidate)) {
                        CitationReference(
                            subjectCode = subjectCandidate,
                            folderCategory = null,
                            materialTitle = parts[1]
                        )
                    } else {
                        CitationReference(
                            subjectCode = cleanFallback,
                            folderCategory = null,
                            materialTitle = parts.joinToString(" • ")
                        )
                    }
                }
            }
            else -> {
                val firstUpper = parts[0].uppercase()
                val folderFirst = resolveFolder(parts[0])
                when {
                    SUBJECT_CODE_REGEX.matches(firstUpper) -> CitationReference(
                        subjectCode = firstUpper,
                        folderCategory = resolveFolder(parts[1]),
                        materialTitle = parts.drop(2).joinToString(" • ")
                    )
                    folderFirst != null -> CitationReference(
                        subjectCode = cleanFallback,
                        folderCategory = folderFirst,
                        materialTitle = parts.drop(1).joinToString(" • ")
                    )
                    else -> CitationReference(
                        subjectCode = cleanFallback,
                        folderCategory = null,
                        materialTitle = parts.joinToString(" • ")
                    )
                }
            }
        }
    }

    private fun resolveFolder(value: String): FolderCategory? =
        FolderCategory.entries.firstOrNull {
            it.displayName.equals(value, ignoreCase = true) ||
                it.name.equals(value, ignoreCase = true)
        }
}
