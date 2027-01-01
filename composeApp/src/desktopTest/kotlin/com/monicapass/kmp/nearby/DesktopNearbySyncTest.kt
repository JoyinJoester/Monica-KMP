package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.*
import java.io.File
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assume.assumeTrue
import kotlin.test.*
import kotlinx.coroutines.*

class DesktopNearbySyncTest {
    @Test fun twoProcessesPairWithoutSecretsThenTransferOnlyEligibleLogins() = runBlocking {
        val binary = File(checkNotNull(System.getProperty("monica.nearby.testExecutable")))
        val host = DesktopNearbySync(binary, loopback = true)
        val guest = DesktopNearbySync(binary, loopback = true)
        val entry = VaultEntry("id1", "Test site", "alice", "synthetic", "https://example.invalid", "note")
        assertFalse(entry.copy(passkeyBindings = "bound").nearbyEligible())
        assertFalse(entry.copy(mdbxDatabaseId = 12L).nearbyEligible())
        assertFalse(entry.copy(wifiMetadata = "guest").nearbyEligible())
        assertFalse(entry.copy(creditCardExpiry = "12/30").nearbyEligible())
        val initial = NearbySnapshot(null, listOf(entry))
        val code = CompletableDeferred<String>()
        lateinit var left: NearbyPeer
        lateinit var right: NearbyPeer
        withTimeout(30000) {
            val server = async { host.transfer(NearbyMode.PAIR, initial, "", { code.complete(it) }, { left = it }, { fail() }) }
            guest.transfer(NearbyMode.PAIR, initial, code.await(), { fail() }, { right = it }, { fail() })
            server.await()
        }
        assertEquals(left.remoteId, right.localId)
        assertEquals(left.key, right.key)
        assertEquals("", left.journal)
        suspend fun transfer(login: VaultEntry): VaultEntry = withTimeout(25000) {
            val sender = async { host.transfer(NearbyMode.SEND, NearbySnapshot(left, listOf(login)), "", { fail() }, { left = it }, { fail() }) }
            lateinit var result: NearbyReceived
            guest.transfer(NearbyMode.RECEIVE, NearbySnapshot(right, emptyList()), "", { fail() }, { fail() }, { result = it })
            sender.await()
            assertEquals(0, result.skipped)
            result.entries.single()
        }
        // A cancelled wait must release the helper and leave the pairing usable for retry.
        val journalSaved = CompletableDeferred<Unit>()
        withTimeout(10000) {
            val interrupted = launch {
                host.transfer(NearbyMode.BOTH, NearbySnapshot(left, listOf(entry)), "", { fail() },
                    { left = it; journalSaved.complete(Unit) }, { fail() })
            }
            journalSaved.await()
            interrupted.cancelAndJoin()
        }
        val first = transfer(entry)
        assertEquals(entry.password, first.password)
        assertEquals(entry.notes, first.notes)
        assertFalse(first.nearbyEligible())
        val history = com.monicapass.kmp.domain.VaultPasswordHistoryEntry("test", entry.password, 1234567)
        val second = transfer(entry.copy(password = "revised", passwordHistory = listOf(history), category = "Work", isFavorite = true))
        assertEquals(history.lastUsedAtEpochMillis, second.passwordHistory.single().lastUsedAtEpochMillis)
        assertTrue(second.isFavorite)
        assertEquals("Work", second.category)
        left = left.copy(received = mapOf(entry.id to "confirmed"))
        val deleted = transfer(entry.copy(isDeleted = true, deletedAtEpochMillis = 10))
        assertEquals(first.id, deleted.id)
        assertTrue(deleted.isDeleted)
        assertFalse(transfer(entry).isDeleted)
        assertEquals(first.id, second.id)
        assertEquals("revised", second.password)
        assertFalse(left.journal.contains("synthetic"))

        val other = entry.copy(id = "id2", title = "Another site")
        right = right.copy(received = mapOf(second.id to "previous"))
        suspend fun exchange(mode: NearbyMode) = withTimeout(25000) {
            lateinit var fromGuest: NearbyReceived
            val server = async {
                host.transfer(NearbyMode.BOTH, NearbySnapshot(left, listOf(entry)), "", { fail() },
                    { left = it }, { fromGuest = it })
            }
            val reply = second.copy(password = "return edit")
            var received: NearbyReceived? = null
            guest.transfer(mode, NearbySnapshot(right, listOf(other), listOf(reply)), "", { fail() },
                { right = it }, { received = it })
            server.await()
            if (mode == NearbyMode.BOTH) {
                assertEquals(entry.password, received!!.entries.single().password)
                assertEquals(entry.id, fromGuest.bindings[second.id])
                assertEquals("return edit", fromGuest.entries.single { it.id == second.id }.password)
            } else {
                assertNull(received)
                assertEquals(other.title, fromGuest.entries.single().title)
            }
        }
        exchange(NearbyMode.BOTH)
        exchange(NearbyMode.SEND)
        exchange(NearbyMode.BOTH)
    }

    // Set MONICA_NEARBY_EMULATOR to the AVD serial after installing the device test APK.
    @Test fun exchangeWithAndroidEmulator() = runBlocking<Unit> {
        val serial = System.getenv("MONICA_NEARBY_EMULATOR")
        assumeTrue(serial?.matches(Regex("emulator-[0-9]+")) == true)
        val host = DesktopNearbySync(File(checkNotNull(System.getProperty("monica.nearby.testExecutable"))), loopback = true)
        val adb = File(System.getenv("ANDROID_HOME"), "platform-tools/adb" +
            if (System.getProperty("os.name").startsWith("Windows")) ".exe" else "")
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 30_000
            val process = ProcessBuilder(adb.absolutePath, "-s", serial, "shell", "am", "instrument", "-w",
                "-e", "nearbyHostPort", server.localPort.toString(), "-e", "class",
                "com.monicapass.kmp.nearby.AndroidNearbyNativeDeviceTest#exchangeWithDesktopHost",
                "com.monicapass.kmp.devicetest/androidx.test.runner.AndroidJUnitRunner").redirectErrorStream(true).start()
            try {
                withTimeout(90_000) {
                    server.accept().use { socket ->
                        val output = DataOutputStream(socket.getOutputStream())
                        lateinit var peer: NearbyPeer
                        // Emulator NAT only forwards discovery from the guest to the host. Pair
                        // until the normal device-ID election chooses the desktop as listener.
                        do {
                            host.transfer(NearbyMode.PAIR, NearbySnapshot(null, emptyList()), "", {
                                output.writeUTF(it.replace(":127.0.0.1:", ":10.0.2.2:"))
                                output.flush()
                            }, { peer = it }, { fail() })
                            assertEquals("Monica Android", peer.name)
                        } while (peer.localId < peer.remoteId)
                        try {
                            peer = peer.copy(fullVault = true)
                            repeat(5) { index ->
                                val login = VaultEntry("desktop", "Desktop", "demo", "desktop-$index")
                                var received = false
                                val snapshot = if (index == 4) expandedSnapshot(peer, login) else NearbySnapshot(peer, listOf(login))
                                val delivered = host.transfer(NearbyMode.BOTH, snapshot, "",
                                    { fail() }, { peer = it }) { incoming ->
                                    assertEquals(0, incoming.skipped)
                                    assertEquals("phone-$index", incoming.entries.single().password)
                                    if (index == 4) {
                                        val items = incoming.records.mapNotNull { it.secure }
                                        assertEquals(45, items.single { it.authenticator != null }.authenticator?.period)
                                        assertEquals("0000", items.single { it.bankCard != null }.bankCard?.cardNumber)
                                        assertEquals(VaultNoteData("phone note", listOf("Label")), items.single { it.note != null }.note)
                                    }
                                    received = true
                                }
                                assertTrue(delivered && received)
                            }
                        } finally { host.revoke(peer) }
                    }
                    assertTrue(process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS))
                    val report = process.inputStream.bufferedReader().readText()
                    assertTrue("OK (1 test)" in report, report)
                }
            } finally { process.destroy() }
        }
    }

    private fun expandedSnapshot(peer: NearbyPeer, login: VaultEntry): NearbySnapshot {
        val bytes = ByteArray(600_000) { (it % 191).toByte() }
        val file = VaultAttachment("sample", VaultAttachment.SOURCE_LOCAL, "sample.bin", "application/octet-stream",
            bytes.size.toLong(), bytes.sha256Hex(), createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        val root = VaultFolderNode(java.util.UUID.randomUUID().toString(), "Root")
        val child = VaultFolderNode(java.util.UUID.randomUUID().toString(), "Child", root.id)
        val edited = login.copy(isFavorite = true, attachments = listOf(file),
            customFields = listOf(VaultCustomField("field", "Label", "protected field", true)),
            passwordHistory = listOf(VaultPasswordHistoryEntry("history", "older", 1234567)))
        return NearbySnapshot(peer, listOf(edited), records = listOf(NearbyRecord(login = edited, path = listOf(root, child))),
            readAsset = { _, _ -> bytes.copyOf() })
    }
}
