package com.monicapass.kmp.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class DefaultSyncStatusStore : SyncStatusStore {
    private val state = MutableStateFlow<Map<SyncKey, SyncTaskStatus>>(emptyMap())

    override val statuses: Flow<Map<SyncKey, SyncTaskStatus>> = state
    override fun observe(key: SyncKey): Flow<SyncTaskStatus?> = statuses.map { it[key] }
    override fun snapshot(): Map<SyncKey, SyncTaskStatus> = state.value
    override suspend fun update(status: SyncTaskStatus) = state.update { it + (status.key to status) }
    override suspend fun clear(key: SyncKey) = state.update { it - key }
}
