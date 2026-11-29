package com.facultyconnect.ai

import android.app.Application
import com.facultyconnect.ai.domain.repository.SeedSynchronizer
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class FacultyConnectApplication : Application() {

    @Inject
    lateinit var seedSynchronizer: SeedSynchronizer

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            seedSynchronizer.ensureReady()
        }
    }
}
