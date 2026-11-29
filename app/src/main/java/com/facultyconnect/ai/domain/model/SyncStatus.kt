package com.facultyconnect.ai.domain.model

enum class SyncState(val label: String) {
    LOCAL_OFFLINE("Local Offline Mode"),
    SYNCING("Syncing..."),
    CLOUD_SYNCED("Cloud Synced"),
    SYNC_ERROR("Sync Error")
}

data class SyncStatus(
    val state: SyncState = SyncState.LOCAL_OFFLINE,
    val detail: String = "Offline Room cache active",
    val lastSyncedAtMs: Long? = null
)
