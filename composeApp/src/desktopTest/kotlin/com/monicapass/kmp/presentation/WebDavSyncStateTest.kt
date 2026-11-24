package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.nio.file.Files
import kotlin.test.*

class WebDavSyncStateTest {
    @Test fun actualHttpPublishesCreateOnlyEncryptedVersionAndRevalidatesBeforeLocalMerge() = runBlocking {
        LoopbackDav().use { dav ->
            val directory = Files.createTempDirectory("monica-sync-state-").toFile()
            val first = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            val storage = MemoryVaultStorage()
            val second = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
            val store = JvmBackupPayloadStore(directory)
            val a = ProviderWorkspaceState(first, this, UnavailableExchangeFileGateway, backupPayloads = store, backupClock = { 10 })
            val b = ProviderWorkspaceState(second, this, UnavailableExchangeFileGateway, backupPayloads = store, backupClock = { 20 })
            try {
                first.create("Synthetic-sync-password")
                first.upsert(VaultEntry("id", "Synthetic account", "user", "base"))
                val seed = first.exportEncryptedBackup(); second.restoreEncryptedBackup(seed, "Synthetic-sync-password"); seed.fill(0)
                first.upsert(first.getAll().single().copy(password = "remote-secret"))
                val account = WebDavAccount(dav.endpoint, "fixture", "synthetic-dav-secret", allowInsecureHttp = true)
                a.hydrate(); a.connectWebDav("Loopback", account); a.settle()
                a.publishSyncVersion(); a.settle(); assertNull(a.problem); assertFalse(a.writeFrozen)
                assertEquals(1, dav.requests.count { it.method == "PUT" })
                assertEquals("*", dav.requests.single { it.method == "PUT" }.header("If-None-Match"))
                assertTrue(dav.requests.none { it.method in setOf("DELETE", "MOVE") })
                val path = dav.files.keys.single(); val original = dav.files.getValue(path)
                assertFalse(original.bytes.decodeToString().contains("remote-secret"))
                b.hydrate(); b.connectWebDav("Loopback", account); b.settle()
                val entry = WebDavEntry(WebDavPath(path.removePrefix("/dav/")), path.substringAfterLast('/'), false)
                b.previewSync(entry); b.settle(); assertNotNull(b.syncReview)
                val before = storage.bytes!!.copyOf()
                dav.files[path] = original.copy(bytes = original.bytes.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() })
                b.applySync(setOf("password:id")); b.settle(); assertNotNull(b.problem); assertContentEquals(before, storage.bytes)
                dav.files[path] = original
                b.clearMaintenance(); b.previewSync(entry); b.settle(); b.applySync(setOf("password:id")); b.settle()
                assertNull(b.problem); assertEquals("remote-secret", second.getAll().single().password)
                assertContentEquals(original.bytes, dav.files.getValue(path).bytes)
                val recovery = second.getMaintenanceRecovery().single()
                // A fresh file store instance must recover the authenticated pre-merge version.
                val coldStore = JvmBackupPayloadStore(directory).maintenance
                val review = second.previewMaintenanceRecovery(recovery.id, coldStore)
                second.applyMaintenanceRecovery(review, setOf("password:id"), coldStore)
                assertEquals("base", second.getAll().single().password)
            } finally { a.lock(); b.lock(); first.close(); second.close(); directory.deleteRecursively() }
        }
    }
    @Test fun uncertainPublishStaysFrozenAcrossRestartAndBackgroundClearsPreview() = runBlocking {
        val storage = MemoryVaultStorage(); val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        val memory = MemoryDav().apply { uncertain = true }
        val directory = Files.createTempDirectory("monica-sync-uncertain-").toFile()
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { memory }, backupPayloads = JvmBackupPayloadStore(directory))
        try {
            vault.create("Synthetic-sync-password"); vault.upsert(VaultEntry("id", "Account", "u", "p"))
            state.hydrate(); state.connectWebDav("Synthetic", WebDavAccount("https://example.invalid", "", "")); state.settle()
            state.publishSyncVersion(); state.settle(); assertTrue(state.writeFrozen)
            state.publishSyncVersion(); state.settle(); assertEquals(1, memory.creates)
            val saved = state.connections.webDav.single()
            state.lock(); vault.lock(); vault.unlock("Synthetic-sync-password"); state.hydrate(); state.openWebDav(saved); state.settle()
            assertTrue(state.writeFrozen)
            state.acknowledgeReviewedWrites(); state.settle(); assertFalse(state.writeFrozen)
            val entry = state.webDavEntries.single()
            state.previewSync(entry); state.settle(); assertNotNull(state.syncReview)
            state.suspendForBackground(); assertNull(state.syncReview); assertFalse(state.maintenanceVisible)
        } finally { state.lock(); vault.close(); directory.deleteRecursively() }
    }
    private suspend fun ProviderWorkspaceState.settle() { withTimeout(15_000) { while (busy) delay(5) } }
}
