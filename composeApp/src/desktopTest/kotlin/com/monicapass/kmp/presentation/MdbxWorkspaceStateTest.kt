package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.SavedWebDavConnection
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class MdbxWorkspaceStateTest {
    private class SyncSession : MdbxWorkspaceSession {
        private val revision = object : MdbxRevision {}
        val times = mutableListOf<Long>()
        var rateLimited = false
        var unconfirmed = false
        var review: suspend () -> MdbxSyncStatus = { MdbxSyncStatus.VERIFIED }
        var receipts = emptyList<MdbxPendingOperation>()
        override suspend fun pendingOperations() = receipts
        override suspend fun reviewRemote(account: SavedWebDavConnection, path: String) = review()
        override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean) = revision
        override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) =
            MdbxPage<MdbxFolder>(emptyList(), null, revision)
        override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = error("unused")
        override suspend fun reveal(id: String, expected: MdbxRevision) = error("unused")
        override suspend fun write(expected: MdbxRevision, change: MdbxChange) = error("unused")
        override suspend fun synchronizeRemote(account: SavedWebDavConnection, path: String): MdbxSyncSummary {
            times += System.nanoTime()
            if (unconfirmed) throw MdbxSyncException(MdbxSyncStatus.UNCONFIRMED, 800)
            if (rateLimited) throw WebDavException(WebDavErrorKind.RATE_LIMITED, "limited", 429, 300)
            return MdbxSyncSummary(1, 0, 0, 0, 0)
        }
        override fun lock() {}
    }

    private fun withRemote(block: suspend (SecureVaultService, MdbxWorkspaceState, SyncSession) -> Unit) = runBlocking<Unit> {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("local-master")
        val account = SavedWebDavConnection("dav", "DAV", WebDavAccount("https://example.invalid/dav", "user", "fixture"))
        val before = vault.getProviderConnections()
        vault.saveProviderConnections(before.copy(webDav = listOf(account)), vault.sessionGeneration, before)
        val session = SyncSession()
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override val remoteSyncAvailable = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        try {
            val binding = MdbxSyncBinding(account.id, "test.mdbx", automatic = false)
            state.connect(SavedMdbxConnection("path", "name", remoteSync = binding), "password", null, false, false) {}
            state.awaitIdle()
            block(vault, state, session)
        } finally { state.lock(true); vault.close() }
    }

    private suspend fun MdbxWorkspaceState.awaitIdle() = withTimeout(5_000) { while (busy) delay(5) }

    @Test fun folderSearchHasIndependentPagesAndRevokesLateResults() = runBlocking<Unit> {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("local-master")
        val revision = object : MdbxRevision {}
        val target = MdbxFolder("folder", "Folder", null, false)
        val original = MdbxItem("first", target.id, "login", "First", 1u, false)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val session = object : MdbxWorkspaceSession by SyncSession() {
            override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) =
                MdbxPage(listOf(target), null, revision)
            override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) =
                MdbxPage(listOf(original.copy(deleted = deleted)), "ordinary", revision)
            override suspend fun searchItems(expected: MdbxRevision, query: String, folder: String, type: String?,
                deleted: Boolean, cursor: String?): MdbxPage<MdbxItem> {
                assertEquals(target.id, folder)
                if (query == "late") {
                    started.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                }
                val row = original.copy(id = cursor ?: query, title = query, deleted = deleted)
                return MdbxPage(listOf(row), if (cursor == null) "second" else null, revision)
            }
            override suspend fun reveal(id: String, expected: MdbxRevision) = MdbxDetail(original.copy(id = id), "{}")
        }
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        suspend fun settled() = withTimeout(5000) { while (state.busy || state.searching) delay(5) }
        try {
            state.connect(SavedMdbxConnection("path", "test"), "password", null, false, false) {}
            settled()
            state.select(target)
            settled()
            state.query = "late"
            withTimeout(5000) { started.await() }
            state.query = "match"
            settled()
            release.complete(Unit)
            state.more()
            settled()
            assertEquals(listOf("match", "second"), state.visibleItems.map { it.id })
            assertFalse(state.hasMore)
            state.reveal(state.visibleItems.last())
            settled()
            assertEquals("second", state.detail?.item?.id)
            state.query = ""
            assertEquals(listOf(original), state.visibleItems)
            assertTrue(state.hasMore)
            state.query = "trash"
            state.toggleTrash()
            settled()
            assertTrue(state.visibleItems.single().deleted)
            state.query = "cancel"
            state.lock()
            assertFalse(state.searching)
            assertTrue(state.visibleItems.isEmpty())
        } finally { release.complete(Unit); state.lock(true); vault.close() }
    }

    @Test fun unknownAndRestrictedRowsCannotEnterWriteBatchesOrRevealUnknownPayloads() = runBlocking<Unit> {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("local-master")
        val revision = object : MdbxRevision {}
        var folder = MdbxFolder("folder", "Folder", null, false)
        val allowed = MdbxItem("allowed", folder.id, "api-token", "Allowed", 1u, false)
        val restricted = allowed.copy(id = "restricted", writeAllowed = false)
        val future = allowed.copy(id = "future", schema = 2u)
        val page = MdbxPage(listOf(allowed, restricted, future), null, revision)
        val other = MdbxFolder("other", "Other", null, false)
        val writable = allowed.copy(id = "writable", folderId = other.id)
        val session = object : MdbxWorkspaceSession by SyncSession() {
            override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) =
                MdbxPage(listOf(folder, other), null, revision)
            override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = page
            override suspend fun apiTokens(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) =
                if (folder == other.id) MdbxPage(listOf(writable), null, revision) else page
        }
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, this, gateway)
        try {
            state.connect(SavedMdbxConnection("path", "test"), "password", null, false, false) {}
            state.awaitIdle()
            state.select(folder)
            state.awaitIdle()
            assertEquals(page.items, state.items)
            state.reveal(future)
            state.trashItem(restricted) { fail() }
            state.trashItem(future) { fail() }
            assertFalse(state.busy)
            state.showTokenCollection()
            state.awaitIdle()
            state.selectAllTokens()
            assertEquals(listOf(allowed), state.selectedTokens)
            folder = folder.copy(writeAllowed = false)
            state.refresh()
            state.awaitIdle()
            assertTrue(state.policyReadOnly)
            assertFalse(state.canCreate)
            state.selectAllTokens()
            assertTrue(state.selectedTokens.isEmpty())
            state.closeTokenCollection()
            state.awaitIdle()
            state.root()
            state.showTokenCollection()
            state.awaitIdle()
            assertTrue(state.canWrite)
            assertEquals(page.items, state.visibleTokens)
            state.toggleToken(allowed)
            assertTrue(state.selectedTokens.isEmpty())
            state.selectAllTokens()
            assertTrue(state.selectedTokens.isEmpty())
            state.more()
            state.awaitIdle()
            assertEquals(page.items + writable, state.visibleTokens)
            state.selectAllTokens()
            assertEquals(listOf(writable), state.selectedTokens)
        } finally { state.lock(true); vault.close() }
    }

    @Test fun bothSearchEntrancesOpenOnlyReviewedTypesAndRevokeIdenticalReopenedLibraries() = runBlocking<Unit> {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("local-master")
        val first = MdbxFolder("first", "Restricted", null, false, writeAllowed = false)
        val second = MdbxFolder("second", "Writable", null, false)
        val types = listOf("login", "api-token", "note", "totp", "card", "billing-address", "document-ref",
            "payment-account", "steam-mafile", "passkey")
        val rows = types.map { MdbxItem(it, if (it == "note") first.id else second.id, it, "Same title", 1u, false,
            writeAllowed = it != "card") }
        val ignored = listOf(rows.first().copy(id = "future", schema = 2u), rows.first().copy(id = "deleted", deleted = true),
            rows.first().copy(id = "unknown", type = "future"))
        val rev = object : MdbxRevision {}
        val opened = mutableListOf<String>()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var wait = false
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = object : MdbxWorkspaceSession by SyncSession() {
                override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) =
                    if (cursor == null) MdbxPage(listOf(first), "next", rev) else MdbxPage(listOf(second), null, rev)
                override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) =
                    MdbxPage((rows + ignored).filter { it.folderId == folder }, null, rev)
                override suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail {
                    opened += location
                    if (wait) withContext(NonCancellable) { entered.complete(Unit); release.await() }
                    return MdbxDetail(rows.single { it.id == id }, "{}")
                }
            }
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, mdbxGateway = gateway)
        suspend fun connect(path: String) {
            state.mdbx.connect(SavedMdbxConnection(path, "Same name"), "fixture", null, false, false) {}
            state.mdbx.awaitIdle()
        }
        suspend fun search(quick: Boolean) {
            state.searchConnectedVaults(quick)
            withTimeout(5000) { while (state.searchBusy) delay(5) }
            assertEquals(types.toSet(), state.searchResults.map { it.mdbxType }.toSet())
            assertEquals(setOf("note", "card", "steam-mafile"), state.searchResults.filter { it.readOnly }.map { it.entryId }.toSet())
        }
        try {
            state.hydrate()
            connect("A")
            val initial = state.browserLoginValidity()
            assertTrue(initial())
            assertEquals("login", state.loginSources().single().summaries().single().id)
            search(true)
            val old = state.searchResults.first()
            connect("A")
            assertFalse(initial())
            assertFalse(state.searchVisible)
            connect("B")
            search(false)
            state.openSearchResult(old, { fail() }, { fail() })
            assertTrue(opened.isEmpty())
            for ((index, type) in types.withIndex()) {
                search(index % 2 == 0)
                val row = state.searchResults.single { it.mdbxType == type }
                assertEquals("B", row.sourceId)
                assertEquals("B", row.sourceName)
                state.openSearchResult(row, { fail() }, {})
                withTimeout(5000) { while (state.busy) delay(5) }
                assertEquals(type, state.mdbx.detail?.item?.type)
                assertEquals(type == "note", state.mdbx.policyReadOnly)
                assertEquals(type !in setOf("note", "card"), state.mdbx.canWrite && state.mdbx.detail!!.item.writeAllowed)
                state.mdbx.closeDetail()
            }
            assertEquals(List(types.size) { "B" }, opened)
            search(true)
            wait = true
            state.openSearchResult(state.searchResults.first(), { fail() }, { fail() })
            withTimeout(5000) { entered.await() }
            state.mdbx.lock()
            release.complete(Unit)
            withTimeout(5000) { while (state.busy) delay(5) }
            assertNull(state.mdbx.detail)
            assertTrue(state.searchResults.isEmpty())
        } finally { release.complete(Unit); state.lock(); vault.close() }
    }

    @Test fun reviewUsesCurrentBindingAndReceiptsAndLockRevokesLateResults() = withRemote { _, state, session ->
        val active = assertNotNull(state.connection)
        state.remoteEditorActive = true
        var reviews = 0
        session.review = { reviews++; MdbxSyncStatus.MISSING_BLOB }
        state.recheckRemote(active.copy())
        yield()
        assertEquals(0, reviews)
        state.recheckRemote(active)
        withTimeout(5_000) { while (state.remoteStatus != MdbxSyncStatus.MISSING_BLOB || state.busy) delay(5) }
        assertTrue(state.remoteSyncFailed)
        assertTrue(session.times.isEmpty())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        session.review = {
            started.complete(Unit)
            withContext(NonCancellable) { release.await() }
            MdbxSyncStatus.VERIFIED
        }
        state.recheckRemote(active)
        withTimeout(5_000) { started.await() }
        state.lock()
        release.complete(Unit)
        yield()
        assertNull(state.remoteStatus)
        assertNull(state.remoteReport)
        assertTrue(session.times.isEmpty())
    }

    @Test fun newlyDiscoveredUnknownReceiptBlocksReviewAndPublication() = withRemote { _, state, session ->
        val active = assertNotNull(state.connection)
        session.review = { fail("review must wait for local receipts") }
        session.receipts = listOf(MdbxPendingOperation("fixture", "proof", null, "UNKNOWN", "fixture-recovery"))
        state.recheckRemote(active)
        withTimeout(5_000) { while (state.pendingOperations.isEmpty() || state.busy) delay(5) }
        assertFalse(state.remoteActionsEnabled)
        state.flushRemote()
        yield()
        assertTrue(session.times.isEmpty())
        assertNull(state.remoteStatus)
    }

    @Test fun unconfirmedUploadStopsAutomaticPublicationAndReadOnlyReviewRespectsCooldown() = withRemote { _, state, session ->
        session.unconfirmed = true
        state.configureRemote("dav", "test.mdbx", automatic = true)
        withTimeout(5_000) { while (state.remoteStatus != MdbxSyncStatus.UNCONFIRMED || state.busy) delay(5) }
        state.refresh()
        state.awaitIdle()
        delay(1_050)
        assertEquals(1, session.times.size)
        state.flushRemote()
        withTimeout(5_000) { while (session.times.size < 2 || state.busy) delay(5) }
        val started = session.times.last()
        session.review = {
            assertTrue(System.nanoTime() - started >= 800_000_000L)
            MdbxSyncStatus.VERIFIED
        }
        state.recheckRemote(assertNotNull(state.connection))
        withTimeout(5_000) { while (state.remoteStatus != MdbxSyncStatus.VERIFIED || state.busy) delay(5) }
        assertEquals(2, session.times.size)
        assertNull(state.remoteReport)
    }

    @Test fun manualFlushRespectsAccountCooldownAndLockCancelsDelayedRetry() = withRemote { _, state, session ->
        session.rateLimited = true
        val times = session.times
        state.flushRemote()
        withTimeout(5_000) { while (!state.remoteSyncFailed) delay(5) }
        repeat(3) { state.flushRemote() }
        withTimeout(5_000) { while (times.size < 2) delay(5) }
        assertTrue(times[1] - times[0] >= 300_000_000L)
        state.flushRemote(); yield(); state.lock(true); delay(400)
        assertEquals(2, times.size)
    }

    @Test fun disconnectCancelsQueuedSyncPreservesOtherBindingsAndSurvivesReopen() = withRemote { vault, state, session ->
        val original = assertNotNull(state.connection)
        val before = vault.getProviderConnections()
        val other = original.copy(location = "other")
        val both = before.copy(localMdbx = listOf(original, other), defaultLoginSource = "mdbx:path")
        vault.saveProviderConnections(both, vault.sessionGeneration, before)
        state.flushRemote()
        withTimeout(5_000) { while (state.remoteReport == null || state.busy) delay(5) }
        state.remoteEditorActive = true
        state.flushRemote()
        yield()
        state.disconnectRemote(original)
        state.awaitIdle()
        state.remoteEditorActive = false
        state.flushRemote()
        delay(600)
        assertEquals(1, session.times.size)
        assertTrue(state.unlocked)
        assertNull(state.remoteReport)
        val detached = original.copy(remoteSync = null)
        assertEquals(detached, state.connection)
        assertEquals(listOf(detached, other), state.saved)
        state.lock(true)
        vault.lock()
        assertIs<VaultOpenResult.Success>(vault.unlock("local-master"))
        assertEquals(both.copy(localMdbx = listOf(detached, other)), vault.getProviderConnections())
        state.connect(original, "password", null, false, false) {}
        state.awaitIdle()
        assertEquals(detached, state.connection)
        state.configureRemote("dav", "test.mdbx", automatic = false)
        withTimeout(5_000) { while (session.times.size < 2 || state.busy) delay(5) }
        assertEquals(original, state.connection)
        state.disconnectRemote(original)
        state.awaitIdle()
        assertEquals(MdbxProblem.CHANGED, state.problem)
        assertEquals(original, state.connection)
    }

    @Test fun concurrentRebindRejectsOldConfirmationAndQueuedUpload() = withRemote { vault, state, session ->
        val original = assertNotNull(state.connection)
        val before = vault.getProviderConnections()
        val changed = original.copy(remoteSync = MdbxSyncBinding("dav", "changed.mdbx"))
        val updated = before.copy(localMdbx = listOf(changed))
        vault.saveProviderConnections(updated, vault.sessionGeneration, before)
        state.disconnectRemote(original)
        state.awaitIdle()
        assertEquals(MdbxProblem.CHANGED, state.problem)
        assertEquals(updated, vault.getProviderConnections())
        state.flushRemote()
        withTimeout(5_000) { while (!state.remoteSyncFailed || state.busy) delay(5) }
        assertEquals(MdbxProblem.CHANGED, state.problem)
        assertTrue(session.times.isEmpty())
    }

    @Test fun oldDialogCannotReconfigureOrDisconnectAnIdenticalReopenedConnection() = withRemote { vault, state, session ->
        val original = assertNotNull(state.connection)
        val before = vault.getProviderConnections()
        state.lock(true)
        state.connect(original, "password", null, false, false) {}
        state.awaitIdle()
        assertEquals(original, state.connection)
        assertNotSame(original, state.connection)
        state.configureRemote("dav", "stale.mdbx", automatic = true, expected = original)
        state.awaitIdle()
        assertEquals(MdbxProblem.CHANGED, state.problem)
        state.disconnectRemote(original)
        state.awaitIdle()
        assertEquals(MdbxProblem.CHANGED, state.problem)
        assertEquals(before, vault.getProviderConnections())
        assertTrue(session.times.isEmpty())
    }

    @Test fun lockRevokesDisconnectConfirmation() = withRemote { vault, state, _ ->
        val expected = assertNotNull(state.connection)
        val before = vault.getProviderConnections()
        state.disconnectRemote(expected)
        state.lock(true)
        yield()
        assertNull(state.connection)
        assertEquals(before, vault.getProviderConnections())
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
