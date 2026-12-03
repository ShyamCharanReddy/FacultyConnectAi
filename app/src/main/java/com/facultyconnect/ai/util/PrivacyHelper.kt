package com.facultyconnect.ai.util

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

object PrivacyHelper {
    const val PRIVACY_POLICY_URL =
        "https://github.com/ShyamCharanReddy/FacultyConnectAi/blob/main/PRIVACY_POLICY.md"

    fun openPrivacyPolicy(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, PRIVACY_POLICY_URL.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
