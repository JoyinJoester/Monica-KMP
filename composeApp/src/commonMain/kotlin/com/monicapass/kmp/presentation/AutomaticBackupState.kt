package com.monicapass.kmp.presentation

import androidx.compose.runtime.*
import com.monicapass.kmp.providers.backup.*
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.*

class AutomaticBackupState(private val vault: SecureVaultService, private val service: AutomaticBackupService, private val scope: CoroutineScope) {
    val available get() = service.available
    var config by mutableStateOf(AutomaticBackupConfig())
        private set
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var lease = 0L
    private var job: Job? = null
    suspend fun hydrate() { val token = lease; val value = service.load(); if (token == lease && vault.isUnlocked) config = value }
    fun lock() { lease++; job?.cancel(); job = null; config = AutomaticBackupConfig(); busy = false; failed = false }
    fun configure(account: WebDavAccount, directory: WebDavPath, hours: Int, keep: Int) = launch { service.configure(account, directory, hours, keep); service.load() }
    fun disable() = launch { service.disable(); service.load() }
    fun runNow() = launch { service.runDue(force = true) }
    fun tick() { if (config.enabled && !busy) launch { service.runDue() } }
    private fun launch(action: suspend () -> AutomaticBackupConfig) {
        if (!available || !vault.isUnlocked || busy) return
        val token = lease
        busy = true; failed = false
        job = scope.launch {
            try { val value = action(); if (token == lease && vault.isUnlocked) config = value }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (token == lease && vault.isUnlocked) failed = true }
            finally { if (token == lease) { busy = false; job = null } }
        }
    }
}
