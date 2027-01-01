package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.vault.*
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.*
import kotlin.test.*

class WebRtcSyncTest {
    private val sync = DesktopNearbySync(File(checkNotNull(System.getProperty("monica.nearby.testExecutable"))))
    private val login = VaultEntry("original", "RTC fixture", "fixture", "synthetic", "https://example.invalid", "round-1")

    private class Prompts : RtcInteraction {
        val codes = Channel<String>(1)
        val digits = CompletableDeferred<String>()
        val consent = CompletableDeferred<Boolean>()
        val rounds = Channel<Int>(Channel.UNLIMITED)
        lateinit var other: Prompts
        override suspend fun display(code: String) { if (code.isNotEmpty()) codes.send(code) }
        override suspend fun answer(): String {
            if (!::other.isInitialized) awaitCancellation()
            return other.codes.receive().also { check(it.validRtcCode("A")) }
        }
        override suspend fun verify(digits: String): Boolean {
            check(this.digits.complete(digits))
            return consent.await()
        }
        override suspend fun finished(added: Int, skipped: Int, pending: Int) { rounds.send(added) }
    }

    private class Device(val vault: SecureVaultService) {
        suspend fun peer() = vault.rtcDevices(vault.sessionGeneration).singleOrNull()
        suspend fun snapshot() = vault.nearbySnapshot(vault.sessionGeneration, checkNotNull(peer()).pairId)
        suspend fun reopen() {
            vault.lock()
            vault.unlock("test-vault")
            check(vault.isUnlocked)
        }
    }

    private fun devices(action: suspend CoroutineScope.(Device, Device) -> Unit) = runBlocking<Unit> {
        withTimeout(90_000L) { runDevices(action) }
    }

    private suspend fun runDevices(action: suspend CoroutineScope.(Device, Device) -> Unit) {
        val root = Files.createTempDirectory("rtc-vault-test").toFile()
        fun device(id: String) = Device(SecureVaultService(JvmFileVaultStorage(File(root, id)),
            JvmVaultCrypto(10_000), MemoryAttachmentBlobStorage()))
        val devices = listOf(device("left"), device("right"))
        try {
            for (device in devices) device.vault.create("test-vault")
            coroutineScope { action(devices[0], devices[1]) }
        } finally {
            withContext(NonCancellable) {
                for (device in devices) {
                    if (device.vault.isUnlocked) device.peer()?.let { sync.revoke(it) }
                    device.vault.close()
                }
                root.deleteRecursively()
            }
        }
    }

    private suspend fun exchange(left: Device, right: Device, send: NearbyMode = NearbyMode.BOTH,
        receive: NearbyMode = NearbyMode.BOTH, continuous: Boolean = false,
        idle: suspend (Prompts, Prompts) -> Unit = { _, _ -> }) = coroutineScope {
        val a = Prompts()
        val b = Prompts()
        a.other = b
        b.other = a
        val pairing = left.peer() == null
        val before = right.vault.getAll()
        fun start(device: Device, ui: Prompts, mode: NearbyMode, offer: String) = async {
            val options = RtcOptions(RtcSettings(), offer, mode, expanded = true, continuous = continuous)
            val session = RtcSession(options, ui, device.vault, device.vault.sessionGeneration, device.peer(), authorized = { true })
            RtcExecutor(sync, session, System::currentTimeMillis).run()
        }
        val first = start(left, a, send, "")
        val invitation = a.codes.receive()
        assertTrue(invitation.validRtcCode(if (pairing) "P" else "T"))
        val second = start(right, b, receive, invitation)
        if (pairing) {
            assertTrue(a.digits.await().matches(Regex("[0-9]{6}")) && a.digits.await() == b.digits.await())
            a.consent.complete(true)
            delay(300)
            assertNull(left.peer())
            assertNull(right.peer())
            assertEquals(before, right.vault.getAll())
            b.consent.complete(true)
        }
        if (continuous) {
            a.rounds.receive()
            b.rounds.receive()
            idle(a, b)
            first.cancel()
            second.cancel()
            joinAll(first, second)
        } else awaitAll(first, second)
        assertEquals(pairing, b.digits.isCompleted)
    }

    @Test fun enrollmentReverseEditNoChangeAndSeparateLanTrust() = devices { left, right ->
        val lan = NearbyPeer("a", "b", "LAN", "local", "fixture", "127.0.0.1", automatic = true)
        left.vault.saveNearbyPeer(left.vault.sessionGeneration, null, lan)
        left.vault.upsert(login)
        exchange(left, right)
        right.reopen()
        val received = right.vault.getAll().single()
        assertEquals(login.notes, received.notes)
        right.vault.upsert(received.copy(notes = "round-2"))
        exchange(right, left)
        left.reopen()
        val change = left.snapshot()
        left.vault.applyNearby(left.vault.sessionGeneration, NearbyReview(change.peer!!, 0, 0, change.changes), setOf(login.id), 100)
        exchange(left, right)
        left.reopen()
        assertEquals("round-2", left.vault.getAll().single().notes)
        assertEquals(login.id, left.vault.getAll().single().id)
        assertEquals(lan, left.vault.nearbySnapshot(left.vault.sessionGeneration).peer)
        assertEquals(listOf(lan.pairId), left.vault.automaticDevices(left.vault.sessionGeneration))
        assertTrue(left.snapshot().changes.isEmpty())
        assertTrue(right.snapshot().records.isEmpty())
    }

    @Test fun continuousIdleThenNewRecordAndRevoke() = devices { left, right ->
        exchange(left, right, continuous = true) { a, b ->
            assertEquals(0, a.rounds.receive())
            assertEquals(0, b.rounds.receive())
            left.vault.upsert(login)
            assertEquals(1, b.rounds.receive())
            a.rounds.receive()
        }
        right.reopen()
        assertEquals(login.title, right.vault.getAll().single().title)
        val trusted = checkNotNull(left.peer())
        left.vault.saveNearbyPeer(left.vault.sessionGeneration, trusted, null)
        sync.revoke(trusted)
        left.reopen()
        assertNull(left.peer())
    }

    @Test fun sendOnlyOtpHistoryProtectedFieldAttachmentAndTrashReview() = devices { left, right ->
        val bytes = ByteArray(600_000) { (it % 193).toByte() }
        val blob = left.vault.putAttachmentContent("file", bytes)
        val file = VaultAttachment("file", VaultAttachment.SOURCE_LOCAL, "sample.bin", sizeBytes = bytes.size.toLong(),
            sha256Hex = blob.sha256Hex, localPath = blob.encryptedPath, wrappedCek = blob.wrappedCek,
            downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        left.vault.upsert(login.copy(attachments = listOf(file), customFields = listOf(VaultCustomField("f", "field", "value", true)),
            passwordHistory = listOf(VaultPasswordHistoryEntry("h", "previous", 1234))))
        val otp = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", period = 45, digits = 8, algorithm = "SHA256")
        left.vault.saveSecureItem(VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "OTP", authenticator = otp), 100)
        right.vault.upsert(login.copy(id = "private", title = "Not sent"))
        exchange(left, right, NearbyMode.SEND, NearbyMode.RECEIVE)
        right.reopen()
        assertEquals(1, left.vault.getAll().size)
        val imported = right.vault.getAll().single { it.title == login.title }
        assertTrue(imported.customFields.single().isProtected)
        assertEquals("previous", imported.passwordHistory.single().password)
        assertContentEquals(bytes, right.vault.readAttachmentContent(imported.attachments.single().id))
        assertEquals(otp.secret, right.vault.getSecureItems().single().authenticator?.secret)
        left.vault.softDelete(login.id, 2000)
        exchange(left, right, NearbyMode.SEND, NearbyMode.RECEIVE)
        right.reopen()
        val snapshot = right.snapshot()
        assertTrue(snapshot.changes.single().remote.isDeleted)
        val review = NearbyReview(snapshot.peer!!, 0, 0, snapshot.changes)
        right.vault.upsert(imported.copy(notes = "edited during review"))
        assertFails { right.vault.applyNearby(right.vault.sessionGeneration, review, setOf(imported.id), 3000) }
        val fresh = right.snapshot()
        right.vault.applyNearby(right.vault.sessionGeneration, NearbyReview(fresh.peer!!, 0, 0, fresh.changes), emptySet(), 4000)
        right.reopen()
        assertFalse(right.vault.getAll().single { it.id == imported.id }.isDeleted)
    }

    @Test fun conflictingDirectionsFailAndRetryDoesNotDuplicateOrAutoDelete() = devices { left, right ->
        left.vault.upsert(login)
        exchange(left, right)
        assertFailsWith<IllegalStateException> { exchange(left, right, NearbyMode.SEND, NearbyMode.SEND) }
        assertFailsWith<IllegalStateException> { exchange(right, left, NearbyMode.RECEIVE, NearbyMode.RECEIVE) }
        left.vault.softDelete(login.id, 1000)
        exchange(left, right)
        val pending = right.snapshot()
        val reviewed = pending.changes.single()
        assertTrue(reviewed.remote.isDeleted)
        assertFalse(right.vault.getAll().single().isDeleted)
        right.vault.applyNearby(right.vault.sessionGeneration, NearbyReview(pending.peer!!, 0, 0, pending.changes),
            setOf(reviewed.local.id), 2000)
        right.reopen()
        assertTrue(right.snapshot().changes.isEmpty())
        assertTrue(right.vault.getAll().none { !it.isDeleted })
    }

    @Test fun lossOfAuthorityInsideCommitCannotRestoreTrustOrInstallLateRecords() = devices { left, _ ->
        val gen = left.vault.sessionGeneration
        val peer = NearbyPeer("a", "b", "test", "id", "key", "", rtc = true)
        val session = RtcSession(RtcOptions(RtcSettings()), Prompts(), left.vault, gen, null, authorized = { false })
        assertFailsWith<CancellationException> { session.save(peer) }
        assertNull(left.peer())
        left.vault.saveNearbyPeer(gen, null, peer)
        val incoming = NearbyReceived(listOf(login.copy(id = "nearby-site")), 0)
        assertFailsWith<CancellationException> {
            left.vault.receiveNearby(gen, peer, incoming, checkAccess = session::guard)
        }
        left.reopen()
        assertTrue(left.vault.getAll().isEmpty())
        assertEquals(peer, left.peer())
        val retry = left.vault.receiveNearby(left.vault.sessionGeneration, peer, incoming)
        assertEquals(1, retry.added)
        left.vault.receiveNearby(left.vault.sessionGeneration, retry.peer, incoming)
        left.reopen()
        assertEquals(login.title, left.vault.getAll().single().title)
    }

    @Test fun cancelledVerificationDoesNotCreateTrust() = devices { left, _ ->
        val ui = Prompts()
        val generation = left.vault.sessionGeneration
        val session = RtcSession(RtcOptions(RtcSettings()), ui, left.vault, generation, null, authorized = { true })
        val task = launch { sync.webRtc(session) }
        assertTrue(ui.codes.receive().validRtcCode("P"))
        left.vault.lock()
        task.cancelAndJoin()
        left.reopen()
        assertFailsWith<CancellationException> { session.save(NearbyPeer("a", "b", "late", "pair", "key", "", rtc = true)) }
        assertNull(left.peer())
    }

    @Test fun preservingUnknownFieldsDoesNotShareThemAcrossPeers() {
        val peer = NearbyPeer("a", "b", "test", "pair", "key", "", rtc = true)
        val extra = Json.parseToJsonElement("""{"extensions":{"counter":18446744073709551615},"future":true}""").jsonObject
        val row = NearbyRecord(login = login)
        val wire = row.wireFor(peer.copy(wireExtras = mapOf(login.id to extra)))
        assertEquals(extra, wire.wireExtras())
        assertNull(row.wireFor(peer).wireExtras())
        assertFalse(("MRTC1:P:" + "a".repeat(32768)).validRtcCode("P"))
        assertFalse("MRTC1:T:乱码".validRtcCode("T"))
    }
}
