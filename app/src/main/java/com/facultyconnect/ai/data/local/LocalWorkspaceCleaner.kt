package com.facultyconnect.ai.data.local

import android.content.Context
import com.facultyconnect.ai.data.sync.CloudSyncWorker
import com.facultyconnect.ai.domain.repository.WorkspaceCleaner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalWorkspaceCleaner @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appDatabase: AppDatabase,
    private val userPreferencesManager: UserPreferencesManager
) : WorkspaceCleaner {

    override suspend fun clearOnLogout() {
        CloudSyncWorker.cancelPeriodicSync(context)
        userPreferencesManager.clearAllUserPreferences()
        withContext(Dispatchers.IO) {
            File(context.filesDir, "comment_images").deleteRecursively()
            appDatabase.clearAllTables()
        }
    }
}
