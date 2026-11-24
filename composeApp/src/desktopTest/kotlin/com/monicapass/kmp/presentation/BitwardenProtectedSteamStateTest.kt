package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.platform.SensitiveClipboard
import kotlinx.coroutines.*
import kotlin.test.*

class BitwardenProtectedSteamStateTest {
    @Test fun currentWindowExpiresAndProviderCacheRemainsEncryptedAndUnchanged() = runBlocking {
        ProtectedSteamAppFixture().use { f ->
            f.reveal(); val original=f.vault.getProviderConnections(); val local=f.vault.getSecureItems()
            f.state.readProtectedSteamGuard(f.backend.password); f.settle()
            assertNotNull(f.state.protectedSteamGuard); assertEquals(original,f.vault.getProviderConnections())
            assertEquals(local,f.vault.getSecureItems()); assertTrue(f.state.connections.pendingWrites.isEmpty())
            f.backend.now+=30000; f.state.expireProtectedSteamGuard(); assertNull(f.state.protectedSteamGuard)
            f.state.clearDetail(); assertNull(f.state.protectedDetail)
        }
    }
    @Test fun everyExitRevokesDelayedProofIncludingBusyMouseClose() = runBlocking {
        for(mode in 0..3) ProtectedSteamAppFixture().use { f ->
            f.reveal(); f.backend.gate=CompletableDeferred()
            f.state.readProtectedSteamGuard(f.backend.password)
            withTimeout(10000){f.backend.started.await()}
            when(mode){0->f.state.hide();1->f.state.clearDetail();2->f.state.suspendForBackground();else->f.state.lock()}
            f.backend.gate!!.complete(Unit); f.settle()
            assertNull(f.state.protectedSteamGuard); assertNull(f.state.protectedDetail)
            if(mode==0) assertFalse(f.state.visible)
        }
    }
    @Test fun copyRequiresFreshProofAndFinalClipboardCheckRejectsExpiry() = runBlocking {
        for(expire in listOf(false,true)) ProtectedSteamAppFixture().use { f ->
            f.reveal(); f.state.readProtectedSteamGuard(f.backend.password); f.settle()
            val requests=f.backend.requests.size; var copied=""; var expiry=0L
            val clipboard=object:SensitiveClipboard {
                override suspend fun copySensitive(text:String,expiresAfterMillis:Long) = error("unguarded")
                override suspend fun copySensitiveIfCurrent(text:String,expiresAfterMillis:Long,current:()->Boolean):Boolean {
                    if(expire) f.backend.now+=30000
                    if(!current())return false
                    copied=text; expiry=expiresAfterMillis; return true
                }
                override fun clearOwned()=Unit
                override fun close()=Unit
            }
            val configured = com.monicapass.kmp.platform.ConfiguredSensitiveClipboard(clipboard) { 60_000L }
            f.state.readProtectedSteamGuard("wrong",configured); f.settle(); assertEquals("",copied)
            f.state.readProtectedSteamGuard(f.backend.password,configured); f.settle()
            assertTrue(f.backend.requests.size>requests); assertNull(f.state.protectedSteamGuard)
            if(expire)assertEquals("",copied) else { assertEquals(5,copied.length);assertTrue(expiry in 1..29999) }
        }
    }
}
