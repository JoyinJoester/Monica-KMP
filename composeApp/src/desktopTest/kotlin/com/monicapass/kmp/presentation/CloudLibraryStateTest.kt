package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class CloudLibraryStateTest {
    private fun fixture(test: suspend CoroutineScope.(CloudWorkspaceFixture, ProviderWorkspaceState) -> Unit): Unit = runBlocking {
        val f = CloudWorkspaceFixture(); val scope = CoroutineScope(coroutineContext + SupervisorJob()); val parent = f.parent(scope)
        try { f.prepare(); f.prepareNative(); parent.hydrate(); parent.show(); test(f, parent) }
        finally { parent.lock(); scope.cancel(); f.close() }
    }
    private suspend fun idle(state: CloudWorkspaceState) { withTimeout(10_000) { while (state.busy) delay(10) } }
    private suspend fun browse(state: CloudWorkspaceState) { state.show(); idle(state); state.browse(state.accounts.single()); idle(state) }
    private suspend fun attach(f: CloudWorkspaceFixture, parent: ProviderWorkspaceState, key: ByteArray? = null, copy: Boolean = false) {
        browse(parent.cloud); parent.cloud.openNative(f.file, "synthetic-native-master", key, CloudLibraryOptions("Personal", "Synthetic", true, copy)); idle(parent.cloud)
        assertNull(parent.cloud.problem); assertFalse(parent.cloud.visible); assertEquals(ProviderPage.KEEPASS, parent.page)
    }

    @Test fun verifiedAttachPersistsAliasThenReopenAndRefreshReadOriginalIdEvenAfterRemoteRename() = fixture { f, parent ->
        browse(parent.cloud); val old = f.bytes.copyOf()
        parent.cloud.openNative(f.file, "wrong-password", options = CloudLibraryOptions("Personal", rememberPassword = true)); idle(parent.cloud)
        assertEquals(CloudUiProblem.AUTHENTICATION, parent.cloud.problem); assertTrue(f.vault.getProviderConnections().cloudLibraries.isEmpty()); assertContentEquals(old, f.bytes)
        parent.cloud.openNative(f.file, "synthetic-native-master", options = CloudLibraryOptions("Personal", "Synthetic", true)); idle(parent.cloud)
        assertEquals("Personal", parent.activeName); assertTrue(parent.cloudNative)
        val reads = f.readCalls; f.rows[f.rows.indexOf(f.file)] = f.file.copy(name = "Server-renamed.kdbx")
        parent.reopenCloud(); assertNull(parent.keepassWorkspace); idle(parent.cloud)
        assertFalse(parent.cloud.visible); assertEquals("Personal", parent.activeName); assertTrue(f.readCalls > reads)
        assertEquals(f.file.key, f.vault.getProviderConnections().cloudLibraries.single().key)
    }

    @Test fun copiedCompositeKeyColdReopensAndOriginalCallerBytesAreWiped() = fixture { f, parent ->
        val original = ByteArray(32) { (it + 1).toByte() }; f.prepareNative(original)
        val submitted = original.copyOf(); attach(f, parent, submitted, true); assertContentEquals(ByteArray(32), submitted)
        val saved = f.vault.getProviderConnections().cloudLibraries.single(); assertTrue(saved.keyFileRequired); assertNotNull(saved.keyFileBase64)
        parent.lock(); f.vault.lock(); assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-master")); parent.hydrate(); parent.show()
        parent.cloud.showLibrary(f.file.key); idle(parent.cloud)
        assertFalse(parent.cloud.visible); assertNull(parent.cloud.problem); assertEquals("Personal", parent.activeName)
        assertContentEquals(original, ByteArray(32) { (it + 1).toByte() })
    }

    @Test fun keyFileOnlyLibraryColdReopensWithoutRequiringOrRememberingAPassword() = fixture { f, parent ->
        val key = ByteArray(32) { (it + 1).toByte() }; f.prepareNative(key, password = "")
        val original = f.bytes.copyOf(); val submitted = key.copyOf()
        browse(parent.cloud)
        parent.cloud.openNative(f.file, "", submitted, CloudLibraryOptions("Key only", rememberPassword = false, keepKeyCopy = true))
        idle(parent.cloud)
        assertNull(parent.cloud.problem); assertEquals(ProviderPage.KEEPASS, parent.page)
        assertContentEquals(ByteArray(32), submitted)
        val saved = f.vault.getProviderConnections().cloudLibraries.single()
        assertNull(saved.password); assertNotNull(saved.keyFileBase64); assertFalse(saved.passwordRequired)
        parent.lock(); f.vault.lock(); assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-master"))
        parent.hydrate(); parent.show(); parent.cloud.showLibrary(f.file.key); idle(parent.cloud)
        assertNull(parent.cloud.problem); assertFalse(parent.cloud.visible)
        assertNull(parent.cloud.savedOpening); assertNotNull(parent.keepassWorkspace)
        assertEquals("Key only", parent.activeName); assertEquals(saved, f.vault.getProviderConnections().cloudLibraries.single())
        assertContentEquals(original, f.bytes)

        parent.home(); parent.cloud.showLibrary(f.file.key, forceCredentials = true); idle(parent.cloud)
        val settings = assertNotNull(parent.cloud.savedOpening)
        assertFalse(settings.needsPassword); assertFalse(settings.needsKeyFile)
        parent.cloud.unlockSaved(settings, null, options = CloudLibraryOptions("Key only", keepKeyCopy = false)); idle(parent.cloud)
        val noCopy = f.vault.getProviderConnections().cloudLibraries.single()
        assertFalse(noCopy.passwordRequired); assertNull(noCopy.password); assertNull(noCopy.keyFileBase64)
        parent.reopenCloud(); idle(parent.cloud)
        val request = assertNotNull(parent.cloud.savedOpening)
        assertFalse(request.needsPassword); assertTrue(request.needsKeyFile)
        val selected = key.copyOf(); parent.cloud.unlockSaved(request, null, selected); idle(parent.cloud)
        assertContentEquals(ByteArray(32), selected); assertNull(parent.cloud.problem); assertFalse(parent.cloud.visible)
        assertEquals(noCopy, f.vault.getProviderConnections().cloudLibraries.single()); assertContentEquals(original, f.bytes)
    }

    @Test fun keyWithoutCopyRequiresNewSelectionAndTemporaryOverrideDoesNotRewriteRememberedSettings() = fixture { f, parent ->
        val original = ByteArray(32) { (it + 1).toByte() }; f.prepareNative(original)
        attach(f, parent, original.copyOf(), false)
        val saved = f.vault.getProviderConnections().cloudLibraries.single(); assertNull(saved.keyFileBase64); assertTrue(saved.keyFileRequired)
        parent.reopenCloud(); idle(parent.cloud); val request = assertNotNull(parent.cloud.savedOpening)
        assertTrue(request.needsKeyFile); assertFalse(request.needsPassword)
        val next = original.copyOf(); parent.cloud.unlockSaved(request, null, next); parent.cloud.closeSavedOpening(false); idle(parent.cloud)
        assertContentEquals(ByteArray(32), next); assertFalse(parent.cloud.visible); assertEquals(saved, f.vault.getProviderConnections().cloudLibraries.single())
    }

    @Test fun disconnectedOriginalAccountAndReplacedLibraryRejectReopenAndLatePublication() = fixture { f, parent ->
        attach(f, parent); val saved = f.vault.getProviderConnections().cloudLibraries.single()
        f.vault.removeCloudAccount(f.account, f.vault.sessionGeneration); parent.reopenCloud(); idle(parent.cloud)
        assertEquals(CloudUiProblem.ACCOUNT_CHANGED, parent.cloud.problem); assertEquals(saved, f.vault.getProviderConnections().cloudLibraries.single())
        f.vault.saveCloudAccount(f.account, null, f.vault.sessionGeneration); f.readRelease = CompletableDeferred()
        val oldReads = f.readCalls; parent.cloud.showLibrary(f.file.key)
        withTimeout(5000) { while (f.readCalls == oldReads) delay(10) }
        f.vault.removeCloudLibrary(saved, f.vault.sessionGeneration); f.readRelease!!.complete(Unit); idle(parent.cloud)
        assertEquals(CloudUiProblem.CONFLICT, parent.cloud.problem); assertNull(parent.keepassWorkspace)
        assertTrue(f.vault.getProviderConnections().cloudLibraries.isEmpty())
    }

    @Test fun unsavedNativeRefreshUsesOriginalFileAndLockCancelsRememberedLateResult() = fixture { f, parent ->
        browse(parent.cloud); parent.cloud.openNative(f.file, "synthetic-native-master"); idle(parent.cloud)
        assertTrue(f.vault.getProviderConnections().cloudLibraries.isEmpty()); parent.reopenCloud(); idle(parent.cloud)
        val requested = assertNotNull(parent.cloud.transientOpening)
        parent.cloud.openNative(requested, "synthetic-native-master", options = CloudLibraryOptions("Personal", rememberPassword = true)); parent.cloud.closeTransientOpening(false); idle(parent.cloud)
        val reads = f.readCalls; f.readRelease = CompletableDeferred(); parent.reopenCloud()
        withTimeout(5000) { while (f.readCalls == reads) delay(10) }
        parent.lock(); f.vault.lock(); f.readRelease!!.complete(Unit); delay(50)
        assertNull(parent.keepassWorkspace); assertFalse(parent.cloud.visible)
        assertIs<VaultOpenResult.Success>(f.vault.unlock("synthetic-master")); assertEquals(1, f.vault.getProviderConnections().cloudLibraries.size)
    }
}
