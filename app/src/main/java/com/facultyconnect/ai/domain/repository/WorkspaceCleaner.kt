package com.facultyconnect.ai.domain.repository

interface WorkspaceCleaner {
    suspend fun clearOnLogout()
}
