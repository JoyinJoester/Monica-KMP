package com.monicapass.kmp.presentation

import com.monicapass.kmp.steam.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.providers.keepass.*
import kotlinx.coroutines.*
import java.nio.file.Files
import kotlin.test.*

internal val missingNativeSteamRaw = nativeSteamRaw.replace("\"steamid\":\"76561198000000001\",", "\"monica_missing_steamid\":true,")
internal val identityAuthentication = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
    override suspend fun beginCredentialLogin(accountName: String, password: String) =
        SteamCredentialLoginResult.Ready(SteamAuthenticatedSession("76561198000000001", "synthetic", "identity-token", "identity-refresh"))
}

class NativeSteamIdentityStateTest {
    @Test fun mdbxCompletionPersistsOnlyTheReviewedOriginalAndSurvivesColdOpen() = runBlocking {
        val gateway=com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway(com.monicapass.kmp.exchange.DesktopExchangeFileGateway(javax.swing.JPanel()))
        KeePassSteamFixture(identityAuthentication,rawData=missingNativeSteamRaw,mdbxGateway=gateway).use { f ->
            prepareNativeSteam(f); f.app.clearSteamNativeSource()
            val state=f.state.mdbx; val path=f.root.resolve("identity.mdbx").toString()
            suspend fun settle() { withTimeout(20_000) { while(state.busy) delay(5) } }
            state.show(); settle(); state.connect(com.monicapass.kmp.providers.mdbx.SavedMdbxConnection(path,"Synthetic MDBX"),"native-master",null,true,false) {}; settle()
            state.saveFolder("Steam") {}; settle(); state.select(state.folders.single()); settle()
            state.chooseLocalSteam(); settle(); state.copyLocalSteam(f.local); settle(); assertNull(state.problem)
            val originalId=state.items.single().id; val local=f.vault.getSecureItems()
            f.app.selectSteamNativeSource(state.nativeSteamSource()); settleNativeSteam(f.app)
            val id=f.app.steamOnlineAccounts.single().id; val before=Files.readAllBytes(java.nio.file.Path.of(path))
            f.app.beginNativeSteamIdentityLogin(id,"synthetic","password"); settleNativeSteam(f.app)
            val review=assertNotNull(f.app.steamNativeIdentityReview)
            assertContentEquals(before,Files.readAllBytes(java.nio.file.Path.of(path)))
            f.app.confirmNativeSteamIdentity(review); settleNativeSteam(f.app)
            assertNull(f.app.steamAuthError); assertNotNull(f.app.steamAuthMessage)
            val cold=gateway.session(path)
            try {
                val revision=cold.open("native-master",null,false,false)
                val detail=cold.exportItem(originalId,revision)
                val result=com.monicapass.kmp.providers.mdbx.MdbxSteamPayload.decode(detail)
                assertEquals(review.steamId,result.steamId); assertEquals("identity-token",result.accessToken)
                assertEquals("identity-refresh",result.refreshToken); assertEquals("android:synthetic",result.deviceId)
                assertEquals("AQIDBAUGBwgJCgsMDQ4PEBESExQ=",result.sharedSecretBase64)
                assertTrue(result.rawJson.contains("9007199254740993")); assertEquals(originalId,detail.item.id)
                assertEquals(local,f.vault.getSecureItems())
            } finally { cold.lock() }
        }
    }
    @Test fun authenticatedIdentityRequiresExplicitReviewAndSavesOnlyOriginalEntryAfterColdOpen() = runBlocking {
        KeePassSteamFixture(identityAuthentication, rawData=missingNativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id=f.app.steamOnlineAccounts.single().id
            val before=Files.readAllBytes(f.path); val local=f.vault.getSecureItems()
            assertTrue(f.app.canCompleteNativeSteamIdentity(id)); assertFalse(f.app.canUpdateNativeSteamSession(id))
            f.app.beginNativeSteamIdentityLogin(id,"synthetic","password"); settleNativeSteam(f.app)
            val review=assertNotNull(f.app.steamNativeIdentityReview)
            assertEquals("76561198000000001",review.steamId); assertEquals("synthetic",review.accountName)
            assertContentEquals(before,Files.readAllBytes(f.path)); assertEquals(1,f.source.writes)
            f.app.confirmNativeSteamIdentity(review); settleNativeSteam(f.app)
            assertNull(f.app.steamAuthError); assertNotNull(f.app.steamAuthMessage)
            assertNull(f.app.steamNativeIdentityReview); assertFalse(f.app.canCompleteNativeSteamIdentity(id))
            assertEquals("identity-token",f.app.steamSession(id)!!.accessToken)
            assertEquals(local,f.vault.getSecureItems()); assertEquals(2,f.source.writes)
            val cold=JvmNativeKeePassSession(f.source)
            try {
                cold.open(KdbxCredentials("native-master"))
                val bytes=cold.readAttachment(f.state.keepassWorkspace!!.entries.single().id,"synthetic.maFile")
                val parsed=try { SteamMaFileParser.parse(bytes,"synthetic.maFile") } finally { bytes.fill(0) }
                assertEquals(review.steamId,parsed.steamId); assertEquals("identity-refresh",parsed.refreshToken)
                assertEquals("AQIDBAUGBwgJCgsMDQ4PEBESExQ=",parsed.sharedSecretBase64)
                assertTrue(parsed.rawJson.contains("9007199254740993")); assertFalse(parsed.rawJson.contains("monica-missing-steamid"))
            } finally { cold.lock() }
            f.app.confirmNativeSteamIdentity(review); settleNativeSteam(f.app); assertEquals(2,f.source.writes)
        }
    }
    @Test fun cancelBackgroundLockAndSourceSwitchRevokeReviewWithoutWrites() {
        for(action in listOf("cancel","background","lock","source")) KeePassSteamFixture(identityAuthentication,rawData=missingNativeSteamRaw).use { f ->
            prepareNativeSteam(f); val before=Files.readAllBytes(f.path); val id=f.app.steamOnlineAccounts.single().id
            f.app.beginNativeSteamIdentityLogin(id,"synthetic","password"); settleNativeSteam(f.app)
            val review=assertNotNull(f.app.steamNativeIdentityReview)
            when(action) { "cancel"->f.app.cancelSteamAuthentication(); "background"->f.app.updateSteamForeground(false)
                "lock"-> { f.app.lock(); runBlocking { withTimeout(10_000) { while(f.app.isUnlocked) delay(5) } } }
                else->f.app.selectSteamNativeSource(null) }
            assertNull(f.app.steamNativeIdentityReview)
            f.app.confirmNativeSteamIdentity(review); settleNativeSteam(f.app)
            assertEquals(1,f.source.writes); assertContentEquals(before,Files.readAllBytes(f.path))
        }
    }
    @Test fun changedSourceAfterReviewAndWriteFailurePreserveOriginalAndDoNotRetry() {
        for(conflict in listOf(false,true)) KeePassSteamFixture(identityAuthentication,rawData=missingNativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id=f.app.steamOnlineAccounts.single().id
            f.app.beginNativeSteamIdentityLogin(id,"synthetic","password"); settleNativeSteam(f.app)
            val review=assertNotNull(f.app.steamNativeIdentityReview)
            if(conflict) Files.write(f.path,Files.readAllBytes(f.path).also { it[it.lastIndex]=(it.last()+1).toByte() }) else f.source.failWrite=true
            val before=Files.readAllBytes(f.path)
            f.app.confirmNativeSteamIdentity(review); settleNativeSteam(f.app)
            assertNull(f.app.steamNativeIdentityReview); assertNotNull(f.app.steamAuthError)
            f.app.confirmNativeSteamIdentity(review); settleNativeSteam(f.app)
            assertEquals(1,f.source.writes); assertContentEquals(before,Files.readAllBytes(f.path))
        }
    }
    @Test fun existingRealIdentityCannotUseCompletionAndLateLoginCannotPublishReview() = runBlocking {
        KeePassSteamFixture(identityAuthentication,rawData=nativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id=f.app.steamOnlineAccounts.single().id
            assertFalse(f.app.canCompleteNativeSteamIdentity(id)); f.app.beginNativeSteamIdentityLogin(id,"synthetic","password")
            settleNativeSteam(f.app); assertNull(f.app.steamNativeIdentityReview); assertEquals(1,f.source.writes)
        }
        val started=CompletableDeferred<Unit>(); val release=CompletableDeferred<Unit>()
        val auth=object : SteamAuthenticationService by identityAuthentication {
            override suspend fun beginCredentialLogin(accountName:String,password:String):SteamCredentialLoginResult {
                started.complete(Unit); withContext(NonCancellable) { release.await() }
                return identityAuthentication.beginCredentialLogin(accountName,password)
            }
        }
        KeePassSteamFixture(auth,rawData=missingNativeSteamRaw).use { f ->
            prepareNativeSteam(f); f.app.beginNativeSteamIdentityLogin(f.app.steamOnlineAccounts.single().id,"synthetic","password")
            withTimeout(10_000) { started.await() }; f.app.updateSteamForeground(false); release.complete(Unit)
            delay(100); assertNull(f.app.steamNativeIdentityReview); assertNull(f.app.steamAuthMessage); assertEquals(1,f.source.writes)
        }
    }
}
