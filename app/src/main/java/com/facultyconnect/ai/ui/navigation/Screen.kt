package com.facultyconnect.ai.ui.navigation

import android.net.Uri

sealed class Screen(val route: String) {
    data object Auth : Screen("auth")
    data object StudentAsk : Screen("student/ask")
    data object StudentMaterials : Screen(
        "student/materials?subjectCode={subjectCode}&folderCategory={folderCategory}&materialTitle={materialTitle}"
    ) {
        const val baseRoute: String = "student/materials"

        fun createRoute(
            subjectCode: String? = null,
            folderCategory: String? = null,
            materialTitle: String? = null
        ): String {
            val params = buildList {
                if (!subjectCode.isNullOrBlank()) add("subjectCode=${Uri.encode(subjectCode)}")
                if (!folderCategory.isNullOrBlank()) add("folderCategory=${Uri.encode(folderCategory)}")
                if (!materialTitle.isNullOrBlank()) add("materialTitle=${Uri.encode(materialTitle)}")
            }
            return if (params.isEmpty()) baseRoute else "$baseRoute?${params.joinToString("&")}"
        }
    }
    data object QuestionDetail : Screen("student/question/{questionId}") {
        fun createRoute(questionId: String): String =
            "student/question/${Uri.encode(questionId)}"
    }
    data object FacultyInbox : Screen("faculty/inbox")
    data object FacultyMaterials : Screen("faculty/materials")
    data object ReplyReview : Screen("faculty/review/{questionId}") {
        fun createRoute(questionId: String): String =
            "faculty/review/${Uri.encode(questionId)}"
    }
    data object StruggleReport : Screen("faculty/struggle-report/{subjectCode}") {
        fun createRoute(subjectCode: String): String =
            "faculty/struggle-report/${Uri.encode(subjectCode)}"
    }
    data object Announcements : Screen("announcements")
}
