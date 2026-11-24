package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.presentation.nativeSteamRaw
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

class BitwardenProtectedSteamGuardTest {
    @Test fun legacyAttachmentSelectionSkipsUnrelatedJsonWithoutWideningProof() = runBlocking<Unit> {
        ProtectedSteamGuardFixture().use { f ->
            f.legacyWithUnrelatedAttachment(); f.view()
            assertEquals(5,(f.read() as BitwardenProtectedResult.SteamGuard).guard.code.length)
            assertEquals(2,f.requests.count { it.url.startsWith("https://storage") })
            assertFailsWith<BitwardenVaultException>{f.service.downloadAttachment(f.account,"steam","extra")}
        }
    }
    @Test fun realPasswordProofReturnsOnlyCurrentCodeAndNeverGrantsAttachmentAccess() = runBlocking {
        ProtectedSteamGuardFixture().use { f ->
            val original=f.root(); val view=f.view()
            assertEquals(BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED,view.ciphers.single().readOnlyReason)
            f.service.revealProtectedCipher(f.account,"steam","revision",f.password)
            assertFailsWith<BitwardenVaultException> { f.service.downloadAttachmentBounded(f.account,"steam","file",1024*1024) }
            val guard=(f.read() as BitwardenProtectedResult.SteamGuard).guard
            val payload=SteamMaFileParser.parse(nativeSteamRaw.encodeToByteArray(),"source.maFile")
            val expected=generateVaultOtp(VaultAuthenticatorData(secret="",otpType=VaultOtpType.STEAM,steamSharedSecretBase64=payload.sharedSecretBase64),f.now/1000)
            assertEquals(expected,guard.code); assertEquals(f.now/30000,guard.window)
            assertEquals(original,f.root()); assertFalse(guard.toString().contains(guard.code))
            assertEquals(2,f.requests.count { it.url.endsWith("/ciphers/steam") })
            assertFailsWith<BitwardenVaultException> { f.service.downloadAttachment(f.account,"steam","file") }
            f.now+=30000; assertEquals(f.now/30000,(f.read() as BitwardenProtectedResult.SteamGuard).guard.window)
        }
    }
    @Test fun wrongPasswordAndMissingVerifierMakeNoNetworkRequest() = runBlocking {
        ProtectedSteamGuardFixture().use { f ->
            f.view(); assertEquals(BitwardenVaultError.AUTHENTICATION,assertFailsWith<BitwardenVaultException>{f.read("local-master")}.error)
            assertTrue(f.requests.isEmpty())
            f.service.restoreCached(f.account.copy(passwordVerification=null),f.view().snapshot)
            assertEquals(BitwardenVaultError.AUTHENTICATION,assertFailsWith<BitwardenVaultException>{f.read()}.error)
            assertTrue(f.requests.isEmpty())
        }
    }
    @Test fun completeCipherChangesBeforeAndAfterReadRejectEvenWithSameRevision() = runBlocking {
        for (before in listOf(true,false)) ProtectedSteamGuardFixture().use { f ->
            f.view(); f.changeBefore=before; f.changeAfter=!before
            assertEquals(BitwardenVaultError.CONFLICT,assertFailsWith<BitwardenVaultException>{f.read()}.error)
            assertEquals(if(before)0 else 1,f.requests.count { it.url.startsWith("https://storage") })
        }
    }
    @Test fun boundsKeysMacPendingAndAmbiguousMarkersReject() = runBlocking {
        for (mode in 0..5) ProtectedSteamGuardFixture().use { f ->
            when(mode) {
                0 -> f.size=1024*1024L+81
                1 -> f.tamper=true
                2 -> f.metadataMismatch=true
                3 -> f.cipher=JsonObject(f.cipher+ ("deletedDate" to JsonPrimitive("deleted")))
                4 -> f.cipher=JsonObject(f.cipher+ ("fields" to JsonArray((f.cipher["fields"] as JsonArray).let { it.toList()+it.toList() })))
                5 -> f.replacePlaintext("{\"shared_secret\":\"a\",\"shared_secret\":\"b\"}".encodeToByteArray())
            }
            f.view(); assertFailsWith<BitwardenVaultException>{f.read()}
            if(mode in listOf(0,3,4)) assertEquals(0,f.requests.count { it.url.startsWith("https://storage") })
        }
    }
    @Test fun lockAndCancellationDiscardDelayedDownload() = runBlocking {
        for (lock in listOf(true,false)) ProtectedSteamGuardFixture().use { f ->
            f.view(); f.gate=CompletableDeferred()
            val result=async { runCatching { f.read() } }
            withTimeout(10000){f.started.await()}
            if(lock) f.service.lock() else result.cancel()
            f.gate!!.complete(Unit)
            if(lock) assertTrue(result.await().isFailure) else { result.join(); assertTrue(result.isCancelled) }
        }
    }
}
