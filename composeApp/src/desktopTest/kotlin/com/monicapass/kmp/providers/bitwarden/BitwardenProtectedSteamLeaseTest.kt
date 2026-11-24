package com.monicapass.kmp.providers.bitwarden

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

class BitwardenProtectedSteamLeaseTest {
    private suspend fun ProtectedSteamGuardFixture.open(password: String = this.password) =
        (service.performProtectedCipherOperation(account, "steam", "revision", password,
            BitwardenProtectedAction.SteamOnlineSource) as BitwardenProtectedResult.SteamOnlineSource).lease

    @Test fun separatePasswordReadsOneAuthenticatorAndNeverGrantsOrdinaryDownloadOrMutation() = runBlocking<Unit> {
        ProtectedSteamGuardFixture().use { f ->
            val view = f.view(); val lease = f.open()
            assertTrue(lease.current); assertEquals("steam", lease.material().cipher.id)
            assertEquals("file", lease.material().attachmentId)
            assertTrue(lease.material().payload.identitySecret.isNotBlank())
            assertEquals(f.now + 120_000, lease.expiresAtEpochMillis)
            assertFalse(lease.toString().contains(f.password)); assertFalse(lease.material().toString().contains("shared_secret"))
            lease.validate(); assertEquals(view.snapshot, f.view().snapshot)
            assertFailsWith<BitwardenVaultException> { f.service.downloadAttachment(f.account, "steam", "file") }
            assertFailsWith<BitwardenVaultException> { f.service.performProtectedCipherOperation(f.account,"steam","revision","wrong",BitwardenProtectedAction.Trash) }
            assertTrue(f.requests.all { it.method == "GET" })
            lease.close(); assertFalse(lease.current)
            assertFailsWith<BitwardenVaultException> { lease.material() }
        }
    }
    @Test fun wrongPasswordAndGuardDisplayCannotAuthorizeOnlineSource() = runBlocking<Unit> {
        ProtectedSteamGuardFixture().use { f ->
            f.view(); f.read()
            val requests = f.requests.size
            assertEquals(BitwardenVaultError.AUTHENTICATION, assertFailsWith<BitwardenVaultException> { f.open("wrong") }.error)
            assertEquals(requests, f.requests.size)
            assertFailsWith<BitwardenVaultException> { f.service.downloadAttachmentBounded(f.account,"steam","file",1024*1024) }
        }
    }
    @Test fun deadlineBackwardClockAndReplacementProofRevokeWithoutNetwork() = runBlocking<Unit> {
        for (mode in 0..2) ProtectedSteamGuardFixture().use { f ->
            f.view(); val first = f.open()
            when (mode) { 0 -> f.now += 120_000; 1 -> f.now--; else -> assertTrue(f.open().current) }
            assertFalse(first.current)
            val requests = f.requests.size
            assertFailsWith<BitwardenVaultException> { first.validate() }
            assertEquals(requests, f.requests.size)
        }
    }
    @Test fun lockDeviceAndCompleteEncryptedSnapshotChangesRevoke() = runBlocking<Unit> {
        for (mode in 0..2) ProtectedSteamGuardFixture().use { f ->
            val original = f.view(); val lease = f.open()
            when (mode) {
                0 -> f.service.lock()
                1 -> f.service.restoreCached(f.account.copy(deviceIdentifier="other-device"), original.snapshot)
                else -> {
                    f.cipher = JsonObject(f.cipher + ("vendor" to JsonPrimitive("same-revision-change")))
                    f.view()
                }
            }
            assertFalse(lease.current)
            assertFailsWith<BitwardenVaultException> { lease.material() }
        }
    }
    @Test fun sameRevisionRemoteDocumentAndPayloadChangesRetireLease() = runBlocking<Unit> {
        for (payload in listOf(false, true)) ProtectedSteamGuardFixture().use { f ->
            f.view(); val lease = f.open()
            if (payload) f.replacePlaintext(lease.material().payload.rawJson.replace("original", "different").let {
                // Preserve the parser contract but change an unknown native maFile property.
                JsonObject(Json.parseToJsonElement(it).jsonObject + ("lease-test" to JsonPrimitive("changed"))).toString().encodeToByteArray()
            }) else f.changeBefore = true
            assertFailsWith<BitwardenVaultException> { lease.validate() }
            assertFalse(lease.current)
        }
    }
    @Test fun deadlineDuringReadAndDelayedCancellationNeverPublishOrKeepLease() = runBlocking<Unit> {
        for (mode in 0..2) ProtectedSteamGuardFixture().use { f ->
            f.view()
            val lease = if (mode == 0) null else f.open()
            f.gate = CompletableDeferred()
            val requestCount = f.requests.size
            val result = async { runCatching { if (lease == null) f.open() else { lease.validate(); lease } } }
            withTimeout(10_000) { while (f.requests.size <= requestCount || f.requests.last().url.startsWith("https://storage").not()) delay(5) }
            if (mode == 0) f.now += 120_000 else if (mode == 1) result.cancel() else f.service.lock()
            f.gate!!.complete(Unit)
            if (mode == 1) { result.join(); assertTrue(result.isCancelled) } else assertTrue(result.await().isFailure)
            if (lease != null) assertFalse(lease.current)
        }
    }
    @Test fun ambiguousKeysAndTamperedFilesCannotCreateLease() = runBlocking<Unit> {
        for (mode in 0..2) ProtectedSteamGuardFixture().use { f ->
            f.view()
            when(mode) { 0 -> f.metadataMismatch = true; 1 -> f.tamper = true; else -> f.changeAfter = true }
            assertFailsWith<BitwardenVaultException> { f.open() }
        }
    }
}
