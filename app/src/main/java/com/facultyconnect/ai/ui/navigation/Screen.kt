package com.facultyconnect.ai.ui.navigation

import android.net.Uri

sealed class Screen(val route: String) {
    data object Auth : Screen("auth")
    data object StudentAsk : Screen("student/ask")
    data object StudentMaterials : Screen("student/materials")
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
