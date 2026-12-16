package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultNoteDraft
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.PasswordCsvCodec
import com.monicapass.kmp.exchange.PasswordCsvRecord
import com.monicapass.kmp.exchange.PortableVaultCodec
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import com.monicapass.kmp.vault.VaultStorage
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test
import kotlin.test.*

/** Real state/service/crypto with a synchronous fault-injectable file fixture; no native data is read. */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopDropAndCloseSafetyTest {
    @Test fun mixedBitwardenDropDoesNotPartiallyWriteAndValidDropRetainsRulesOnColdRead() = runTest {
        withUnlocked { fixture, state ->
            val login = """{"id":"a","name":"Test","type":1,"login":{"uris":[{"uri":"https://example.test","match":5}]}}"""
            val before = fixture.file.readBytes()
            suspend fun drop(items: String) {
                val bytes = """{"items":[$items],"exportedAtEpochMillis":10}""".encodeToByteArray()
                assertTrue(state.receiveDesktopDrop("test.json") { bytes })
                advanceUntilIdle()
                state.importPendingShare()
                advanceUntilIdle()
                assertTrue(bytes.all { it == 0.toByte() })
            }
            drop("""$login,{"type":99,"id":"hidden"}""")
            assertNotNull(state.exchangeError)
            assertFalse(state.exchangeError!!.contains("hidden"))
            assertContentEquals(before, fixture.file.readBytes())
            drop(login)
            assertNull(state.exchangeError)
            val records = state.fileReview as FileImportReview.Records
            assertEquals(ImportFormat.BITWARDEN, records.format)
            assertContentEquals(before, fixture.file.readBytes())
            state.confirmFileReview(records)
            advanceUntilIdle()
            assertTrue(fixture.coldEntries().single().hostMatchWebsites.isEmpty())
            state.previewCsvExport()
            advanceUntilIdle()
            val review = assertNotNull(state.csvReview)
            state.lock()
            advanceUntilIdle()
            assertNull(state.csvReview)
            state.exportPasswordCsv(review)
            assertFalse(state.exchangeBusy)
        }
    }

    @Test fun lockedAndUnsupportedDropsNeverReadAndOnlyCsvOrJsonCanEnterReview() = runTest {
        withUnlocked { fixture, state ->
            var reads = 0
            val before = fixture.file.readBytes()
            state.lock()
            advanceUntilIdle()
            assertFalse(state.receiveDesktopDrop("synthetic.csv") { reads++; byteArrayOf(1) })
            assertEquals(0, reads)
            state.unlock(MASTER)
            advanceUntilIdle()
            listOf("synthetic.mkv", "synthetic.txt", "synthetic.csv.exe", "synthetic.json.zip").forEach { name ->
                assertFalse(state.receiveDesktopDrop(name) { reads++; byteArrayOf(1) })
            }
            assertEquals(0, reads)
            listOf("synthetic.CSV" to "text/csv", "synthetic.JSON" to "application/json").forEach { (name, mime) ->
                val bytes = byteArrayOf(2, 3)
                assertTrue(state.receiveDesktopDrop(name) { reads++; bytes })
                advanceUntilIdle()
                assertEquals(name, state.pendingShareInput?.fileName)
                assertEquals(mime, state.pendingShareInput?.mimeType)
                assertSame(bytes, state.pendingShareInput?.bytes)
                state.dismissShareInput()
                assertTrue(bytes.all { it == 0.toByte() })
            }
            assertEquals(2, reads)
            assertContentEquals(before, fixture.file.readBytes())
        }
    }

    @Test fun readerReturningAfterLockAndReunlockCannotPublishAndItsBytesAreCleared() = runTest {
        withUnlocked { fixture, state ->
            val before = fixture.file.readBytes()
            val bytes = csv()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            assertTrue(state.receiveDesktopDrop("late.csv") {
                withContext(NonCancellable) { started.complete(Unit); release.await(); bytes }
            })
            runCurrent()
            assertTrue(started.isCompleted)
            try {
                state.lock()
                runCurrent()
                state.unlock(MASTER)
                advanceUntilIdle()
                assertTrue(state.isUnlocked)
                release.complete(Unit)
                advanceUntilIdle()
                assertNull(state.pendingShareInput)
                assertTrue(bytes.all { it == 0.toByte() })
                assertTrue(fixture.coldEntries().isEmpty())
                assertContentEquals(before, fixture.file.readBytes())
            } finally { release.complete(Unit); advanceUntilIdle() }
        }
    }

    @Test fun cancelledReviewClearsBytesAndImportHappensOnlyAfterExplicitConfirmation() = runTest {
        withUnlocked { fixture, state ->
            val before = fixture.file.readBytes()
            val cancelled = csv()
            assertTrue(state.receiveDesktopDrop("cancelled.csv") { cancelled })
            advanceUntilIdle()
            assertContentEquals(before, fixture.file.readBytes())
            assertTrue(fixture.coldEntries().isEmpty())
            state.dismissShareInput()
            assertTrue(cancelled.all { it == 0.toByte() })
            assertNull(state.pendingShareInput)
            assertContentEquals(before, fixture.file.readBytes())
            val entry = VaultEntry("confirmed", "Confirmed synthetic import", "synthetic-user", "synthetic-import-secret")
            val confirmed = PortableVaultCodec.encode(PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(entry)))
            assertTrue(state.receiveDesktopDrop("confirmed.json") { confirmed })
            advanceUntilIdle()
            assertContentEquals(before, fixture.file.readBytes())
            state.importPendingShare()
            advanceUntilIdle()
            assertNull(state.pendingShareInput)
            assertTrue(confirmed.all { it == 0.toByte() })
            assertContentEquals(before, fixture.file.readBytes())
            state.confirmFileReview(assertNotNull(state.fileReview))
            advanceUntilIdle()
            assertEquals(listOf(entry), fixture.coldEntries())
        }
    }

    @Test fun lockingBeforeQueuedConfirmedImportRunsClearsOwnedInputAndDoesNotWrite() = runTest {
        withUnlocked { fixture, state ->
            val before = fixture.file.readBytes()
            val bytes = csv()
            assertTrue(state.receiveDesktopDrop("queued.csv") { bytes })
            advanceUntilIdle()
            assertNotNull(state.pendingShareInput)
            state.importPendingShare()
            state.lock()
            advanceUntilIdle()
            assertTrue(bytes.all { it == 0.toByte() }, "A confirmed import cancelled before execution must still clear its owned bytes")
            assertNull(state.pendingShareInput)
            assertTrue(fixture.coldEntries().isEmpty())
            assertContentEquals(before, fixture.file.readBytes())
        }
    }

    @Test fun closeRejectsBusyOperationAndDirtyCancelKeepsWindowUntilExplicitDiscard() = runTest {
        withUnlocked { _, state ->
            val release = CompletableDeferred<Unit>()
            var closed = 0
            assertTrue(state.receiveDesktopDrop("busy.csv") { release.await(); csv() })
            state.requestDesktopClose { closed++ }
            assertTrue(state.desktopCloseBlocked)
            assertEquals(0, closed)
            release.complete(Unit)
            advanceUntilIdle()
            state.dismissShareInput()
            state.desktopCloseBlocked = false
            state.desktopWorkspace.enabled = true
            state.desktopWorkspace.retain("password.draft", emptyList()) { Any() }
            state.desktopWorkspace.track("password", true)
            state.requestDesktopClose { closed++ }
            assertTrue(state.desktopWorkspace.leaveConfirmationVisible)
            state.desktopWorkspace.cancelLeave()
            advanceUntilIdle()
            assertEquals(0, closed)
            assertTrue(state.isUnlocked)
            assertTrue(state.desktopWorkspace.hasUnsavedChanges)
            state.requestDesktopClose { closed++ }
            state.desktopWorkspace.discardAndLeave()
            advanceUntilIdle()
            assertEquals(1, closed)
            assertFalse(state.isUnlocked)
            assertEquals(0, state.desktopWorkspace.retainedValueCount)
        }
    }

    @Test fun failedNoteDraftCheckpointKeepsWindowAndRetryPreservesEncryptedDraft() = runTest {
        withUnlocked { fixture, state ->
            val before = fixture.file.readBytes()
            val draft = VaultNoteDraft(VaultNoteDraft.NEW_NOTE_KEY,
                VaultSecureItem("synthetic-note", VaultSecureItemType.NOTE, "Unsaved synthetic note", note = VaultNoteData("Retained synthetic content")))
            state.cacheNoteDraft(draft)
            var closed = 0
            fixture.storage.failWrites = true
            state.requestDesktopClose { closed++ }
            advanceUntilIdle()
            assertEquals(0, closed)
            assertTrue(state.desktopCloseBlocked)
            assertTrue(state.isUnlocked)
            assertContentEquals(before, fixture.file.readBytes())
            fixture.storage.failWrites = false
            state.desktopCloseBlocked = false
            state.requestDesktopClose { closed++ }
            advanceUntilIdle()
            assertEquals(1, closed)
            assertFalse(state.isUnlocked)
            val cold = fixture.newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                assertEquals(draft.item, cold.getNoteDrafts().single().item)
                assertFalse(fixture.file.readBytes().decodeToString().contains("Retained synthetic content"))
            } finally { cold.close() }
        }
    }

    private suspend fun TestScope.withUnlocked(block: suspend (Fixture, VaultAppState) -> Unit) {
        Fixture().use { fixture ->
            assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
            fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
            fixture.service.lock()
            val state = VaultAppState(fixture.service, this, nowEpochMillis = { 1000 })
            state.initialize()
            advanceUntilIdle()
            state.unlock(MASTER)
            advanceUntilIdle()
            assertTrue(state.isUnlocked)
            block(fixture, state)
            advanceUntilIdle()
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-desktop-drop-close-").toFile()
        val file = File(directory, "vault.mkv")
        val storage = Storage(file)
        val service = newService()
        fun newService() = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        suspend fun coldEntries(): List<VaultEntry> {
            val cold = newService()
            try { assertIs<VaultOpenResult.Success>(cold.unlock(MASTER)); return cold.getAll() }
            finally { cold.close() }
        }
        override fun close() {
            service.close()
            check(directory.name.startsWith("monica-desktop-drop-close-"))
            directory.deleteRecursively()
        }
    }
    private class Storage(private val file: File) : VaultStorage {
        var failWrites = false
        override suspend fun exists(): Boolean = file.isFile
        override suspend fun read(): ByteArray? = if (file.isFile) file.readBytes() else null
        override suspend fun write(data: ByteArray) {
            check(!failWrites) { "Synthetic draft storage failure" }
            file.writeBytes(data)
        }
    }
    private fun csv() = PasswordCsvCodec.encode(listOf(PasswordCsvRecord.fromEntry(
        VaultEntry("csv-entry", "Synthetic CSV import", "synthetic-csv-user", "synthetic-csv-secret"))))
    private companion object { const val MASTER = "Synthetic-Drop-Close-Master!" }
}
