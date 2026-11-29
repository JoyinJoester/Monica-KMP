package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import javax.swing.JPanel
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.MaterialTheme
import com.monicapass.kmp.ui.providers.MdbxError
import kotlinx.coroutines.*
import kotlin.test.*

class MdbxDurableWorkspaceStateTest {
    @OptIn(ExperimentalTestApi::class)
    @Test fun committedMaintenanceMessageRemainsVisibleAcrossRepeatedFailure() {
        runDesktopComposeUiTest {
            val problem = mutableStateOf<MdbxProblem?>(MdbxProblem.SAVED_REFRESH)
            setContent { MaterialTheme { problem.value?.let { MdbxError(it) } } }
            val message = "Saved to the vault. The display or confirmation could not finish. Refresh or reopen to check the result; do not repeat this save."
            repeat(3) {
                runOnIdle { problem.value = null }
                runOnIdle { problem.value = MdbxProblem.SAVED_REFRESH }
                onNodeWithText(message).assertIsDisplayed()
            }
        }
    }
    private fun secrets() = object : SecureSecretStore {
        val values = mutableMapOf<String, ByteArray>()
        override suspend fun put(alias: String, secret: ByteArray) { values[alias] = secret.copyOf() }
        override suspend fun get(alias: String) = values[alias]?.copyOf()
        override suspend fun contains(alias: String) = alias in values
        override suspend fun delete(alias: String) { values.remove(alias)?.fill(0) }
    }

    @Test fun committedSaveClosesEditorBeforeRefreshOrAcknowledgmentFailure() = runBlocking<Unit> {
        for (failure in listOf("none", "refresh", "ack")) {
            val failAck = failure == "ack"
            val root = Files.createTempDirectory("mdbx-state-durable-")
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            assertEquals(VaultCreateResult.Success, vault.create("synthetic-local-master"))
            val access = DesktopMdbxJournalAccess(vault, root.resolve("installation"), secrets())
            val actual = DesktopMdbxWorkspaceGateway(DesktopExchangeFileGateway(JPanel()), access)
            var fault = false
            val gateway = object : MdbxWorkspaceGateway by actual {
                override fun session(location: String): MdbxWorkspaceSession {
                    val original = actual.session(location)
                    return object : MdbxWorkspaceSession by original {
                        override suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult =
                            original.write(expected, change).also { fault = failure != "none" }
                        override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean): MdbxPage<MdbxFolder> {
                            if (fault) error("synthetic projection failure after durable save")
                            return original.folders(cursor, expected, deleted)
                        }
                        override suspend fun acknowledgeOperation(operation: MdbxPendingOperation) {
                            if (failAck && fault) error("synthetic ACK interruption")
                            original.acknowledgeOperation(operation)
                        }
                    }
                }
            }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val state = MdbxWorkspaceState(vault, scope, gateway)
            val connection = SavedMdbxConnection(root.resolve("vault.mdbx").toString(), "synthetic")
            try {
                state.show(); settle(state)
                state.connect(connection, "synthetic-native-master", null, true, false) { }; settle(state)
                assertTrue(state.unlocked); assertNull(state.problem)
                var editorClosed = false
                state.saveFolder("created-once") { editorClosed = true }; settle(state)
                assertTrue(editorClosed, "successful save must close editor before fallible ACK/refresh")
                assertEquals(if (failure == "none") null else MdbxProblem.SAVED_REFRESH, state.problem)
                val confirmed = assertNotNull(state.lastCommittedOperation)
                assertEquals("COMMITTED", confirmed.status)
                if (failAck) assertEquals(listOf(confirmed), state.pendingOperations)
                else assertTrue(state.pendingOperations.isEmpty())
                state.lock(); fault = false
                val cold = actual.session(connection.location)
                try {
                    val revision = cold.open("synthetic-native-master", null, false, false)
                    assertEquals(listOf("created-once"), cold.folders(expected = revision).items.map { it.title })
                    val pending = cold.pendingOperations()
                    if (failAck) {
                        assertEquals(confirmed, pending.single())
                        assertEquals("COMMITTED", pending.single().status)
                        cold.acknowledgeOperation(pending.single())
                    } else assertTrue(pending.isEmpty())
                    assertTrue(cold.pendingOperations().isEmpty())
                } finally { cold.lock() }
            } finally { state.lock(); scope.cancel(); vault.lock() }
        }
    }

    @Test fun identityEncryptionRejectsScopeTamperOldGenerationAndProfileButDeviceIdentityPersists() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-installation-identity-")
        val store = secrets()
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertEquals(VaultCreateResult.Success, vault.create("synthetic-profile-one"))
        val first = DesktopMdbxJournalAccess(vault, root, store)
        val device = first.deviceId()
        val generation = vault.sessionGeneration
        val metadata = "synthetic-operation-identity".toByteArray()
        val encrypted = vault.sealNativeOperationIdentity("scope-one", metadata, generation)
        assertContentEquals(metadata, vault.openNativeOperationIdentity("scope-one", encrypted, generation))
        assertFails { vault.openNativeOperationIdentity("scope-two", encrypted, generation) }
        val corrupt = encrypted.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFails { vault.openNativeOperationIdentity("scope-one", corrupt, generation) }
        vault.invalidateSessionAccess()
        assertFails { vault.openNativeOperationIdentity("scope-one", encrypted, generation) }
        vault.lock(); assertEquals(VaultOpenResult.Success, vault.unlock("synthetic-profile-one"))
        assertEquals(device, DesktopMdbxJournalAccess(vault, root, store).deviceId())
        assertContentEquals(metadata, vault.openNativeOperationIdentity("scope-one", encrypted, vault.sessionGeneration))
        val other = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertEquals(VaultCreateResult.Success, other.create("synthetic-profile-two"))
        assertEquals(device, DesktopMdbxJournalAccess(other, root, store).deviceId())
        assertFails { other.openNativeOperationIdentity("scope-one", encrypted, other.sessionGeneration) }
        store.delete("mdbx-native-installation-v1")
        assertFails { DesktopMdbxJournalAccess(other, root, store).deviceId() }
        vault.lock(); other.lock(); encrypted.fill(0); corrupt.fill(0); metadata.fill(0)
    }

    @Test fun exactCommittedReviewRetriesLostAckResponseAndRepeatedRefreshWithoutAnotherSave() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-state-ack-response-")
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertEquals(VaultCreateResult.Success, vault.create("synthetic-local-master"))
        val actual = DesktopMdbxWorkspaceGateway(DesktopExchangeFileGateway(JPanel()),
            DesktopMdbxJournalAccess(vault, root.resolve("installation"), secrets()))
        var ackFailure = true
        var projectionFailure = false
        lateinit var real: MdbxWorkspaceSession
        val gateway = object : MdbxWorkspaceGateway by actual {
            override fun session(location: String): MdbxWorkspaceSession {
                real = actual.session(location)
                return object : MdbxWorkspaceSession by real {
                    override suspend fun acknowledgeOperation(operation: MdbxPendingOperation) {
                        real.acknowledgeOperation(operation)
                        if (ackFailure) error("synthetic lost response after successful ACK")
                    }
                    override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean): MdbxPage<MdbxFolder> {
                        if (projectionFailure) error("synthetic repeated refresh failure")
                        return real.folders(cursor, expected, deleted)
                    }
                }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val state = MdbxWorkspaceState(vault, scope, gateway)
        try {
            state.show(); settle(state)
            state.connect(SavedMdbxConnection(root.resolve("vault.mdbx").toString(), "synthetic"),
                "synthetic-native-master", null, true, false) {}; settle(state)
            state.saveFolder("created-once") {}; settle(state)
            val exact = assertNotNull(state.lastCommittedOperation)
            assertEquals(listOf(exact), state.pendingOperations)
            assertEquals(MdbxProblem.SAVED_REFRESH, state.problem)
            assertTrue(real.pendingOperations().isEmpty())
            val revision = real.folders().revision
            val commits = real.history(revision).items.map { it.id }
            fun backups() = Files.list(root.resolve(".monica-mdbx-recovery")).use { stream ->
                stream.map { it.fileName.toString() }.sorted().toList()
            }
            val before = backups()
            repeat(2) {
                state.reviewOperation(exact); settle(state)
                assertEquals(listOf(exact), state.pendingOperations)
                assertEquals(MdbxProblem.SAVED_REFRESH, state.problem)
            }
            ackFailure = false; projectionFailure = true
            state.reviewOperation(exact); settle(state)
            assertTrue(state.pendingOperations.isEmpty())
            assertEquals(MdbxProblem.SAVED_REFRESH, state.problem)
            repeat(2) {
                state.refresh(); settle(state)
                assertEquals(MdbxProblem.SAVED_REFRESH, state.problem)
            }
            projectionFailure = false
            state.refresh(); settle(state)
            assertNull(state.problem)
            assertEquals(listOf("created-once"), state.folders.map { it.title })
            assertEquals(commits, real.history(revision).items.map { it.id })
            assertEquals(before, backups())
            // A later unrelated read must not inherit the earlier saved result.
            projectionFailure = true
            state.refresh(); settle(state)
            assertEquals(MdbxProblem.FAILED, state.problem)
            state.lock(); assertNull(state.lastCommittedOperation)
        } finally { state.lock(); scope.cancel(); vault.lock() }
    }

    private suspend fun settle(state: MdbxWorkspaceState) = withTimeout(20_000) {
        while (state.busy) delay(10)
    }

    @Test fun ownedPickerWaitsForForegroundButLockAndOrdinaryBackgroundRevokeIt() = runBlocking<Unit> {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertEquals(VaultCreateResult.Success, vault.create("synthetic-picker-master"))
        var selected = CompletableDeferred<ByteArray?>()
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override suspend fun chooseKey() = selected.await()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val state = MdbxWorkspaceState(vault, scope, gateway)
        try {
            var delivered: ByteArray? = null
            state.chooseKey { delivered = it }
            withTimeout(5_000) { while (!state.selectionPending) delay(5) }
            state.updateForeground(false, retainOwnedSelection = true)
            selected.complete(byteArrayOf(1,2,3)); delay(50)
            assertNull(delivered); assertTrue(state.busy)
            state.updateForeground(true); settle(state)
            assertContentEquals(byteArrayOf(1,2,3), delivered)
            delivered?.fill(0); delivered = null
            selected = CompletableDeferred()
            state.chooseKey { delivered = it }
            withTimeout(5_000) { while (!state.selectionPending) delay(5) }
            state.updateForeground(false, retainOwnedSelection = true)
            val late = byteArrayOf(4,5,6)
            selected.complete(late); delay(50)
            state.lock(); state.updateForeground(true); delay(50)
            assertNull(delivered); assertContentEquals(ByteArray(3), late)
            selected = CompletableDeferred()
            state.chooseKey { delivered = it }
            withTimeout(5_000) { while (!state.selectionPending) delay(5) }
            state.updateForeground(false)
            assertFalse(state.busy); assertFalse(state.selectionPending)
            assertNull(delivered)
        } finally { state.lock(); scope.cancel(); vault.lock() }
    }
    @Test fun retainedPickerPolicyRevokesAtSameForegroundAndWipesReturnedSecrets() = runBlocking<Unit> {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertEquals(VaultCreateResult.Success, vault.create("synthetic-policy-master"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            for (attachment in listOf(false, true)) for (revoke in listOf(false, true)) {
                val selected = CompletableDeferred<ByteArray?>()
                val returned = CompletableDeferred<Unit>()
                val bytes = byteArrayOf(31, 32, 33)
                val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
                    override val available = true
                    override suspend fun chooseKey() = selected.await().also { returned.complete(Unit) }
                    override suspend fun chooseAttachment() = selected.await()?.let {
                        returned.complete(Unit); MdbxUpload("synthetic.txt", "text/plain", it)
                    }
                }
                val state = MdbxWorkspaceState(vault, scope, gateway)
                var deliveries = 0
                if (attachment) state.chooseAttachment { deliveries++ } else state.chooseKey { deliveries++ }
                withTimeout(5_000) { while (!state.selectionPending) delay(5) }
                state.updateForeground(false, retainOwnedSelection = true)
                state.updateForeground(false, retainOwnedSelection = true)
                selected.complete(bytes); returned.await(); delay(30)
                assertTrue(state.selectionPending); assertEquals(0, deliveries)
                repeat(3) { state.updateForeground(false, retainOwnedSelection = true) }
                if (revoke) state.updateForeground(false, retainOwnedSelection = false)
                state.updateForeground(true); settle(state)
                withTimeout(5_000) { while (revoke && bytes.any { it != 0.toByte() }) delay(5) }
                assertEquals(if (revoke) 0 else 1, deliveries)
                if (revoke) assertContentEquals(ByteArray(3), bytes)
                else assertContentEquals(byteArrayOf(31, 32, 33), bytes)
                state.lock(); bytes.fill(0)
            }
        } finally { scope.cancel(); vault.close() }
    }

    @Test fun childEditorSelectionCoroutineIsCancelledByWorkspaceLock() = runBlocking<Unit> {
        val root=Files.createTempDirectory("mdbx-child-picker-")
        val vault=SecureVaultService(MemoryVaultStorage(),JvmVaultCrypto(defaultKdfIterations=10_000))
        assertEquals(VaultCreateResult.Success,vault.create("synthetic-child-password"))
        val native=DesktopMdbxWorkspaceGateway(DesktopExchangeFileGateway(JPanel()),DesktopMdbxJournalAccess(vault,root.resolve("identity"),secrets()))
        var continuation:CancellableContinuation<MdbxUpload?>?=null
        val gateway=object:MdbxWorkspaceGateway by native {
            override suspend fun chooseAttachment():MdbxUpload?=suspendCancellableCoroutine { continuation=it }
        }
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val state=MdbxWorkspaceState(vault,scope,gateway)
        try {
            state.connect(SavedMdbxConnection(root.resolve("vault.mdbx").toString(),"synthetic"),"synthetic-native",null,true,false){};settle(state)
            assertTrue(state.unlocked)
            val child=scope.async { state.chooseContentAttachment() }
            withTimeout(5_000) { while(continuation==null)delay(5) }
            state.updateForeground(false,retainOwnedSelection=true)
            assertTrue(continuation!!.isActive)
            state.lock();child.join()
            assertTrue(child.isCancelled);assertFalse(continuation!!.isActive)
            assertFalse(state.selectionPending);assertFalse(state.unlocked)
        } finally { state.lock();scope.cancel();vault.close() }
    }

}
