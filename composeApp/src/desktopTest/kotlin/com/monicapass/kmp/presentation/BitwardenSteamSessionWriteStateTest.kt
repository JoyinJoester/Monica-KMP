package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

/** Production source/state/journal backed by actual native cipher/file crypto. */
internal class SteamSessionWriteFixture(originalMaFile: String = nativeSteamRaw) : AutoCloseable {
    val root = Files.createTempDirectory("monica-steam-write-state-").toFile()
    val server = ReplacementServer(originalMaFile)
    var blockedMethod: String? = null
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val transport = object : BitwardenHttpTransport {
        override suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
            if (request.method == blockedMethod) {
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
            }
            return server.execute(request)
        }
    }
    val service = JvmBitwardenVaultService(transport)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val storage = JvmFileVaultStorage(File(root, "vault.mkv"))
    val payloads = JvmBackupPayloadStore(File(root, "payloads"))
    val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
    val backend = object : BitwardenVaultService by service {
        override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) =
            BitwardenVaultLoginResult.Ready(service.restoreCached(server.account, server.snapshot()))
    }
    val authentication = object : SteamAuthenticationService by identityAuthentication {
        override suspend fun refreshSession(steamId: String, refreshToken: String) = SteamAuthenticatedSession(steamId, "synthetic", "replacement-access", "replacement-refresh")
    }
    val app = VaultAppState(vault, scope, System::currentTimeMillis, bitwardenVaultService = backend,
        backupPayloadStore = payloads, steamAuthenticationService = authentication,
        steamCommunityService = object : SteamCommunityService by UnavailableSteamCommunityService {})
    val state get() = app.providers
    init {
        runBlocking { vault.create("local-master"); state.hydrate() }
        app.desktopWorkspace.enabled = true; app.unlock("local-master")
        runBlocking { withTimeout(20_000) { while (!app.isUnlocked || app.isBusy) delay(5) } }
        state.show(); state.loginBitwarden(server.account.vaultUrl, server.account.email, "synthetic"); settle()
        check(state.problem == null)
        app.openNativeSteamSource(state.nativeSteamSource()); settleNativeSteam(app)
        check(app.steamNativeSourceCurrent && app.steamOnlineAccounts.size == 1) { app.steamNetworkError.orEmpty() }
    }
    fun settle() = runBlocking { withTimeout(20_000) { while (state.busy) delay(5) } }
    val id get() = app.steamOnlineAccounts.single().id
    fun review(): NativeSteamSessionReview {
        app.refreshSteamSession(id); settleNativeSteam(app)
        return requireNotNull(app.steamNativeSessionReview) { app.steamAuthError.orEmpty() }
    }
    override fun close() {
        release.complete(Unit); app.lock(); scope.cancel(); service.lock(); vault.close(); server.close()
        val resolved = root.canonicalFile
        check(resolved.parentFile == File(System.getProperty("java.io.tmpdir")).canonicalFile && resolved.name.startsWith("monica-steam-write-state-"))
        check(!Files.isSymbolicLink(root.toPath()) && resolved == root.absoluteFile)
        check(root.deleteRecursively())
    }
}

class BitwardenSteamSessionWriteStateTest {
    @Test fun missingIdentityCompletionUsesReviewedFullReplacementAndRetainsOriginalIdentitylessRecovery() = runBlocking {
        SteamSessionWriteFixture(missingNativeSteamRaw).use { f ->
            val id = f.id
            assertTrue(f.app.canCompleteNativeSteamIdentity(id)); assertFalse(f.app.canUpdateNativeSteamSession(id))
            f.app.beginNativeSteamIdentityLogin(id, "synthetic", "synthetic-password"); settleNativeSteam(f.app)
            val review = assertNotNull(f.app.steamNativeSessionReview)
            assertTrue(review.completingIdentity); assertEquals(0, f.server.allocations)
            f.app.confirmNativeSteamSession(review); settleNativeSteam(f.app)
            assertNull(f.app.steamAuthError); assertEquals(id, f.app.steamCompletedNativeIdentityId)
            assertEquals("76561198000000001", f.app.steamSession(id)!!.steamId)
            assertEquals("identity-token", f.app.steamSession(id)!!.accessToken)
            val record = f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey]!!.single()
            val retained = f.payloads.steamReplacement.read(record.originalPayloadId)
            try { assertEquals(missingNativeSteamRaw, f.server.decrypt(retained, true)) } finally { retained.fill(0) }
            assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
        }
    }
    @Test fun authenticationAloneCannotWriteAndConfirmedReplacementUsesOriginalEncryptedJournal() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            val source = f.app.steamNativeSource!!; val id = f.id; val local = f.vault.getSecureItems(); val original = f.server.remote
            val review = f.review()
            assertEquals(0, f.server.allocations); assertEquals(original, f.server.remote)
            assertEquals("original-token", f.app.steamSession(id)!!.accessToken)
            f.app.confirmNativeSteamSession(review); settleNativeSteam(f.app)
            assertNull(f.app.steamAuthError); assertNotNull(f.app.steamAuthMessage)
            assertFalse(source.current); assertNotSame(source, f.app.steamNativeSource)
            assertEquals("replacement-access", f.app.steamSession(id)!!.accessToken)
            assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
            assertFalse(f.state.writeFrozen); assertFalse(f.state.busy)
            val history = f.vault.getProviderConnections().bitwardenSteamReplacementHistory[f.state.activeKey]!!.single()
            assertEquals(original.toString(), history.originalCipherJson)
            val retained = f.payloads.steamReplacement.read(history.originalPayloadId)
            try { assertEquals(nativeSteamRaw, f.server.decrypt(retained, true)) } finally { retained.fill(0) }
            assertEquals(local, f.vault.getSecureItems())
            assertFalse(File(f.root, "vault.mkv").readBytes().decodeToString().contains("replacement-access"))
            f.app.confirmNativeSteamSession(review); settleNativeSteam(f.app); assertEquals(1, f.server.deletes)
        }
    }

    @Test fun cancelledExpiredOrReplacedReviewNeverSubmitsAndChangedOriginalIsRejected() = runBlocking {
        for (action in listOf("cancel", "timeout", "source", "background", "change")) SteamSessionWriteFixture().use { f ->
            val review = f.review(); val before = f.server.remote
            when (action) {
                "cancel" -> f.app.cancelSteamAuthentication()
                "timeout" -> f.app.timeoutSteamAuthentication()
                "source" -> f.app.selectSteamNativeSource(null)
                "background" -> f.app.updateSteamForeground(false)
                else -> f.server.remote = JsonObject(before + ("favorite" to JsonPrimitive(true)))
            }
            f.app.confirmNativeSteamSession(review); settleNativeSteam(f.app)
            assertNull(f.app.steamNativeSessionReview); assertFalse(f.app.steamNativeSessionWritePending)
            assertEquals(0, f.server.allocations); assertEquals(0, f.server.uploads); assertEquals(0, f.server.deletes)
        }
    }

    @Test fun exactWriteOwnerBlocksCompetingMutationReloadHideAndKeepsOriginalLeaseRetired() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            val source = f.app.steamNativeSource; val review = f.review(); f.blockedMethod = "POST"
            f.app.confirmNativeSteamSession(review); withTimeout(20_000) { f.started.await() }
            assertTrue(f.state.busy); assertTrue(f.state.writeFrozen); assertFalse(f.app.steamNativeSourceCurrent)
            var calls = 0
            f.state.syncBitwarden(); f.state.mutateBitwarden({ _, _ -> calls++; error("Competing mutation") })
            f.app.refreshSteamNativeAccounts(); assertSame(source, f.app.steamNativeSource)
            f.state.show(); f.state.hide(); assertTrue(f.state.visible)
            assertEquals(0, calls); assertTrue(f.vault.getProviderConnections().pendingBitwardenSteamReplacements.isNotEmpty())
            f.release.complete(Unit); settleNativeSteam(f.app)
            assertNull(f.app.steamAuthError); assertFalse(f.state.busy); assertFalse(f.state.writeFrozen)
        }
    }

    @Test fun lateSubmittedDeleteAfterProviderBackgroundRetainsPendingReceiptAndCannotPublish() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            val review = f.review(); f.blockedMethod = "DELETE"
            f.app.confirmNativeSteamSession(review); withTimeout(20_000) { f.started.await() }
            val key = f.state.activeKey
            assertEquals(BitwardenSteamReplacementPhase.REMOVING, f.vault.getProviderConnections().pendingBitwardenSteamReplacements[key]!!.phase)
            f.state.suspendForBackground(); f.app.updateSteamForeground(false); f.release.complete(Unit)
            delay(150); f.settle(); settleNativeSteam(f.app)
            assertNull(f.state.bitwardenView); assertNull(f.app.steamAuthMessage)
            val pending = f.vault.getProviderConnections()
            assertTrue(key in pending.pendingWrites); assertEquals(BitwardenSteamReplacementPhase.REMOVING, pending.pendingBitwardenSteamReplacements[key]!!.phase)
            assertTrue(pending.bitwardenSteamReplacementHistory[key].isNullOrEmpty())
            assertEquals(1, f.server.deletes)
        }
    }

    @Test fun completedHistoryCannotLoadAsPendingOrReleaseAnUnrelatedGate() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            f.app.confirmNativeSteamSession(f.review()); settleNativeSteam(f.app)
            val key = f.state.activeKey; val saved = f.state.connections.bitwarden.single()
            val history = f.state.connections.bitwardenSteamReplacementHistory[key]!!.single()
            f.vault.saveProviderConnections(f.state.connections.copy(pendingWrites = setOf(key)), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            f.state.lock(); f.state.hydrate(); f.state.show(); f.state.openBitwarden(saved); f.settle()
            val journal = f.state.steamReplacementJournal(1, key)
            assertFailsWith<IllegalArgumentException> { journal.load(history.id) }
            assertFailsWith<IllegalStateException> { journal.complete(history, f.state.bitwardenView!!) }
            assertTrue(key in f.vault.getProviderConnections().pendingWrites)
        }
    }
}
