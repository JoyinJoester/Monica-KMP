package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class CloudWorkspaceStateTest {
    private fun fixture(saved: Boolean = true, test: suspend (CloudWorkspaceFixture, CloudWorkspaceState) -> Unit): Unit = runBlocking {
        val f = CloudWorkspaceFixture(); val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val state = f.state(scope)
        try { f.prepare(saved); state.show(); idle(state); test(f, state) }
        finally { state.lock(); scope.cancel(); f.close() }
    }
    private suspend fun idle(state: CloudWorkspaceState) { withTimeout(10_000) { while (state.busy) delay(10) } }
    private suspend fun browse(state: CloudWorkspaceState) { state.browse(state.accounts.single()); idle(state); assertNotNull(state.folder) }

    @Test fun browserHandoffSurvivesBlurAndViewDisposalButActualLockRejectsLateAuthorization() = fixture(saved = false) { f, state ->
        f.authRelease = CompletableDeferred(); state.signIn(CloudProvider.ONEDRIVE)
        withTimeout(5000) { while (f.authCalls == 0) delay(10) }
        state.updateFocused(false); state.releaseView()
        assertTrue(state.busy); assertTrue(state.authenticating); assertTrue(state.visible)
        f.authRelease!!.complete(Unit); idle(state)
        assertEquals(listOf(f.account), f.vault.getProviderConnections().cloudAccounts)
        state.updateFocused(true); idle(state)
        f.authRelease = CompletableDeferred(); state.signIn(CloudProvider.ONEDRIVE, state.accounts.single())
        withTimeout(5000) { while (f.authCalls < 2) delay(10) }
        state.lock(); f.vault.lock(); f.authRelease!!.complete(Unit)
        assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-master")); delay(50)
        assertEquals(listOf(f.account), f.vault.getProviderConnections().cloudAccounts); assertFalse(state.visible)
    }

    @Test fun explicitCancelCannotPublishLateAuthOrClearItsSuccessor() = fixture(saved = false) { f, state ->
        f.authRelease = CompletableDeferred(); state.signIn(CloudProvider.ONEDRIVE)
        withTimeout(5000) { while (f.authCalls == 0) delay(10) }
        val old = f.authRelease!!; state.cancel(); f.authRelease = null
        state.signIn(CloudProvider.ONEDRIVE); idle(state); old.complete(Unit); delay(30)
        assertEquals(2, f.authCalls); assertEquals(listOf(f.account), f.vault.getProviderConnections().cloudAccounts); assertNull(state.problem)
    }

    @Test fun selectionUsesStableIdsAndFilteringOrBlurRevokesInvisibleRows() = fixture { f, state ->
        f.rows.add(f.file.copy(key = f.file.key.copy(itemId = "same-name")))
        browse(state); assertEquals(3, state.entries.size)
        state.select(f.file.key); assertEquals(f.file.key, state.selected!!.key)
        state.updateQuery("Folder"); assertNull(state.selection); assertEquals(listOf(f.folder), state.displayed)
        state.updateFocused(false); assertTrue(state.entries.isEmpty()); assertNull(state.selection)
        state.updateFocused(true); idle(state); assertEquals(3, state.entries.size)
    }

    @Test fun canceledCreationKeepsEncryptedIntentAcrossColdReopenAndReviewNeverRetries() = fixture { f, state ->
        browse(state); f.createRelease = CompletableDeferred(); state.createFolder("New folder")
        withTimeout(5000) { while (f.createCalls == 0) delay(10) }
        val pending = f.vault.getProviderConnections().pendingCloudFolders.values.single()
        state.cancel(); f.createRelease!!.complete(Unit); delay(50)
        assertEquals(pending, f.vault.getProviderConnections().pendingCloudFolders.values.single())
        state.hide(); f.vault.lock(); assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-master"))
        state.show(); idle(state); browse(state); assertFalse(state.canCreateFolder)
        state.createFolder("New folder"); assertEquals(1, f.createCalls)
        state.inspectFolder(state.pendingHere!!); idle(state)
        val review = assertNotNull(state.folderReview); assertEquals(1, review.matches.size)
        state.acknowledgeFolder(review); idle(state)
        assertTrue(f.vault.getProviderConnections().pendingCloudFolders.isEmpty()); assertEquals(1, f.createCalls); assertTrue(state.canCreateFolder)
    }

    @Test fun unknownCreationAndChangedReviewRetainMarkerWhileKnownSuccessClearsIt() = fixture { f, state ->
        browse(state); f.createError = CloudFileException(CloudFileFailure.WRITE_UNCERTAIN); state.createFolder("New folder"); idle(state)
        assertEquals(CloudUiProblem.UNCERTAIN, state.problem); assertNotNull(state.pendingHere)
        state.inspectFolder(state.pendingHere!!); idle(state); val review = assertNotNull(state.folderReview); assertTrue(review.matches.isEmpty())
        f.rows.add(f.folder.copy(key = f.folder.key.copy(itemId = "external"), name = "New folder"))
        state.acknowledgeFolder(review); idle(state); assertEquals(CloudUiProblem.CONFLICT, state.problem); assertNotNull(state.pendingHere)
        state.inspectFolder(state.pendingHere!!); idle(state); state.acknowledgeFolder(state.folderReview!!); idle(state)
        f.createError = null; state.createFolder("Another"); idle(state)
        assertEquals(2, f.createCalls); assertNull(state.problem); assertTrue(f.vault.getProviderConnections().pendingCloudFolders.isEmpty())
    }

    @Test fun staleWholePageSaveCannotEraseOrResurrectFolderIntentsAndGenerationRejectsRemoval() = fixture { f, state ->
        val old = f.vault.getProviderConnections(); val generation = f.vault.sessionGeneration
        val pending = PendingCloudFolder(f.vault.createEntryId(), f.root.key, "New folder", 1000)
        f.vault.beginCloudFolder(pending, generation); val marked = f.vault.getProviderConnections()
        f.vault.saveProviderConnections(old, generation, expected = f.vault.getProviderConnections()); assertEquals(marked.pendingCloudFolders, f.vault.getProviderConnections().pendingCloudFolders)
        assertFailsWith<IllegalStateException> { f.vault.beginCloudFolder(pending.copy(id = f.vault.createEntryId()), generation) }
        state.lock(); f.vault.lock(); f.vault.unlock("synthetic-master")
        assertFailsWith<IllegalStateException> { f.vault.finishCloudFolder(pending, generation) }
        f.vault.finishCloudFolder(pending, f.vault.sessionGeneration); f.vault.saveProviderConnections(marked, f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
        assertTrue(f.vault.getProviderConnections().pendingCloudFolders.isEmpty())
    }

    @Test fun nativeOpenAdoptsRealOriginalDatabaseAndRejectedInputsWipeKeyBytes() = fixture { f, state ->
        browse(state); state.updateFocused(false)
        val rejected = byteArrayOf(1,2,3); state.openNative(f.file, "password", rejected); assertContentEquals(ByteArray(3), rejected)
        state.updateFocused(true); idle(state); state.hide(); f.prepareNative()
        val parentScope = CoroutineScope(Dispatchers.Default + SupervisorJob()); val parent = f.parent(parentScope)
        try {
            parent.hydrate(); parent.show(); withTimeout(10_000) { while (parent.busy) delay(10) }
            parent.cloud.show(); idle(parent.cloud); browse(parent.cloud)
            parent.cloud.openNative(f.file, "synthetic-native-master"); idle(parent.cloud)
            assertNull(parent.cloud.problem); assertFalse(parent.cloud.visible); assertEquals(ProviderPage.KEEPASS, parent.page)
            assertEquals("NativeRoot", parent.keepassWorkspace!!.groups.first().name); assertTrue(parent.writeFrozen); assertTrue(f.readCalls > 0)
        } finally { parent.lock(); parentScope.cancel() }
    }

    @Test fun invalidNamesAndDisconnectNeverMutateRemoteFiles() = fixture { f, state ->
        browse(state); state.createFolder("../invalid"); assertEquals(CloudUiProblem.INVALID_NAME, state.problem); assertEquals(0, f.createCalls)
        state.disconnect(state.accounts.single()); idle(state)
        assertTrue(state.accounts.isEmpty()); assertNull(state.activeAccount); assertEquals(2, f.rows.size); assertEquals(0, f.createCalls)
    }
}
