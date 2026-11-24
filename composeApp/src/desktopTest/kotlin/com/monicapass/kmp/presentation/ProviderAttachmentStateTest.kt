package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class ProviderAttachmentStateTest {
    @Test fun protectedFileSelectionNeedsSeparatePasswordAndUnknownUploadNeedsNewRecoveryProof() = runBlocking {
        val root = Files.createTempDirectory("monica-provider-attachment-state-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto())
        val server = AttachmentFixtureServer().apply { protect(); loseUploadResponse = true }
        val selected = BitwardenAttachmentRecoveryTest.CONTENT.copyOf()
        val files = object : ExchangeFileGateway by UnavailableExchangeFileGateway {
            override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int) = ExchangeFile("fixture.txt", selected)
        }
        try {
            vault.create(BitwardenAttachmentRecoveryTest.MASTER)
            val saved = SavedBitwardenConnection(server.account, server.snapshot())
            vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(saved)), vault.sessionGeneration, expected = vault.getProviderConnections())
            val state = ProviderWorkspaceState(vault, scope, files, bitwarden = JvmBitwardenVaultService(server), backupPayloads = JvmBackupPayloadStore(File(root, "payloads")))
            state.hydrate(); state.show(); state.openBitwarden(saved); state.settle(); state.selectBitwarden("cipher-1")
            state.revealProtectedBitwarden("remote-fixture-master"); state.settle()
            assertTrue(state.bitwardenDetail!!.protectedEditable)
            state.prepareProtectedBitwardenAttachment("cipher-1", BitwardenAttachmentRecoveryTest.REVISION); state.settle()
            assertTrue(state.protectedAttachmentReady); assertEquals(0, server.allocations)
            state.uploadProtectedBitwardenAttachment("wrong"); state.settle()
            assertEquals(ProviderProblem.AUTHENTICATION, state.problem); assertTrue(state.protectedAttachmentReady)
            assertFalse(state.writeFrozen); assertEquals(0, server.allocations)
            state.uploadProtectedBitwardenAttachment("remote-fixture-master"); state.settle()
            assertEquals(ProviderProblem.UNCERTAIN, state.problem); assertTrue(state.writeFrozen)
            assertFalse(state.protectedAttachmentReady); assertTrue(selected.all { it == 0.toByte() })
            assertTrue(state.attachmentRecoveryRequiresPassword)
            state.recoverBitwardenAttachment(); state.settle(); assertEquals(0, server.downloads)
            state.recoverBitwardenAttachment("wrong"); state.settle(); assertTrue(state.writeFrozen); assertEquals(0, server.downloads)
            state.recoverBitwardenAttachment("remote-fixture-master"); state.settle()
            assertNull(state.problem); assertFalse(state.writeFrozen); assertNull(state.protectedDetail)
            assertTrue(state.connections.pendingBitwardenAttachments.isEmpty())
            assertEquals(1, server.allocations); assertEquals(1, server.uploads); assertEquals(1, server.downloads)
            state.lock(); assertFalse(state.protectedOperationPending)
        } finally { scope.cancel(); vault.close(); removeOwnedAttachmentTestRoot(root) }
    }

    @Test fun lockBeforePickerReturnsWipesItsBytesAndRejectsTheLateSelection() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto())
        val server = AttachmentFixtureServer().apply { protect() }
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>(); val returned = CompletableDeferred<Unit>()
        val selected = BitwardenAttachmentRecoveryTest.CONTENT.copyOf()
        val files = object : ExchangeFileGateway by UnavailableExchangeFileGateway {
            override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile {
                entered.complete(Unit)
                return withContext(NonCancellable) { release.await(); ExchangeFile("fixture.txt", selected).also { returned.complete(Unit) } }
            }
        }
        try {
            vault.create(BitwardenAttachmentRecoveryTest.MASTER)
            val saved = SavedBitwardenConnection(server.account, server.snapshot())
            vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(saved)), vault.sessionGeneration, expected = vault.getProviderConnections())
            val state = ProviderWorkspaceState(vault, scope, files, bitwarden = JvmBitwardenVaultService(server), backupPayloads = object : com.monicapass.kmp.providers.backup.BackupPayloadStore by com.monicapass.kmp.providers.backup.UnavailableBackupPayloadStore { override val available = true })
            state.hydrate(); state.show(); state.openBitwarden(saved); state.settle(); state.selectBitwarden("cipher-1")
            state.revealProtectedBitwarden("remote-fixture-master"); state.settle()
            state.prepareProtectedBitwardenAttachment("cipher-1", BitwardenAttachmentRecoveryTest.REVISION)
            withTimeout(5_000) { entered.await() }; state.lock(); release.complete(Unit)
            withTimeout(5_000) { returned.await(); while (selected.any { it != 0.toByte() }) delay(10) }
            assertFalse(state.protectedAttachmentReady); assertFalse(state.protectedOperationPending); assertNull(state.bitwardenView)
            assertEquals(0, server.allocations)
        } finally { release.complete(Unit); scope.cancel(); vault.close() }
    }
    @Test fun actualStateColdOpenAtomicallyPublishesProvedAttachmentAndReleasesOnlyItsGate() = runBlocking {
        val root = Files.createTempDirectory("monica-provider-attachment-state-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val server = AttachmentFixtureServer().apply { loseUploadResponse = true }
        var vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto())
        val payloads = JvmBackupPayloadStore(File(root, "payloads"))
        val files = object : ExchangeFileGateway by UnavailableExchangeFileGateway {
            override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int) = ExchangeFile("fixture.txt", BitwardenAttachmentRecoveryTest.CONTENT.copyOf())
        }
        try {
            vault.create(BitwardenAttachmentRecoveryTest.MASTER)
            vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(SavedBitwardenConnection(server.account, server.snapshot())), pendingWrites = setOf("unrelated-gate")), vault.sessionGeneration, expected = vault.getProviderConnections())
            var state = ProviderWorkspaceState(vault, scope, files, bitwarden = JvmBitwardenVaultService(server), backupPayloads = payloads)
            state.hydrate(); state.show(); state.openBitwarden(state.connections.bitwarden.single()); state.settle()
            state.addBitwardenAttachment("cipher-1", BitwardenAttachmentRecoveryTest.REVISION); state.settle()
            assertEquals(ProviderProblem.UNCERTAIN, state.problem); assertTrue(state.writeFrozen)
            val original = state.connections.pendingBitwardenAttachments.values.single()
            assertEquals(BitwardenAttachmentPhase.UPLOADING, original.phase)
            state.syncBitwarden(); state.settle(); assertTrue(state.writeFrozen)
            assertEquals(1, server.allocations); assertEquals(1, server.uploads)
            state.lock(); vault.close()
            vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto())
            assertIs<VaultOpenResult.Success>(vault.unlock(BitwardenAttachmentRecoveryTest.MASTER))
            state = ProviderWorkspaceState(vault, scope, files, bitwarden = JvmBitwardenVaultService(server), backupPayloads = payloads)
            state.hydrate(); state.show(); state.openBitwarden(state.connections.bitwarden.single()); state.settle()
            assertTrue(state.attachmentRecoveryAvailable); assertTrue(state.writeFrozen)
            state.recoverBitwardenAttachment(); state.settle()
            assertNull(state.problem); assertFalse(state.writeFrozen)
            val stored = vault.getProviderConnections()
            assertTrue(stored.pendingBitwardenAttachments.isEmpty())
            assertEquals(setOf("unrelated-gate"), stored.pendingWrites)
            assertFalse(stored.bitwarden.single().account.requiresReconciliation)
            assertEquals("fixture.txt", state.bitwardenView!!.ciphers.single().attachments.single().fileName)
            assertFalse(File(root, "payloads/${original.id}.pending").exists())
            assertEquals(1, server.allocations); assertEquals(1, server.uploads)
            val encrypted = File(root, "vault.mkv").readText()
            assertFalse(encrypted.contains("alice@example.test")); assertFalse(encrypted.contains("retained-secret"))
            state.lock()
        } finally { scope.cancel(); vault.close(); removeOwnedAttachmentTestRoot(root) }
    }

    @Test fun backgroundRevokesViewsAndRequestsUntilExplicitResumeWithoutErasingCachedConnections() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto())
        val server = AttachmentFixtureServer()
        try {
            vault.create(BitwardenAttachmentRecoveryTest.MASTER)
            val saved = SavedBitwardenConnection(server.account, server.snapshot())
            vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(saved)), vault.sessionGeneration, expected = vault.getProviderConnections())
            val state = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway, bitwarden = JvmBitwardenVaultService(server))
            state.hydrate(); state.show(); state.openBitwarden(saved); state.settle()
            assertNotNull(state.bitwardenView)
            state.suspendForBackground()
            assertNull(state.bitwardenView); assertNull(state.protectedDetail); assertFalse(state.busy)
            val requests = server.requests.size
            state.openBitwarden(saved); state.settle(); assertNull(state.bitwardenView); assertEquals(requests, server.requests.size)
            assertEquals(saved, vault.getProviderConnections().bitwarden.single())
            state.resumeAfterBackground(); state.hydrate(); state.openBitwarden(saved); state.settle()
            assertEquals("Fixture", state.bitwardenView!!.ciphers.single().name)
            state.lock()
        } finally { scope.cancel(); vault.close() }
    }

    private suspend fun ProviderWorkspaceState.settle() = withTimeout(15_000) { while (busy) delay(10) }
}
