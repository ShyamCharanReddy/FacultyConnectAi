package com.facultyconnect.ai.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.facultyconnect.ai.domain.repository.SessionPreferences
import com.facultyconnect.ai.domain.repository.SupabaseSyncRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.firstOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit

@HiltWorker
class CloudSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val supabaseSyncRepository: SupabaseSyncRepository,
    private val sessionPreferences: SessionPreferences
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!supabaseSyncRepository.isConfigured) {
            return Result.success()
        }
        val activeUserId = sessionPreferences.currentUserIdFlow.firstOrNull()
        val accessToken = sessionPreferences.getAccessToken()
        if (activeUserId.isNullOrBlank() || accessToken.isNullOrBlank()) {
            return Result.success()
        }

        val syncOutcome = supabaseSyncRepository.syncNow()
        return syncOutcome.fold(
            onSuccess = { Result.success() },
            onFailure = { error ->
                val isRetryable = error is IOException ||
                    error is retrofit2.HttpException ||
                    error.message?.contains("HTTP 5") == true ||
                    error.message?.contains("HTTP 429") == true
                if (isRetryable) Result.retry() else Result.failure()
            }
        )
    }

    companion object {
        const val UNIQUE_PERIODIC_SYNC_WORK = "faculty_connect_periodic_cloud_sync"

        fun enqueuePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<CloudSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_SYNC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancelPeriodicSync(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_SYNC_WORK)
        }
    }
}
