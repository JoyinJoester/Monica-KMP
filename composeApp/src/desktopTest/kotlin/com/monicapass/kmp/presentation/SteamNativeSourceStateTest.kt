package com.monicapass.kmp.presentation

import com.monicapass.kmp.steam.*
import com.monicapass.kmp.providers.keepass.*
import kotlinx.coroutines.*
import java.nio.file.Files
import kotlin.test.*

internal val nativeSteamRaw = """{"steamid":"76561198000000001","account_name":"synthetic","monica_display_name":"Steam sample","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","identity_secret":"synthetic-identity","device_id":"android:synthetic","access_token":"original-token","refresh_token":"original-refresh","sessionid":"original-cookie","vendor":{"large":9007199254740993}}"""
internal fun prepareNativeSteam(f: KeePassSteamFixture) {
    f.app.unlock("local-master")
    runBlocking { withTimeout(20_000) { while (!f.app.isUnlocked) delay(5) } }
    // Unlocking starts a new vault session and revokes the fixture's initial connection.
    f.state.show()
    f.state.chooseKeePass(false, "Synthetic", "native-master")
    f.settle()
    f.copyIn()
    f.app.selectSteamNativeSource(checkNotNull(f.state.nativeSteamSource()))
    settleNativeSteam(f.app)
    check(f.app.steamNativeSourceCurrent && f.app.steamOnlineAccounts.size == 1) { f.app.steamNetworkError.orEmpty() }
}
internal fun settleNativeSteam(app: VaultAppState) = runBlocking {
    withTimeout(20_000) { while (app.steamNetworkBusy || app.steamAuthBusy) delay(5) }
}

class SteamNativeSourceStateTest {
    @Test fun refreshSavesOnlyToOriginalNativeEntryAndKeepsLocalRecordAndUnknownJson() {
        var calls = 0
        val auth = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
            override suspend fun refreshSession(steamId: String, refreshToken: String): SteamAuthenticatedSession {
                assertEquals("original-refresh", refreshToken); calls++
                return SteamAuthenticatedSession(steamId, "synthetic", "updated-token", "updated-refresh")
            }
        }
        KeePassSteamFixture(auth, rawData = nativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id = f.app.steamOnlineAccounts.single().id
            val original = runBlocking { f.vault.getSecureItems() }; val entryId = f.state.keepassWorkspace!!.entries.single().id
            val encryptedBefore = Files.readAllBytes(f.path)
            f.app.refreshSteamSession(id); settleNativeSteam(f.app)
            assertEquals(1, calls); assertNull(f.app.steamAuthError); assertNotNull(f.app.steamAuthMessage)
            assertEquals(original, runBlocking { f.vault.getSecureItems() }); assertEquals(2, f.source.writes)
            assertEquals(entryId, f.state.keepassWorkspace!!.entries.single().id)
            assertEquals("updated-token", f.app.steamSession(id)!!.accessToken)
            assertFalse(encryptedBefore.contentEquals(Files.readAllBytes(f.path)))
            val cold = JvmNativeKeePassSession(f.source)
            runBlocking { cold.open(com.monicapass.kmp.exchange.KdbxCredentials("native-master"))
                val bytes = cold.readAttachment(entryId, "synthetic.maFile")
                val payload = com.monicapass.kmp.exchange.SteamMaFileParser.parse(bytes, "synthetic.maFile")
                assertEquals("updated-refresh", payload.refreshToken); assertTrue(payload.rawJson.contains("9007199254740993")); bytes.fill(0)
            }; cold.lock()
        }
    }
    @Test fun changedEncryptedSourceBlocksNetworkBeforeAnyCredentialsLeave() {
        var calls = 0
        val service = object : SteamCommunityService by UnavailableSteamCommunityService {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> { calls++; return emptyList() }
        }
        KeePassSteamFixture(community = service, rawData = nativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id = f.app.steamOnlineAccounts.single().id
            val bytes = Files.readAllBytes(f.path); Files.write(f.path, bytes.copyOf().also { it[it.lastIndex] = (it.last()+1).toByte() })
            f.app.refreshSteamConfirmations(id); settleNativeSteam(f.app)
            assertEquals(0, calls); assertNotNull(f.app.steamNetworkError); assertEquals(1, f.source.writes)
            assertFalse(f.app.steamNativeSourceCurrent); assertTrue(f.app.steamOnlineAccounts.isEmpty()); assertNull(f.app.steamSession(id))
        }
    }
    @Test fun mismatchedSteamLoginAndFailedWriteNeverChangeOriginalSourceOrLocalMirror() {
        var mismatch = true
        val auth = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
            override suspend fun refreshSession(steamId: String, refreshToken: String) =
                SteamAuthenticatedSession(if (mismatch) "76561198000000002" else steamId, "synthetic", "new-token")
        }
        KeePassSteamFixture(auth, rawData = nativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id = f.app.steamOnlineAccounts.single().id; val bytes = Files.readAllBytes(f.path)
            val local = runBlocking { f.vault.getSecureItems() }
            f.app.refreshSteamSession(id); settleNativeSteam(f.app)
            assertEquals(SteamAuthenticationIssue.ACCOUNT_MISMATCH, f.app.steamAuthIssue)
            mismatch = false; f.source.failWrite = true
            f.app.refreshSteamSession(id); settleNativeSteam(f.app)
            assertNotNull(f.app.steamAuthError); assertEquals(1, f.source.writes)
            assertContentEquals(bytes, Files.readAllBytes(f.path)); assertEquals(local, runBlocking { f.vault.getSecureItems() })
        }
    }
    @Test fun sourceSwitchAndBackgroundRejectLateNonCancellableAuthentication() {
        for (background in listOf(false,true)) {
            val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val auth = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
                override suspend fun refreshSession(steamId: String, refreshToken: String): SteamAuthenticatedSession {
                    started.complete(Unit); withContext(NonCancellable) { release.await() }
                    return SteamAuthenticatedSession(steamId, "synthetic", "late-token")
                }
            }
            KeePassSteamFixture(auth, rawData = nativeSteamRaw).use { f ->
                prepareNativeSteam(f); val id = f.app.steamOnlineAccounts.single().id
                f.app.refreshSteamSession(id); runBlocking { withTimeout(10_000) { started.await() } }
                if (background) f.app.updateSteamForeground(false) else f.app.selectSteamNativeSource(null)
                release.complete(Unit); runBlocking { delay(100) }
                assertNull(f.app.steamNativeSource); assertNull(f.app.steamSession(id)); assertNull(f.app.steamAuthMessage)
                assertEquals(1, f.source.writes)
            }
        }
    }
    @Test fun providerLockRevokesNativeSessionAndLateReadResults() {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val service = object : SteamCommunityService by UnavailableSteamCommunityService {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> {
                started.complete(Unit); withContext(NonCancellable) { release.await() }
                return listOf(SteamConfirmation("late", "key", "trade", "Late result", "", "", 1))
            }
        }
        KeePassSteamFixture(community = service, rawData = nativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id = f.app.steamOnlineAccounts.single().id
            f.app.refreshSteamConfirmations(id); runBlocking { withTimeout(10_000) { started.await() } }
            f.state.home(); release.complete(Unit); settleNativeSteam(f.app)
            assertFalse(f.app.steamNativeSourceCurrent); assertNull(f.app.steamSession(id))
            assertTrue(f.app.steamConfirmations.isEmpty()); assertTrue(f.app.steamOnlineAccounts.isEmpty())
        }
    }
    @Test fun nativeUnknownIntentBlocksSameSteamIdentityAcrossSourcesAndOtherSourceCannotAcknowledgeIt() {
        val row = SteamConfirmation("c", "key", "trade", "Reviewed item", "", "", 1)
        var writes = 0
        val service = object : SteamCommunityService by UnavailableSteamCommunityService {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = listOf(row)
            override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long): Boolean {
                writes++; error("Unknown remote result")
            }
        }
        KeePassSteamFixture(community = service, rawData = nativeSteamRaw).use { first ->
            KeePassSteamFixture(rawData = nativeSteamRaw).use { other ->
                prepareNativeSteam(first); prepareNativeSteam(other)
                val firstId = first.app.steamOnlineAccounts.single().id; val otherId = other.app.steamOnlineAccounts.single().id
                assertNotEquals(firstId, otherId)
                first.app.refreshSteamConfirmations(firstId); settleNativeSteam(first.app)
                first.app.respondSteamConfirmation(firstId, row, true, "local-master"); settleNativeSteam(first.app)
                val pending = first.app.steamOperations.pending.single(); assertEquals(first.app.steamNativeSource!!.key, pending.sourceKey)
                first.app.selectSteamNativeSource(other.state.nativeSteamSource()); settleNativeSteam(first.app)
                first.app.refreshSteamConfirmations(otherId); settleNativeSteam(first.app)
                assertEquals(pending, first.app.pendingSteamAction(otherId)); assertTrue(first.app.steamReviewReady.isEmpty())
                first.app.acknowledgeSteamReview(otherId); first.app.respondSteamConfirmation(otherId, row, true, "local-master"); settleNativeSteam(first.app)
                assertEquals(1, writes); assertEquals(listOf(pending), first.app.steamOperations.pending)
                first.app.lock(); runBlocking { withTimeout(10_000) { while (first.app.isUnlocked) delay(5) } }
                first.app.unlock("local-master"); runBlocking { withTimeout(10_000) { while (!first.app.isUnlocked) delay(5) } }
                assertEquals(listOf(pending), first.app.steamOperations.pending); assertNull(first.app.steamNativeSource)
            }
        }
    }
}
