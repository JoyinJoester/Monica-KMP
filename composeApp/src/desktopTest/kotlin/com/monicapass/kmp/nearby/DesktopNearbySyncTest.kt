package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultEntry
import java.io.File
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
}
