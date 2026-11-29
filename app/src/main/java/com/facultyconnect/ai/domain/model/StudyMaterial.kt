package com.facultyconnect.ai.domain.model

enum class FolderCategory(val displayName: String, val folderDirName: String) {
    UNIT_1("Unit 1", "Unit_1"),
    UNIT_2("Unit 2", "Unit_2"),
    UNIT_3("Unit 3", "Unit_3"),
    UNIT_4("Unit 4", "Unit_4"),
    UNIT_5("Unit 5", "Unit_5"),
    MISCELLANEOUS("Miscellaneous", "Miscellaneous");

    companion object {
        fun fromStorageKey(value: String): FolderCategory {
            return entries.firstOrNull { it.name == value } ?: MISCELLANEOUS
        }
    }
}

data class StudyMaterial(
    val id: String,
    val subjectCode: String,
    val subjectName: String,
    val folderCategory: FolderCategory,
    val title: String,
    val fileName: String,
    val fileExtension: String,
    val mimeType: String,
    val contentBody: String,
    val localUri: String? = null,
    val fileSizeLabel: String = "24 KB",
    val uploadedBy: String,
    val updatedAt: Long,
    val isDownloaded: Boolean = false
)
