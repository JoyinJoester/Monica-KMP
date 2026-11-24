package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.send.BitwardenHttpTransport
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.*

internal class ProtectedSteamOnlineFixture(open: Boolean = true) : AutoCloseable {
    val root = Files.createTempDirectory("monica-protected-steam-online-").toFile()
    val server = ReplacementServer().apply { protect() }
    var now = 1_800_000L
    var blockedMethod: String? = null
    val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
    val service = JvmBitwardenVaultService(BitwardenHttpTransport { request ->
        if (request.method == blockedMethod) { started.complete(Unit); withContext(NonCancellable) { release.await() } }
        server.execute(request)
    }, nowEpochMillis = { now })
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val payloads = JvmBackupPayloadStore(File(root,"payloads"))
    val vault = SecureVaultService(JvmFileVaultStorage(File(root,"vault.mkv")), JvmVaultCrypto(defaultKdfIterations=10_000), workerContext=Dispatchers.IO)
    val backend = object : BitwardenVaultService by service {
        override suspend fun beginLogin(vaultUrl:String,email:String,password:String,captchaResponse:String?) =
            BitwardenVaultLoginResult.Ready(service.restoreCached(server.account,server.snapshot()))
    }
    var communityReads = 0
    val community = object : SteamCommunityService by UnavailableSteamCommunityService {
        override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> {
            assertTrue(session.identitySecret.isNotBlank()); communityReads++; return emptyList()
        }
    }
    val authentication = object : SteamAuthenticationService by identityAuthentication {
        override suspend fun refreshSession(steamId:String, refreshToken:String) =
            SteamAuthenticatedSession(steamId,"synthetic","replacement-access","replacement-refresh")
    }
    val app = VaultAppState(vault,scope,{now},bitwardenVaultService=backend,backupPayloadStore=payloads,
        steamCommunityService=community,steamAuthenticationService=authentication)
    val state get() = app.providers
    init {
        runBlocking { vault.create("local-master"); state.hydrate() }
        app.desktopWorkspace.enabled=true; app.unlock("local-master")
        runBlocking { withTimeout(20_000) { while(!app.isUnlocked || app.isBusy) delay(5) } }
        state.show(); state.loginBitwarden(server.account.vaultUrl,server.account.email,"synthetic"); settle()
        state.selectBitwarden("steam"); state.revealProtectedBitwarden(server.password); settle()
        check(state.protectedDetail != null)
        if(open) { app.beginProtectedSteamOnline(); app.confirmProtectedSteamOnline(requireNotNull(app.protectedSteamOnlineReview),server.password); settle() }
    }
    fun settle() = runBlocking { withTimeout(20_000) { while(state.busy || app.protectedSteamOnlineBusy || app.steamNetworkBusy || app.steamAuthBusy) delay(5) } }
    val id get() = app.steamOnlineAccounts.single().id
    fun review(): NativeSteamSessionReview { app.refreshSteamSession(id); settle(); return requireNotNull(app.steamNativeSessionReview) { app.steamAuthError.orEmpty() } }
    override fun close() {
        release.complete(Unit); app.lock(); scope.cancel(); service.lock(); vault.close(); server.close()
        val resolved=root.canonicalFile
        check(resolved.parentFile==File(System.getProperty("java.io.tmpdir")).canonicalFile && resolved.name.startsWith("monica-protected-steam-online-"))
        check(!Files.isSymbolicLink(root.toPath()) && resolved==root.absoluteFile); check(root.deleteRecursively())
    }
}

class ProtectedSteamOnlineStateTest {
    @Test fun reloadRejectsChangedCipherInsteadOfAdoptingAnotherSource() = runBlocking<Unit> {
        ProtectedSteamOnlineFixture(open=false).use { f ->
            f.app.beginProtectedSteamOnline()
            f.app.confirmProtectedSteamOnline(requireNotNull(f.app.protectedSteamOnlineReview), f.server.password)
            withTimeout(20_000) { while (f.app.steamNativeSource == null || f.app.steamNetworkBusy || f.app.protectedSteamOnlineBusy) delay(5) }
            val source = requireNotNull(f.app.steamNativeSource); val id = f.id
            f.server.remote = JsonObject(f.server.remote + ("notes" to JsonPrimitive("Changed by another client")))
            f.app.refreshSteamNativeAccounts(); f.settle()
            assertSame(source, f.app.steamNativeSource)
            assertFalse(source.current); assertFalse(f.app.steamNativeSourceCurrent)
            assertTrue(f.app.steamOnlineAccounts.isEmpty()); assertNull(f.app.steamSession(id))
            assertEquals(0, f.server.allocations); assertEquals(0, f.server.deletes)
        }
    }
    @Test fun canceledOrExpiredReloadCannotRepublishItsDelayedResult() = runBlocking<Unit> {
        for (expired in listOf(false,true)) ProtectedSteamOnlineFixture(open=false).use { f ->
            f.app.beginProtectedSteamOnline()
            f.app.confirmProtectedSteamOnline(requireNotNull(f.app.protectedSteamOnlineReview), f.server.password)
            withTimeout(20_000) { while (f.app.steamNativeSource == null || f.app.steamNetworkBusy || f.app.protectedSteamOnlineBusy) delay(5) }
            val source = requireNotNull(f.app.steamNativeSource); val id = f.id
            f.blockedMethod = "GET"; f.app.refreshSteamNativeAccounts()
            withTimeout(10_000) { f.started.await() }
            assertTrue(f.app.steamNativeReloading)
            if (expired) { f.now = requireNotNull(source.expiresAtEpochMillis); f.app.expireProtectedSteamOnline() }
            else f.app.clearSteamNativeSource()
            f.release.complete(Unit); f.settle()
            assertNull(f.app.steamNativeSource); assertFalse(source.current)
            assertFalse(f.app.steamNativeReloading)
            assertTrue(f.app.steamOnlineAccounts.isEmpty()); assertNull(f.app.steamSession(id))
            assertEquals(0,f.server.allocations); assertEquals(0,f.server.deletes)
        }
    }
    @Test fun reloadRetainsExactProtectedSourceAndOriginalExpiry() = runBlocking<Unit> {
        ProtectedSteamOnlineFixture(open=false).use { f ->
            f.app.beginProtectedSteamOnline()
            f.app.confirmProtectedSteamOnline(requireNotNull(f.app.protectedSteamOnlineReview), f.server.password)
            withTimeout(20_000) { while (f.app.steamNativeSource == null || f.app.steamNetworkBusy || f.app.protectedSteamOnlineBusy) delay(5) }
            val source = requireNotNull(f.app.steamNativeSource); val id = f.id
            val deadline = source.expiresAtEpochMillis!!
            f.now += 15_000
            f.app.refreshSteamNativeAccounts(); f.settle()
            assertSame(source, f.app.steamNativeSource)
            assertEquals(id, f.app.steamNetworkItemId)
            assertEquals(deadline, source.expiresAtEpochMillis)
            assertTrue(f.app.steamNativeSourceCurrent)
            assertEquals(0, f.server.allocations)
            assertTrue(f.vault.getSecureItems().isEmpty())
            f.now = deadline
            f.app.expireProtectedSteamOnline()
            assertNull(f.app.steamNativeSource); assertFalse(source.current)
        }
    }
    @Test fun explicitOnlineProofReadsWithoutMirroringAndExpiryRemovesAllSessionAccess() = runBlocking<Unit> {
        ProtectedSteamOnlineFixture().use { f ->
            assertTrue(f.app.steamNativeSourceCurrent); assertNotNull(f.app.steamSession(f.id))
            val local = f.vault.getSecureItems(); val connections = f.vault.getProviderConnections()
            f.app.refreshSteamConfirmations(f.id); f.settle(); assertEquals(1,f.communityReads)
            assertEquals(local,f.vault.getSecureItems()); assertEquals(connections,f.vault.getProviderConnections())
            val source = f.app.steamNativeSource!!; val id=f.id
            f.now += 120_000; f.app.expireProtectedSteamOnline()
            assertFalse(source.current); assertNull(f.app.steamNativeSource); assertNull(f.app.steamSession(id))
            f.app.refreshSteamConfirmations(id); f.settle(); assertEquals(1,f.communityReads)
        }
    }
    @Test fun writeNeedsFreshPasswordAndRetainsProtectedNativeRecovery() = runBlocking<Unit> {
        ProtectedSteamOnlineFixture().use { f ->
            val review=f.review(); assertTrue(review.requiresPassword)
            f.app.confirmNativeSteamSession(review); f.settle()
            assertSame(review,f.app.steamNativeSessionReview); assertEquals(0,f.server.allocations)
            f.app.confirmNativeSteamSession(review,f.server.password); f.settle()
            assertNull(f.app.steamAuthError); assertEquals(1,f.server.allocations); assertEquals(1,f.server.uploads); assertEquals(1,f.server.deletes)
            assertEquals(1,f.server.remote["reprompt"]!!.toString().toInt())
            val saved=f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey]!!.single()
            val original=f.payloads.steamReplacement.read(saved.originalPayloadId)
            try { assertEquals(nativeSteamRaw,f.server.decrypt(original,true)) } finally { original.fill(0) }
            assertTrue(f.app.steamOnlineAccounts.isEmpty()); assertTrue(f.state.connections.pendingWrites.isEmpty())
            assertTrue(f.vault.getSecureItems().isEmpty())
        }
    }
    @Test fun wrongWritePasswordCannotReuseTheOnlineReadProof() = runBlocking<Unit> {
        ProtectedSteamOnlineFixture().use { f ->
            val source=f.app.steamNativeSource!!; val review=f.review()
            f.app.confirmNativeSteamSession(review,"wrong"); f.settle()
            assertNotNull(f.app.steamAuthError); assertFalse(source.current); assertEquals(0,f.server.allocations)
        }
    }
    @Test fun everyExitAndCancelRevokesDelayedOnlineAcquisition() = runBlocking<Unit> {
        for(mode in 0..3) ProtectedSteamOnlineFixture(open=false).use { f ->
            f.app.beginProtectedSteamOnline(); val review=f.app.protectedSteamOnlineReview!!
            f.blockedMethod="GET"; f.app.confirmProtectedSteamOnline(review,f.server.password)
            withTimeout(10_000){f.started.await()}
            when(mode) { 0 -> f.app.cancelProtectedSteamOnline(); 1 -> f.state.clearDetail(); 2 -> f.app.lock(); else -> f.state.suspendForBackground() }
            if (mode == 1) {
                assertNull(f.state.protectedDetail)
                assertFalse(f.state.protectedSteamOnlineReviewCurrent(review), "Closing detail must revoke the exact online review before a delayed read returns")
            }
            f.app.expireProtectedSteamOnline(); f.release.complete(Unit); f.settle()
            assertNull(f.app.protectedSteamOnlineReview, "exit mode=$mode"); assertNull(f.app.steamNativeSource, "exit mode=$mode")
            assertEquals(0,f.server.allocations)
        }
    }
}
