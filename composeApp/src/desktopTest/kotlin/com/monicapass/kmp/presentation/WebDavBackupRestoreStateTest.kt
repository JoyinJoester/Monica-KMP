package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

class WebDavBackupRestoreStateTest {
    private class BackupDav : MemoryDav() {
        val file = WebDavPath("demo.mkv-backup")
        var etag: String? = null
        var offline = false
        var beforeReturn: suspend () -> Unit = {}
        val buffers = mutableListOf<ByteArray>()

        override suspend fun list(directory: WebDavPath) = super.list(directory).map { it.copy(etag = etag) }
        override suspend fun read(file: WebDavPath, maxBytes: Int): WebDavRead {
            if (offline) throw WebDavException(WebDavErrorKind.NETWORK, "Offline")
            val result = super.read(file, maxBytes)
            buffers.add(result.bytes)
            beforeReturn()
            return result.copy(revision = result.revision.copy(etag = etag))
        }
    }

    private class Fixture(scope: CoroutineScope) {
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), workerContext = Dispatchers.Unconfined)
        val dav = BackupDav()
        var callbacks = 0
        val state = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway,
            webDavFactory = { dav }, onVaultRestored = { callbacks++ })
        val entry get() = state.webDavEntries.single()

        suspend fun settle() = withTimeout(10_000) { while (state.busy) delay(5) }
        suspend fun review(): RemoteBackupReview {
            state.reviewRemoteBackup(entry)
            settle()
            return assertNotNull(state.remoteBackupReview, state.problem.toString())
        }

        fun assertRejected(before: ByteArray?) {
            assertEquals(0, callbacks)
            assertNull(state.selectedRemoteBackup)
            assertNull(state.remoteBackupReview)
            assertContentEquals(before, storage.bytes)
        }
    }

    private fun exercise(etag: String? = null, block: suspend Fixture.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        with(Fixture(scope)) {
            try {
                assertEquals(VaultCreateResult.Success, vault.create(MASTER))
                dav.etag = etag
                dav.objects[dav.file] = vault.exportEncryptedBackup()
                state.hydrate()
                state.show()
                state.connectWebDav("Test", WebDavAccount("https://synthetic.invalid", "u", "p"))
                settle()
                assertNull(state.problem)
                block()
                assertEquals(0, dav.creates + dav.replaces)
                assertTrue(dav.buffers.all { bytes -> bytes.all { it == 0.toByte() } })
            } finally {
                scope.cancel()
                state.lock()
                vault.close()
            }
        }
    }

    @Test fun successfulRestoreConsumesReviewOnceAndSurvivesColdReopen() = exercise {
        val review = review()
        state.restoreRemoteBackup(review, MASTER)
        settle()
        state.restoreRemoteBackup(review, MASTER)
        assertEquals(1, callbacks)
        assertEquals(2, dav.buffers.size)
        assertNull(state.remoteBackupReview)
        vault.lock()
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
        try {
            assertEquals(VaultOpenResult.Success, cold.unlock(MASTER))
            assertTrue(cold.getProviderConnections().webDav.isEmpty())
        } finally { cold.close() }
    }

    @Test fun changedListingRevisionAndStaleSelectionAreRejected() = exercise("\"first\"") {
        val before = storage.read()
        state.reviewRemoteBackup(entry.copy())
        settle()
        assertTrue(dav.buffers.isEmpty())
        assertEquals(ProviderProblem.CONFLICT, state.problem)
        dav.etag = "\"second\""
        state.reviewRemoteBackup(entry)
        settle()
        assertEquals(ProviderProblem.CONFLICT, state.problem)
        assertRejected(before)
    }

    @Test fun sameLengthSubstitutionIsRejectedEvenWhenEtagIsMissingWeakOrReused() {
        for (tag in listOf(null, "W/\"same\"", "\"same\"")) exercise(tag) {
            val before = storage.read()
            val review = review()
            val bytes = dav.objects.getValue(dav.file)
            bytes[0] = (bytes[0].toInt() xor 1).toByte()
            state.restoreRemoteBackup(review, MASTER)
            settle()
            assertEquals(ProviderProblem.CONFLICT, state.problem)
            assertRejected(before)
        }
    }

    @Test fun failedReadWrongPasswordAndNewerLocalEditsConsumeTheReviewWithoutWriting() = exercise {
        val before = storage.read()
        val disconnected = review()
        dav.offline = true
        state.restoreRemoteBackup(disconnected, MASTER)
        settle()
        assertEquals(ProviderProblem.FAILED, state.problem)
        assertRejected(before)
        dav.offline = false
        state.restoreRemoteBackup(review(), "incorrect password")
        settle()
        assertEquals(ProviderProblem.AUTHENTICATION, state.problem)
        assertRejected(before)
        val stale = review()
        vault.saveUiPreferences(vault.getUiPreferences().copy(language = "de"))
        val updated = storage.read()
        state.restoreRemoteBackup(stale, MASTER)
        settle()
        assertEquals(ProviderProblem.CONFLICT, state.problem)
        assertRejected(updated)
    }

    @Test fun lateResponsesAfterCancelBackgroundOrLockCannotRestore() {
        for (stop in listOf(ProviderWorkspaceState::cancelRemoteBackupReview, ProviderWorkspaceState::suspendForBackground,
            ProviderWorkspaceState::lock)) exercise {
            val before = storage.read()
            val review = review()
            val reading = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            dav.beforeReturn = {
                reading.complete(Unit)
                withContext(NonCancellable) { resume.await() }
            }
            state.restoreRemoteBackup(review, MASTER)
            withTimeout(10_000) { reading.await() }
            stop(state)
            resume.complete(Unit)
            withTimeout(10_000) { while (dav.buffers.last().any { it != 0.toByte() }) delay(5) }
            settle()
            state.restoreRemoteBackup(review, MASTER)
            assertEquals(2, dav.buffers.size)
            assertRejected(before)
        }
    }

    private companion object { const val MASTER = "Synthetic local master" }
}
