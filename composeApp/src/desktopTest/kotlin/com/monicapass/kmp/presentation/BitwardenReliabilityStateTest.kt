package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.send.BitwardenTwoFactorChallenge
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class BitwardenReliabilityStateTest {
    private class Backend : BitwardenVaultService by UnavailableBitwardenVaultService {
        override val available = true
        var account = BitwardenVaultAccount("same-id", "https://example.invalid", "https://example.invalid/identity", "https://example.invalid/api", "synthetic@example.invalid", "device", "access", vaultKeyBase64 = "original-synthetic-key")
        val cipher = BitwardenVaultCipher("protected", 1, "", "", null, false, 1, emptyMap(), emptyList(), emptyList(), emptyList(), "revision", readOnlyReason = BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED)
        fun view(auth: BitwardenVaultAccount = account, time: Long = 1) = BitwardenVaultView(auth, BitwardenVaultSnapshot(auth.accountId, auth.vaultUrl, auth.email, "synthetic-encrypted-$time", time), listOf(cipher), emptyList())
        var syncCount = 0
        var syncFailure: BitwardenVaultError? = null
        var syncGate: CompletableDeferred<Unit>? = null
        var requireReauthOnSync = false
        var proofGate: CompletableDeferred<Unit>? = null
        var challenge = false
        var reauthGate: CompletableDeferred<Unit>? = null
        var cancelled = false
        override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) = BitwardenVaultLoginResult.Ready(view())
        override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot) = view(account).copy(snapshot = snapshot)
        override suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView {
            syncCount++
            syncFailure?.let { throw BitwardenVaultException(it) }
            if (requireReauthOnSync) throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION, account.copy(requiresReauthentication = true))
            syncGate?.let { withContext(NonCancellable) { it.await() } }
            return view(account.copy(requiresReconciliation = false), 2)
        }
        override suspend fun reauthenticate(account: BitwardenVaultAccount, password: String, captchaResponse: String?): BitwardenVaultLoginResult {
            reauthGate?.let { withContext(NonCancellable) { it.await() } }
            return if (challenge) BitwardenVaultLoginResult.ChallengeRequired(BitwardenTwoFactorChallenge("pending-reauth", listOf(0), false))
                else BitwardenVaultLoginResult.Ready(view(this.account))
        }
        override suspend fun submitTwoFactor(pendingSessionId: String, code: String, provider: Int, remember: Boolean) = BitwardenVaultLoginResult.Ready(view(account))
        override fun cancelLogin(pendingSessionId: String) { cancelled = true }
        override suspend fun revealProtectedCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, password: String): BitwardenVaultCipher {
            proofGate?.let { withContext(NonCancellable) { it.await() } }
            return cipher.copy(name = "Verified synthetic", values = mapOf("password" to "protected-secret"), readOnlyReason = BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED)
        }
    }
    private suspend fun TestScope.fixture(block: suspend TestScope.(ProviderWorkspaceState, Backend, SecureVaultService) -> Unit) {
        val backend = Backend()
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.Unconfined)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val state = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway, bitwarden = backend)
        try {
            vault.create("local-synthetic-master"); state.hydrate(); state.show()
            state.loginBitwarden(backend.account.vaultUrl, backend.account.email, "remote-synthetic-master"); runCurrent()
            assertFalse(state.busy); assertNull(state.problem)
            block(state, backend, vault)
        } finally { state.lock(); scope.cancel(); vault.close() }
    }

    @Test fun pageDelayAndLeaseReplacementRefreshOnlyTheCurrentVisibleAccount() = runTest { fixture { state, backend, _ ->
        val first = state.beginBitwardenPageRefresh()
        advanceTimeBy(1_199); runCurrent(); assertEquals(0, backend.syncCount)
        val second = state.beginBitwardenPageRefresh(); state.endBitwardenPageRefresh(first)
        advanceTimeBy(1_199); runCurrent(); assertEquals(0, backend.syncCount)
        advanceTimeBy(1); runCurrent(); assertEquals(1, backend.syncCount)
        assertEquals(2, state.bitwardenView!!.snapshot.syncedAtEpochMillis)
        state.endBitwardenPageRefresh(second)
        val hidden = state.beginBitwardenPageRefresh(); state.hide()
        advanceTimeBy(1_200); runCurrent(); assertEquals(1, backend.syncCount)
        state.endBitwardenPageRefresh(hidden)
        val cancelled = state.beginBitwardenPageRefresh(inMonica = true)
        advanceTimeBy(800); state.endBitwardenPageRefresh(cancelled)
        advanceTimeBy(1_200); runCurrent(); assertEquals(1, backend.syncCount)
        state.beginBitwardenPageRefresh(inMonica = true)
        advanceTimeBy(1_200); runCurrent(); assertEquals(2, backend.syncCount)
    } }

    @Test fun periodicRefreshPausesOnFailureAndStopsWithTheForegroundLease() = runTest { fixture { state, backend, _ ->
        val owner = state.beginBitwardenPageRefresh(periodic = true)
        advanceTimeBy(1_200); runCurrent(); assertEquals(1, backend.syncCount)
        advanceTimeBy(118_800); runCurrent(); assertEquals(2, backend.syncCount)
        backend.syncFailure = BitwardenVaultError.NETWORK
        advanceTimeBy(120_000); runCurrent(); assertEquals(3, backend.syncCount)
        advanceTimeBy(240_000); runCurrent(); assertEquals(3, backend.syncCount)
        backend.syncFailure = null
        state.retryBitwardenRefresh(); runCurrent(); assertEquals(4, backend.syncCount)
        advanceTimeBy(120_000); runCurrent(); assertEquals(5, backend.syncCount)
        state.endBitwardenPageRefresh(owner)
        advanceTimeBy(240_000); runCurrent(); assertEquals(5, backend.syncCount)
        state.beginBitwardenPageRefresh(periodic = true); state.suspendForBackground()
        advanceTimeBy(240_000); runCurrent(); assertEquals(5, backend.syncCount)
    } }

    @Test fun refreshRetryRetainsTheCacheAndRespectsPageAndAccountChanges() = runTest { fixture { state, backend, vault ->
        backend.syncFailure = BitwardenVaultError.NETWORK
        val original = vault.getProviderConnections().bitwarden.single().snapshot
        val lease = state.beginBitwardenPageRefresh()
        advanceTimeBy(1_200); runCurrent()
        assertEquals(BitwardenSyncIssue(BitwardenSyncStage.REFRESH, BitwardenVaultError.NETWORK), state.syncIssue)
        assertEquals(original, vault.getProviderConnections().bitwarden.single().snapshot)
        backend.syncFailure = BitwardenVaultError.INVALID_RESPONSE
        state.retryBitwardenRefresh(); runCurrent()
        assertEquals(BitwardenVaultError.INVALID_RESPONSE, state.syncIssue?.cause)
        backend.syncFailure = null
        state.retryBitwardenRefresh(); runCurrent()
        assertNull(state.syncIssue); assertNull(state.problem); assertFalse(state.bitwardenRefreshing)
        assertEquals(2L, vault.getProviderConnections().bitwarden.single().snapshot.syncedAtEpochMillis)
        state.endBitwardenPageRefresh(lease)
        backend.syncFailure = BitwardenVaultError.NETWORK
        state.syncBitwarden(); runCurrent(); assertTrue(state.syncIssue!!.retryable)
        state.home(); state.retryBitwardenRefresh(); runCurrent()
        assertEquals(4, backend.syncCount); assertNull(state.syncIssue)
    } }

    @Test fun lateRefreshAfterNavigationCannotReplaceTheEncryptedCacheOrReopenPage() = runTest { fixture { state, backend, vault ->
        val original = state.connections
        backend.syncGate = CompletableDeferred()
        state.beginBitwardenPageRefresh(); advanceTimeBy(1_200); runCurrent()
        assertTrue(state.bitwardenRefreshing); assertEquals(1, backend.syncCount)
        state.home(); backend.syncGate!!.complete(Unit); runCurrent()
        assertNull(state.bitwardenView); assertEquals(ProviderPage.CONNECTIONS, state.page)
        assertEquals(original, vault.getProviderConnections()); assertFalse(state.bitwardenRefreshing)
    } }

    @Test fun refreshAndReauthenticationPreserveColdUncertainWriteAndOriginalAccount() = runTest { fixture { state, backend, vault ->
        val saved = state.connections.bitwarden.single()
        val pendingKey = state.activeKey
        vault.saveProviderConnections(state.connections.copy(pendingWrites = setOf(pendingKey)), vault.sessionGeneration, expected = vault.getProviderConnections())
        state.lock(); state.hydrate(); state.show(); state.openBitwarden(saved); runCurrent()
        state.beginBitwardenPageRefresh(); advanceTimeBy(1_200); runCurrent()
        assertTrue(state.writeFrozen); assertTrue(state.connections.bitwarden.single().account.requiresReconciliation)
        assertEquals(setOf(pendingKey), vault.getProviderConnections().pendingWrites)
        state.reauthenticateBitwarden("synthetic"); runCurrent(); assertTrue(state.writeFrozen)
        backend.account = backend.account.copy(vaultKeyBase64 = "different-key")
        val before = vault.getProviderConnections()
        state.reauthenticateBitwarden("synthetic"); runCurrent()
        assertNotNull(state.problem); assertEquals(before, vault.getProviderConnections())
        assertEquals("original-synthetic-key", state.bitwardenView!!.account.vaultKeyBase64)
    } }

    @Test fun protectedProjectionIsScopedToDetailAndNeverPersistedOrPutInList() = runTest { fixture { state, _, vault ->
        val before = state.connections
        state.selectBitwarden("protected"); state.revealProtectedBitwarden("synthetic"); runCurrent()
        assertEquals("protected-secret", state.bitwardenDetail!!.values["password"])
        assertTrue(state.bitwardenView!!.ciphers.single().values.isEmpty())
        assertEquals(before, vault.getProviderConnections()); assertFalse(state.bitwardenDetail!!.editable)
        state.clearDetail(); state.selectBitwarden("protected")
        assertTrue(state.bitwardenDetail!!.values.isEmpty())
        state.revealProtectedBitwarden("synthetic"); runCurrent(); state.hide()
        assertNull(state.protectedDetail)
        state.show(); state.revealProtectedBitwarden("synthetic"); runCurrent(); state.lock()
        assertNull(state.protectedDetail); assertNull(state.bitwardenDetail)
    } }

    @Test fun cancelledProtectedConfirmationRejectsLatePasswordResult() = runTest { fixture { state, backend, _ ->
        backend.proofGate = CompletableDeferred()
        state.selectBitwarden("protected"); state.revealProtectedBitwarden("synthetic"); runCurrent()
        assertTrue(state.busy); state.clearProtectedDetail()
        backend.proofGate!!.complete(Unit); runCurrent()
        assertNull(state.protectedDetail); assertTrue(state.bitwardenDetail!!.values.isEmpty())
    } }

    @Test fun cancelledReauthenticationAndMfaKeepOriginalCacheAndCannotPublishLate() = runTest { fixture { state, backend, vault ->
        val before = vault.getProviderConnections()
        backend.challenge = true
        state.reauthenticateBitwarden("synthetic"); runCurrent()
        assertTrue(state.reauthenticating); assertNotNull(state.challenge)
        state.cancelLogin(); assertTrue(backend.cancelled); assertNull(state.challenge)
        assertEquals(before, vault.getProviderConnections())
        backend.challenge = false; backend.reauthGate = CompletableDeferred()
        backend.account = backend.account.copy(accessToken = "late-token")
        state.reauthenticateBitwarden("synthetic"); runCurrent(); state.cancelLogin()
        backend.reauthGate!!.complete(Unit); runCurrent()
        assertEquals(before, vault.getProviderConnections()); assertFalse(state.busy)
        assertEquals("access", state.bitwardenView!!.account.accessToken)
    } }

    @Test fun observedAuthenticationRevocationPersistsWithCacheAndRefreshCannotClearIt() = runTest { fixture { state, backend, vault ->
        val original = state.bitwardenView!!.snapshot
        backend.requireReauthOnSync = true
        state.beginBitwardenPageRefresh(); advanceTimeBy(1_200); runCurrent()
        assertEquals(ProviderProblem.AUTHENTICATION, state.problem)
        assertTrue(state.bitwardenView!!.account.requiresReauthentication)
        val saved = vault.getProviderConnections().bitwarden.single()
        assertTrue(saved.account.requiresReauthentication); assertEquals(original, saved.snapshot)
        state.lock(); state.hydrate(); state.show(); state.openBitwarden(saved); runCurrent()
        state.syncBitwarden(); runCurrent(); assertEquals(1, backend.syncCount)
        assertEquals(original, state.bitwardenView!!.snapshot)
        state.reauthenticateBitwarden("synthetic"); runCurrent()
        assertFalse(state.bitwardenView!!.account.requiresReauthentication)
        assertFalse(vault.getProviderConnections().bitwarden.single().account.requiresReauthentication)
    } }
}
