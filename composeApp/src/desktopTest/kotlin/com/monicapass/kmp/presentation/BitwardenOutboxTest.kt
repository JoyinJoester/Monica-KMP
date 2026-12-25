package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

class BitwardenOutboxTest {
    private class Backend : BitwardenVaultService by UnavailableBitwardenVaultService {
        override val available = true
        override val queuedWritesAvailable = true
        val first = BitwardenVaultAccount("first", "https://one.invalid", "https://one.invalid/identity", "https://one.invalid/api",
            "demo@example.invalid", "device", "token", vaultKeyBase64 = "first-test-key")
        val other = first.copy(accountId = "second", vaultUrl = "https://two.invalid", identityUrl = "https://two.invalid/identity",
            apiUrl = "https://two.invalid/api", vaultKeyBase64 = "second-test-key")
        val sent = mutableListOf<Pair<String, String>>()
        var opened = 0
        var offline = false
        override suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView {
            if (offline) throw BitwardenVaultException(BitwardenVaultError.NETWORK)
            return view(account)
        }
        fun view(account: BitwardenVaultAccount) = BitwardenVaultView(account, BitwardenVaultSnapshot(
            account.accountId, account.vaultUrl, account.email, "synthetic encrypted server snapshot", 42), emptyList(), emptyList())
        override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView {
            opened++; return view(account)
        }
        override suspend fun reauthenticate(account: BitwardenVaultAccount, password: String, captchaResponse: String?) =
            if (password == "fixture login") BitwardenVaultLoginResult.Ready(view(account))
            else BitwardenVaultLoginResult.Failure(BitwardenVaultError.AUTHENTICATION)
        override suspend fun submitQueuedCipher(account: BitwardenVaultAccount, intent: BitwardenQueuedCipher,
            beforeSend: suspend (String) -> Unit): BitwardenVaultView {
            if (offline) throw BitwardenVaultException(BitwardenVaultError.NETWORK)
            beforeSend("synthetic encrypted patch")
            sent += account.providerIdentity() to intent.draft.name
            return view(account)
        }
    }
    private suspend fun ProviderWorkspaceState.waitDone() = withTimeout(20_000) { while (busy) delay(5) }
    private suspend fun withWorkspace(block: suspend (SecureVaultService, MemoryVaultStorage, Backend, ProviderWorkspaceState) -> Unit) = coroutineScope {
        val storage = MemoryVaultStorage(); val backend = Backend(); val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val vault = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.Unconfined)
        val state = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway, bitwarden = backend)
        try {
            vault.create("synthetic local master")
            val before = vault.getProviderConnections()
            vault.saveProviderConnections(before.copy(bitwarden = listOf(backend.first, backend.other).map {
                SavedBitwardenConnection(it, backend.view(it).snapshot)
            }), vault.sessionGeneration, before)
            state.hydrate(); state.show()
            block(vault, storage, backend, state)
        } finally { scope.cancel(); state.lock(); vault.lock() }
    }

    @Test fun unsentDraftWithoutPendingWriteProtectsBothRestoreEntrypointsAcrossRestart() = runBlocking {
        withWorkspace { vault, storage, backend, state ->
            val master = "synthetic local master"
            val backup = vault.exportEncryptedBackup()
            val target = vault.importTarget(forRestore = true)
            state.queueBitwardenCipher(backend.first.providerIdentity(), BitwardenVaultCipherDraft(name = "held login"), closed = true)
            state.waitDone()
            val before = storage.read()
            assertTrue(vault.getProviderConnections().pendingWrites.isEmpty())
            assertFalse(state.remoteRestoreEnabled)
            assertFailsWith<ProviderConnectionPendingWriteException> { vault.importTarget(forRestore = true) }
            assertIs<VaultRestoreResult.StorageFailure>(vault.restoreEncryptedBackup(backup, master, target = target))
            assertIs<VaultRestoreResult.StorageFailure>(vault.restoreEncryptedBackup(backup, master))
            assertContentEquals(before, storage.read())
            state.lock()
            vault.lock()
            val reopened = SecureVaultService(storage, JvmVaultCrypto())
            try {
                assertEquals(VaultOpenResult.Success, reopened.unlock(master))
                assertEquals("held login", reopened.getProviderConnections().bitwardenOutbox.single().draft.name)
                assertTrue(backend.sent.isEmpty())
            } finally { reopened.close() }
        }
    }

    @Test fun unopenedAccountStagesWithoutReadingCiphersAndOnlySameAccountPasswordLoginCanUploadAfterColdUnlock() = runBlocking {
        withWorkspace { vault, storage, backend, state ->
            val identity = backend.first.providerIdentity()
            val draft = BitwardenVaultCipherDraft(name = "held login", values = mapOf("password" to "unique offline synthetic value"))
            state.queueBitwardenCipher(identity, draft, closed = true); state.waitDone()
            assertNull(state.problem); assertEquals(0, backend.opened); assertTrue(backend.sent.isEmpty())
            assertFalse(storage.bytes!!.decodeToString().contains("unique offline synthetic value"))
            state.forget("bitwarden:$identity"); state.waitDone()
            assertEquals(ProviderProblem.UNCERTAIN, state.problem)
            state.lock(); vault.lock(); vault.unlock("synthetic local master"); state.hydrate(); state.show()
            assertEquals(draft, vault.getProviderConnections().bitwardenOutbox.single().draft)
            state.openBitwarden(state.connections.bitwarden.single { it.account == backend.other }); state.waitDone()
            state.reauthenticateBitwarden("fixture login"); state.waitDone()
            assertTrue(backend.sent.isEmpty())
            state.home(); state.openBitwarden(state.connections.bitwarden.single { it.account == backend.first }); state.waitDone()
            state.flushBitwardenQueue(); state.waitDone(); assertTrue(backend.sent.isEmpty())
            state.reauthenticateBitwarden("wrong"); state.waitDone(); assertTrue(backend.sent.isEmpty())
            state.reauthenticateBitwarden("fixture login"); state.waitDone()
            assertNull(state.problem); assertEquals(listOf(identity to "held login"), backend.sent)
            assertTrue(vault.getProviderConnections().bitwardenOutbox.isEmpty()); assertTrue(vault.getProviderConnections().pendingWrites.isEmpty())
        }
    }

    @Test fun inspectingAnOfflineQueueAfterReconnectingDoesNotUploadTheDraft() = runBlocking {
        withWorkspace { _, _, backend, state ->
            val identity = backend.first.providerIdentity()
            assertEquals(2, state.sourceTiles().map { it.name }.distinct().size)
            state.openBitwarden(state.connections.bitwarden.first()); state.waitDone()
            backend.offline = true
            state.queueBitwardenCipher(identity, BitwardenVaultCipherDraft(name = "Waiting")); state.waitDone()
            assertEquals(ProviderProblem.FAILED, state.problem)
            assertEquals(BitwardenSyncStage.UPLOAD, state.syncIssue?.stage)
            assertFalse(state.syncIssue!!.retryable)
            state.home()
            backend.offline = false
            state.showBitwardenQueue(state.connections.bitwarden.single { it.account.providerIdentity() == identity })
            state.waitDone()
            assertEquals("bitwarden:$identity", state.requestedQueue)
            assertTrue(backend.sent.isEmpty())
            assertEquals("Waiting", state.connections.bitwardenOutbox.single().draft.name)
            backend.offline = true
            state.beginBitwardenPageRefresh()
            withTimeout(5_000) { while (state.syncIssue == null || state.bitwardenRefreshing) delay(5) }
            assertTrue(state.syncIssue!!.retryable)
            backend.offline = false
            state.retryBitwardenRefresh()
            withTimeout(5_000) { while (state.syncIssue != null || state.bitwardenRefreshing) delay(5) }
            assertTrue(backend.sent.isEmpty())
            assertEquals("Waiting", state.connections.bitwardenOutbox.single().draft.name)
            state.flushBitwardenQueue(); state.waitDone()
            assertEquals(listOf(identity to "Waiting"), backend.sent)
        }
    }

    @Test fun offlinePreflightLeavesCancelableDraftAndAccountPreferenceSurvivesReopen() = runBlocking {
        withWorkspace { vault, _, backend, state ->
            val identity = backend.first.providerIdentity()
            state.openBitwarden(state.connections.bitwarden.first()); state.waitDone()
            backend.offline = true
            state.queueBitwardenCipher(identity, BitwardenVaultCipherDraft(name = "First")); state.waitDone()
            assertEquals(ProviderProblem.FAILED, state.problem)
            assertNull(vault.getProviderConnections().bitwardenOutbox.single().wirePatch)
            assertTrue(vault.getProviderConnections().pendingWrites.isEmpty())
            state.autoUploadBitwarden(false); state.waitDone()
            backend.offline = false
            state.queueBitwardenCipher(identity, BitwardenVaultCipherDraft(name = "Second")); state.waitDone()
            state.discardUnsentBitwarden(state.connections.bitwardenOutbox.first().operationId); state.waitDone()
            state.home(); state.openBitwarden(state.connections.bitwarden.single { it.account.providerIdentity() == identity }); state.waitDone()
            assertTrue(backend.sent.isEmpty())
            state.flushBitwardenQueue(); state.waitDone()
            assertNull(state.problem); assertEquals(listOf(identity to "Second"), backend.sent)
            assertEquals(setOf(identity), vault.getProviderConnections().bitwardenManualUpload)
        }
    }
}
