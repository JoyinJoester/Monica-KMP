package com.monicapass.kmp.presentation

import androidx.compose.runtime.*
import com.monicapass.kmp.providers.backup.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*

class FolderBackupState(private val vault: SecureVaultService, private val service: FolderBackupService,
    private val scope: CoroutineScope, private val onRestore: () -> Unit) {
    data class Review(val item: FolderBackupVersion, val generation: Long, val revision: Long, val records: Int)
    val available get() = service.available
    var config by mutableStateOf(FolderBackupConfig()); private set
    var destination by mutableStateOf<FolderBackupTarget?>(null); private set
    var review by mutableStateOf<Review?>(null); private set
    var busy by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    private var lease = 0L
    private var job: Job? = null
    suspend fun hydrate() { val token = lease; val result = service.load(); if (lease == token && vault.isUnlocked) config = result }
    fun lock() { lease++; job?.cancel(); job = null; config = FolderBackupConfig(); destination = null; review = null; busy = false; failed = false }
    private fun run(block: suspend (Long) -> Unit) {
        if (!available || busy || !vault.isUnlocked) return
        val token = lease; busy = true; failed = false
        job = scope.launch {
            try { block(token); hydrate() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (token == lease) failed = true }
            finally { if (token == lease) { busy = false; job = null } }
        }
    }
    fun choose() = run { token -> val folder = service.choose(); if (token == lease && vault.isUnlocked) destination = folder }
    fun configure(password: String, hours: Int, keep: Int, change: Boolean) = run { token ->
        service.configure(checkNotNull(destination ?: config.target), password, hours, keep, change)
        if (token == lease) destination = null
    }
    fun clearSelection() { destination = null; review = null }
    fun tick(force: Boolean = false) { if (!busy && (config.enabled || force && config.pending != null)) run { service.runDue(force) } }
    fun disable() = run { service.disable() }
    fun leaveUnverified() = run { service.leaveUnverified() }
    fun preview(item: FolderBackupVersion, password: String) = run { token ->
        val g = vault.sessionGeneration; val bytes = service.reviewedBytes(item)
        try {
            val (revision, count) = vault.previewFolderBackup(bytes, password)
            if (token == lease && g == vault.sessionGeneration) review = Review(item, g, revision, count)
        } finally { bytes.fill(0) }
    }
    fun restore(expected: Review, password: String) = run { token ->
        check(token == lease && review == expected && vault.sessionGeneration == expected.generation)
        val bytes = service.reviewedBytes(expected.item)
        try {
            check(vault.restoreEncryptedBackup(bytes, password, expected.generation, expected.revision) == VaultRestoreResult.Success)
            if (token == lease) { review = null; onRestore() }
        } finally { bytes.fill(0) }
    }
}
