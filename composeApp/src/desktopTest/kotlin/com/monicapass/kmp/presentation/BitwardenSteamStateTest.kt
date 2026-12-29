package com.monicapass.kmp.presentation

import com.monicapass.kmp.steam.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

internal class BitwardenSteamAppFixture(storage: VaultStorage = MemoryVaultStorage()) : AutoCloseable {
    val backend = BitwardenSteamTestBackend()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
    var communityCalls = 0
    val app = VaultAppState(vault, scope, System::currentTimeMillis, bitwardenVaultService = backend,
        steamCommunityService = object : SteamCommunityService by UnavailableSteamCommunityService {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> {
                communityCalls++; return emptyList()
            }
        })
    val state get() = app.providers
    init {
        runBlocking {
            vault.create("local-master")
            vault.upsertLocalSteamImport(SteamMaFileParser.parse(nativeSteamRaw.encodeToByteArray(), "local.maFile"), emptyList(), vault.sessionGeneration, 1)
            state.hydrate()
        }
        app.desktopWorkspace.enabled = true
        app.unlock("local-master")
        runBlocking { withTimeout(20_000) { while (!app.isUnlocked || app.isBusy) delay(5) } }
        state.show(); state.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); settle()
        check(state.bitwardenView != null && state.problem == null)
    }
    fun settle() = runBlocking { withTimeout(20_000) { while (state.busy) delay(5) } }
    fun open() { app.openNativeSteamSource(state.nativeSteamSource()); settleNativeSteam(app) }
    override fun close() {
        backend.syncGate?.complete(Unit); backend.downloadGate?.complete(Unit)
        app.lock(); scope.cancel(); vault.close()
    }
}

class BitwardenSteamStateTest {
    @Test fun cachePublicationBlocksProviderMutationAndReloadUntilSaveCompletes() = runBlocking {
        var gate: CompletableDeferred<Unit>? = null
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val memory = MemoryVaultStorage()
        val storage = object : InterceptingVaultStorage(memory) {
            override suspend fun intercept(commit: suspend () -> Unit) {
                gate?.let { started.complete(Unit); withContext(NonCancellable) { it.await() } }
                commit()
            }
        }
        BitwardenSteamAppFixture(storage).use { f ->
            f.open(); val source = f.app.steamNativeSource
            gate = release
            val refresh = async { f.app.nativeSteamGuard.refresh() }
            try {
                withTimeout(10_000) { started.await() }
                assertTrue(f.state.busy); assertTrue(f.app.steamNativeSourceCurrent)
                var mutationCalls = 0
                f.state.mutateBitwarden({ _, _ -> mutationCalls++; f.backend.view() })
                f.app.refreshSteamNativeAccounts()
                assertEquals(0, mutationCalls); assertSame(source, f.app.steamNativeSource)
                release.complete(Unit); assertTrue(refresh.await())
                assertFalse(f.state.busy); assertTrue(f.app.steamNativeSourceCurrent)
                assertEquals(1, f.vault.getProviderConnections().bitwarden.size)
            } finally { release.complete(Unit) }
        }
    }
    @Test fun freshSnapshotIsPublishedInsideEncryptedProviderCacheAndReloadWorks() = runBlocking {
        BitwardenSteamAppFixture().use { f ->
            val local = f.vault.getSecureItems()
            f.backend.document = "new-encrypted-native-document"
            f.open(); assertEquals(1, f.app.steamOnlineAccounts.size); assertTrue(f.app.steamNativeSourceCurrent)
            assertEquals(f.backend.document, f.state.bitwardenView!!.snapshot.encryptedSyncJson)
            assertEquals(f.backend.document, f.vault.getProviderConnections().bitwarden.single().snapshot.encryptedSyncJson)
            val id = f.app.steamOnlineAccounts.single().id
            assertFalse(f.app.canUpdateNativeSteamSession(id)); assertFalse(f.app.canCompleteNativeSteamIdentity(id))
            f.app.refreshSteamConfirmations(id); settleNativeSteam(f.app)
            assertEquals(1, f.communityCalls); assertNull(f.app.steamNetworkError)
            f.app.refreshSteamNativeAccounts(); settleNativeSteam(f.app)
            assertTrue(f.app.steamNativeSourceCurrent); assertEquals(1, f.app.steamOnlineAccounts.size)
            assertEquals(local, f.vault.getSecureItems())
        }
    }
    @Test fun changedRawDocumentRevokesGuardAndOnlineOperationUntilExplicitReload() = runBlocking {
        BitwardenSteamAppFixture().use { f ->
            f.open(); val id = f.app.steamOnlineAccounts.single().id
            assertTrue(f.app.nativeSteamGuard.refresh()); f.backend.document += "changed-key-or-extension"
            assertFalse(f.app.nativeSteamGuard.reveal(id)); assertFalse(f.app.steamNativeSourceCurrent)
            assertTrue(f.app.steamOnlineAccounts.isEmpty()); assertEquals(0, f.communityCalls)
            f.app.refreshSteamNativeAccounts(); settleNativeSteam(f.app)
            assertTrue(f.app.steamNativeSourceCurrent); assertTrue(f.app.nativeSteamGuard.refresh())
            f.backend.document += "changed-again"
            f.app.refreshSteamConfirmations(f.app.steamOnlineAccounts.single().id); settleNativeSteam(f.app)
            assertFalse(f.app.steamNativeSourceCurrent); assertEquals(0, f.communityCalls)
        }
    }
    @Test fun lateSyncAfterBackgroundOrHomeDoesNotRepopulateSourceOrCache() = runBlocking {
        for (background in listOf(false, true)) BitwardenSteamAppFixture().use { f ->
            val before = f.vault.getProviderConnections()
            f.backend.syncStarted = CompletableDeferred(); f.backend.syncGate = CompletableDeferred()
            f.backend.document += "late"
            f.app.openNativeSteamSource(f.state.nativeSteamSource())
            withTimeout(10_000) { f.backend.syncStarted!!.await() }
            if (background) f.app.updateSteamForeground(false) else f.state.home()
            f.backend.syncGate!!.complete(Unit); settleNativeSteam(f.app)
            assertFalse(f.app.steamNativeSourceCurrent); assertTrue(f.app.steamOnlineAccounts.none { it.id.startsWith("native-steam:") })
            assertEquals(before, f.vault.getProviderConnections())
        }
    }
    @Test fun unknownWritesAndReauthenticationPreventOpeningSource() = runBlocking {
        BitwardenSteamAppFixture().use { f ->
            val saved = f.state.connections.bitwarden.single()
            f.vault.saveProviderConnections(f.state.connections.copy(pendingWrites = setOf(f.state.activeKey)), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            f.state.lock(); f.state.hydrate(); f.state.show(); f.state.openBitwarden(saved); f.settle()
            assertNull(f.state.nativeSteamSource()); assertTrue(f.state.writeFrozen)
        }
    }
    @Test fun reopeningSameAccountRevokesPreviousSourceEvenWithIdenticalData() = runBlocking {
        BitwardenSteamAppFixture().use { f ->
            f.open(); val old = f.app.steamNativeSource!!
            assertTrue(old.current); val saved = f.state.connections.bitwarden.single()
            f.state.show(); f.state.openBitwarden(saved); f.settle()
            assertFalse(old.current); assertFalse(f.app.steamNativeSourceCurrent)
            f.app.refreshSteamNativeAccounts(); settleNativeSteam(f.app)
            assertTrue(f.app.steamNativeSourceCurrent); assertNotSame(old, f.app.steamNativeSource)
        }
    }
    @Test fun lateAttachmentAfterSameAccountReopenIsWipedAndNeverPublished() = runBlocking {
        BitwardenSteamAppFixture().use { f ->
            f.backend.downloadStarted = CompletableDeferred(); f.backend.downloadGate = CompletableDeferred()
            val saved = f.state.connections.bitwarden.single()
            f.app.openNativeSteamSource(f.state.nativeSteamSource())
            withTimeout(10_000) { f.backend.downloadStarted!!.await() }
            f.state.show(); f.state.openBitwarden(saved); f.settle()
            f.backend.downloadGate!!.complete(Unit); settleNativeSteam(f.app)
            assertFalse(f.app.steamNativeSourceCurrent)
            assertTrue(f.app.steamOnlineAccounts.none { it.id.startsWith("native-steam:") })
            assertTrue(f.backend.downloaded.single().all { it == 0.toByte() })
            assertEquals(saved.snapshot.encryptedSyncJson, f.vault.getProviderConnections().bitwarden.single().snapshot.encryptedSyncJson)
        }
    }
}
