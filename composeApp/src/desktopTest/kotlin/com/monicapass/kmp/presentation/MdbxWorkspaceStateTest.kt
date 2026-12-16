package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.providers.SavedWebDavConnection
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class MdbxWorkspaceStateTest {
    @Test fun manualFlushRespectsAccountCooldownAndLockCancelsDelayedRetry() = runBlocking<Unit> {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("local-master")
        val account = SavedWebDavConnection("dav", "DAV", WebDavAccount("https://example.invalid/dav", "user", "fixture"))
        val before = vault.getProviderConnections()
        vault.saveProviderConnections(before.copy(webDav = listOf(account)), vault.sessionGeneration, before)
        val revision = object : MdbxRevision {}
        val times = mutableListOf<Long>()
        val session = object : MdbxWorkspaceSession {
            override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean) = revision
            override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) = MdbxPage<MdbxFolder>(emptyList(), null, revision)
            override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = error("unused")
            override suspend fun reveal(id: String, expected: MdbxRevision) = error("unused")
            override suspend fun write(expected: MdbxRevision, change: MdbxChange) = error("unused")
            override suspend fun synchronizeRemote(account: SavedWebDavConnection, path: String): MdbxSyncSummary {
                times += System.nanoTime()
                throw WebDavException(WebDavErrorKind.RATE_LIMITED, "limited", 429, 300)
            }
            override fun lock() {}
        }
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        try {
            val binding = MdbxSyncBinding(account.id, "test.mdbx", automatic = false)
            state.connect(SavedMdbxConnection("path", "name", remoteSync = binding), "password", null, false, false) {}
            withTimeout(5_000) { while (state.busy) yield() }
            state.flushRemote()
            withTimeout(5_000) { while (!state.remoteSyncFailed) delay(5) }
            repeat(3) { state.flushRemote() }
            withTimeout(5_000) { while (times.size < 2) delay(5) }
            assertTrue(times[1] - times[0] >= 300_000_000L)
            state.flushRemote(); yield(); state.lock(true); delay(400)
            assertEquals(2, times.size)
        } finally { state.lock(true); vault.close() }
    }

    @Test fun lateNativeOpenAfterLockCannotPersistConnectionOrRestoreTitles() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("local-master")
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val revision = object : MdbxRevision {}
        var closes = 0
        val session = object : MdbxWorkspaceSession {
            override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): MdbxRevision = withContext(NonCancellable) {
                started.complete(Unit); release.await(); revision
            }
            override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) = MdbxPage(listOf(MdbxFolder("id", "secret title", null, false)), null, revision)
            override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean): MdbxPage<MdbxItem> = error("not called")
            override suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail = error("not called")
            override suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult = error("not called")
            override fun lock() { closes++ }
        }
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        try {
            state.connect(SavedMdbxConnection("path", "name"), "password", null, false, false) { fail("late open published") }
            started.await(); state.lock(true); release.complete(Unit); yield(); delay(50)
            assertFalse(state.unlocked); assertFalse(state.busy); assertNull(state.detail)
            assertTrue(state.folders.isEmpty()); assertTrue(state.saved.isEmpty()); assertTrue(closes >= 1)
            assertTrue(vault.getProviderConnections().localMdbx.isEmpty())
        } finally { release.complete(Unit); state.lock(true); vault.close() }
    }
    @Test fun uncertainWriteLocksNativeSessionAndRequiresReopen() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("local-master")
        val revision = object : MdbxRevision {}
        var writes = 0; var locks = 0
        val folder = MdbxFolder("folder", "Work", null, false)
        val session = object : MdbxWorkspaceSession {
            override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean) = revision
            override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) = MdbxPage(listOf(folder), null, revision)
            override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = MdbxPage<MdbxItem>(emptyList(), null, revision)
            override suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail = error("unused")
            override suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult {
                writes++; throw MdbxWorkspaceException(MdbxProblem.UNCERTAIN)
            }
            override fun lock() { locks++ }
        }
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        try {
            state.connect(SavedMdbxConnection("path", "name"), "password", null, false, false) {}; yield()
            assertTrue(state.unlocked)
            state.select(folder); yield()
            state.saveLogin(MdbxLoginDraft("Account"), null) {}; yield()
            assertEquals(1, writes); assertFalse(state.unlocked); assertNull(state.detail); assertTrue(locks > 0)
            assertEquals(MdbxProblem.UNCERTAIN, state.problem)
            state.saveLogin(MdbxLoginDraft("Account"), null) {}; yield()
            assertEquals(1, writes, "An unknown save is never automatically retried")
        } finally { state.lock(true); vault.close() }
    }

    @Test fun attachmentPickerCancelledByBackgroundClearsLateBytes() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("local-master")
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val bytes = "synthetic selected file".encodeToByteArray()
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override suspend fun chooseAttachment(): MdbxUpload = withContext(NonCancellable) {
                started.complete(Unit); release.await(); MdbxUpload("test.txt", "text/plain", bytes)
            }
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        try {
            state.chooseAttachment { fail("Background picker result was published") }
            started.await(); assertTrue(state.selectionPending)
            state.updateForeground(false); release.complete(Unit); yield(); delay(30)
            assertTrue(bytes.all { it == 0.toByte() }); assertFalse(state.selectionPending)
        } finally { release.complete(Unit); state.lock(true); vault.close() }
    }

    @Test fun cancelledChildPickerAndBackgroundBothClearNonCancellableLateContent() = runBlocking {
        for (background in listOf(false, true)) {
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            vault.create("local-master")
            val revision = object : MdbxRevision {}
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val bytes = byteArrayOf(4, 2, 0, -1)
            var writes = 0
            val session = object : MdbxWorkspaceSession {
                override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean) = revision
                override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) = MdbxPage<MdbxFolder>(emptyList(), null, revision)
                override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = MdbxPage<MdbxItem>(emptyList(), null, revision)
                override suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail = error("unused")
                override suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult { writes++; error("unused") }
                override fun lock() {}
            }
            val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
                override val available = true
                override fun session(location: String) = session
                override suspend fun chooseAttachment(): MdbxUpload = withContext(NonCancellable) {
                    entered.complete(Unit); release.await(); MdbxUpload("late.bin", null, bytes)
                }
            }
            val state = MdbxWorkspaceState(vault, this, gateway)
            try {
                state.connect(SavedMdbxConnection("fixture", "fixture"), "native-master", null, false, false) {}
                yield(); assertTrue(state.unlocked)
                val selection = launch { assertTrue(runCatching { state.chooseContentAttachment() }.isFailure, "Cancelled content was returned") }
                entered.await(); assertTrue(state.selectionPending)
                if (background) state.updateForeground(false) else selection.cancel()
                release.complete(Unit); selection.join()
                assertTrue(bytes.all { it == 0.toByte() }); assertFalse(state.selectionPending)
                assertEquals(0, writes); assertTrue(vault.getAll().isEmpty()); assertTrue(vault.getSecureItems().isEmpty())
            } finally { release.complete(Unit); state.lock(true); vault.close() }
        }
    }
}
