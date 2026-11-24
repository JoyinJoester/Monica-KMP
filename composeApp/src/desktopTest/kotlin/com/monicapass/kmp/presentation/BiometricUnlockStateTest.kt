package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.BiometricAuthenticationKind
import com.monicapass.kmp.platform.BiometricAuthenticator
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import com.monicapass.kmp.vault.VaultStorage
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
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

/** Real encrypted file/service/session behavior, with synthetic platform consent and byte ownership. */
@OptIn(ExperimentalCoroutinesApi::class)
class BiometricUnlockStateTest {
    @Test fun wrongEnablePasswordNeverPromptsHelloOrReplacesTheExistingSession() = runTest {
        withFixture { fixture, state ->
            val before = fixture.file.readBytes()
            val generation = fixture.service.sessionGeneration
            state.enableBiometric("Synthetic-Wrong-Password!")
            advanceUntilIdle()
            assertEquals(0, fixture.auth.calls)
            assertTrue(fixture.store.putBuffers.isEmpty())
            assertFalse(state.biometricEnabled)
            assertTrue(state.isUnlocked)
            assertEquals(generation, fixture.service.sessionGeneration)
            assertEquals(listOf(ENTRY), state.entries)
            assertContentEquals(before, fixture.file.readBytes())
            assertNotNull(state.exchangeError)
            enable(fixture, state)
            assertEquals(1, fixture.auth.calls)
            assertWiped(fixture.store.putBuffers)
        }
    }

    @Test fun disabledHelloDoesNotAuthenticateAndEnabledHelloReopensOriginalRecordsWithWipedReadBytes() = runTest {
        withFixture(unlocked = false) { fixture, state ->
            state.unlockWithBiometric()
            advanceUntilIdle()
            assertFalse(state.isUnlocked)
            assertEquals(0, fixture.auth.calls)
            assertTrue(fixture.store.getBuffers.isEmpty())
            state.unlock(MASTER)
            advanceUntilIdle()
            enable(fixture, state)
            val before = fixture.file.readBytes()
            state.lock()
            advanceUntilIdle()
            state.unlockWithBiometric()
            advanceUntilIdle()
            assertTrue(state.isUnlocked)
            assertTrue(state.usesWindowsHello)
            assertEquals(listOf(ENTRY), state.entries)
            assertEquals(2, fixture.auth.calls)
            assertEquals(1, fixture.store.getBuffers.size)
            assertWiped(fixture.store.getBuffers)
            assertWiped(fixture.store.putBuffers)
            assertContentEquals(before, fixture.file.readBytes())
            assertEquals(listOf(ENTRY), fixture.coldEntries())
        }
    }

    @Test fun rejectedAndCancelledHelloKeepCiphertextAndNormalMasterPasswordUnlockUsable() = runTest {
        withFixture { fixture, state ->
            enable(fixture, state)
            val before = fixture.file.readBytes()
            listOf(false, true).forEach { cancel ->
                state.lock()
                advanceUntilIdle()
                fixture.auth.accepted = false
                fixture.auth.cancelNext = cancel
                state.unlockWithBiometric()
                advanceUntilIdle()
                assertFalse(state.isUnlocked)
                assertFalse(state.isBusy)
                assertTrue(fixture.store.getBuffers.isEmpty())
                assertTrue(fixture.store.hasAlias())
                assertContentEquals(before, fixture.file.readBytes())
                state.unlock(MASTER)
                advanceUntilIdle()
                assertTrue(state.isUnlocked)
                assertEquals(listOf(ENTRY), state.entries)
            }
        }
    }

    @Test fun nonCancellableAuthenticationArrivingAfterLockAndNewPasswordSessionCannotReadTheSecret() = runTest {
        withFixture { fixture, state ->
            enable(fixture, state)
            val before = fixture.file.readBytes()
            state.lock()
            advanceUntilIdle()
            val gate = fixture.gate().also { fixture.auth.nextGate = it }
            state.unlockWithBiometric()
            runCurrent()
            assertTrue(gate.started.isCompleted)
            state.lock()
            runCurrent()
            state.unlock(MASTER)
            advanceUntilIdle()
            assertTrue(state.isUnlocked)
            val generation = fixture.service.sessionGeneration
            val reads = fixture.storage.reads
            gate.release.complete(Unit)
            advanceUntilIdle()
            assertTrue(fixture.store.getBuffers.isEmpty())
            assertEquals(reads, fixture.storage.reads)
            assertEquals(generation, fixture.service.sessionGeneration)
            assertTrue(state.isUnlocked)
            assertEquals(listOf(ENTRY), state.entries)
            assertContentEquals(before, fixture.file.readBytes())
        }
    }

    @Test fun nonCancellableSecretReadArrivingAfterNewSessionIsWipedBeforeAnyOldUnlock() = runTest {
        withFixture { fixture, state ->
            enable(fixture, state)
            val before = fixture.file.readBytes()
            state.lock()
            advanceUntilIdle()
            val gate = fixture.gate().also { fixture.store.nextGetGate = it }
            state.unlockWithBiometric()
            runCurrent()
            assertTrue(gate.started.isCompleted)
            val lateBytes = fixture.store.getBuffers.single()
            assertContentEquals(MASTER.encodeToByteArray(), lateBytes)
            state.lock()
            runCurrent()
            state.unlock(MASTER)
            advanceUntilIdle()
            assertTrue(state.isUnlocked)
            val generation = fixture.service.sessionGeneration
            val reads = fixture.storage.reads
            gate.release.complete(Unit)
            advanceUntilIdle()
            assertWiped(listOf(lateBytes))
            assertEquals(reads, fixture.storage.reads, "An old read must not even enter the service's file-reading unlock path")
            assertEquals(generation, fixture.service.sessionGeneration)
            assertEquals(listOf(ENTRY), state.entries)
            assertTrue(state.isUnlocked)
            assertContentEquals(before, fixture.file.readBytes())
        }
    }

    @Test fun putCompletingAfterLockRollsBackItsAliasAndWipesTheOriginalByteBuffer() = runTest {
        withFixture { fixture, state ->
            val before = fixture.file.readBytes()
            val gate = fixture.gate().also { fixture.store.nextPutGate = it }
            state.enableBiometric(MASTER)
            runCurrent()
            assertTrue(gate.started.isCompleted)
            val incoming = fixture.store.putBuffers.single()
            assertContentEquals(MASTER.encodeToByteArray(), incoming)
            state.lock()
            runCurrent()
            gate.release.complete(Unit)
            advanceUntilIdle()
            assertFalse(state.isUnlocked)
            assertFalse(state.biometricEnabled)
            assertFalse(fixture.store.hasAlias())
            assertWiped(listOf(incoming))
            assertTrue(fixture.store.events.indexOf("put-1") < fixture.store.events.indexOf("delete-1"))
            assertContentEquals(before, fixture.file.readBytes())
            assertEquals(listOf(ENTRY), fixture.coldEntries())
        }
    }

    @Test fun serviceRejectsAnOldBiometricSessionGenerationWithoutReadingOrClearingANewSession() = runTest {
        withFixture { fixture, state ->
            val oldGeneration = fixture.service.sessionGeneration
            state.lock()
            advanceUntilIdle()
            state.unlock(MASTER)
            advanceUntilIdle()
            val generation = fixture.service.sessionGeneration
            val reads = fixture.storage.reads
            val before = fixture.file.readBytes()
            assertIs<VaultOpenResult.StorageFailure>(fixture.service.unlock(MASTER, expectedSessionGeneration = oldGeneration))
            assertEquals(reads, fixture.storage.reads)
            assertEquals(generation, fixture.service.sessionGeneration)
            assertTrue(fixture.service.isUnlocked)
            assertTrue(state.isUnlocked)
            assertEquals(listOf(ENTRY), fixture.service.getAll())
            assertContentEquals(before, fixture.file.readBytes())
        }
    }

    @Test fun queuedDisableAndOldPutRollbackCannotDeleteALaterLegitimateEnablement() = runTest {
        withFixture { fixture, state ->
            val before = fixture.file.readBytes()
            val gate = fixture.gate().also { fixture.store.nextPutGate = it }
            state.enableBiometric(MASTER)
            runCurrent()
            assertTrue(gate.started.isCompleted)
            state.lock()
            runCurrent()
            state.unlock(MASTER)
            advanceUntilIdle()
            state.disableBiometric()
            state.enableBiometric(MASTER)
            runCurrent()
            assertEquals(2, fixture.auth.calls)
            assertEquals(1, fixture.store.putBuffers.size, "The new put must queue behind rollback and disable")
            gate.release.complete(Unit)
            advanceUntilIdle()
            assertTrue(state.biometricEnabled)
            assertTrue(fixture.store.hasAlias())
            assertEquals(listOf("put-1", "delete-1", "delete-2", "put-2"), fixture.store.events)
            assertContentEquals(MASTER.encodeToByteArray(), fixture.store.snapshot())
            assertWiped(fixture.store.putBuffers)
            assertContentEquals(before, fixture.file.readBytes())
            state.lock()
            advanceUntilIdle()
            state.unlockWithBiometric()
            advanceUntilIdle()
            assertTrue(state.isUnlocked)
            assertEquals(listOf(ENTRY), state.entries)
            assertWiped(fixture.store.getBuffers)
        }
    }

    @Test fun disableQueuesBehindLateReadAndPreservesANewEnablementAfterTheOldReadIsWiped() = runTest {
        withFixture { fixture, state ->
            enable(fixture, state)
            state.lock()
            advanceUntilIdle()
            val gate = fixture.gate().also { fixture.store.nextGetGate = it }
            state.unlockWithBiometric()
            runCurrent()
            assertTrue(gate.started.isCompleted)
            state.disableBiometric()
            assertFalse(state.biometricEnabled)
            assertFalse(state.isBusy)
            state.unlock(MASTER)
            advanceUntilIdle()
            state.enableBiometric(MASTER)
            runCurrent()
            assertEquals(1, fixture.store.putBuffers.size)
            assertTrue(fixture.store.hasAlias(), "Removal waits for the old read to release the alias lease")
            val generation = fixture.service.sessionGeneration
            gate.release.complete(Unit)
            advanceUntilIdle()
            assertWiped(fixture.store.getBuffers)
            assertWiped(fixture.store.putBuffers)
            assertEquals(generation, fixture.service.sessionGeneration)
            assertTrue(state.isUnlocked)
            assertTrue(state.biometricEnabled)
            assertEquals(listOf("put-1", "delete-1", "put-2"), fixture.store.events)
            assertContentEquals(MASTER.encodeToByteArray(), fixture.store.snapshot())
        }
    }

    @Test fun masterPasswordChangeDeletesTheOldAliasAndKeepsTheOriginalRecordUnderTheNewPassword() = runTest {
        withFixture { fixture, state ->
            enable(fixture, state)
            assertTrue(state.changeMasterPasswordConfirmed(MASTER, NEW_MASTER, NEW_MASTER))
            advanceUntilIdle()
            assertFalse(state.biometricEnabled)
            assertFalse(fixture.store.hasAlias())
            assertEquals(listOf("put-1", "delete-1"), fixture.store.events)
            assertEquals(listOf(ENTRY), fixture.coldEntries(NEW_MASTER))
            val cold = fixture.newService()
            try { assertIs<VaultOpenResult.InvalidCredentials>(cold.unlock(MASTER)) }
            finally { cold.close() }
            state.lock()
            advanceUntilIdle()
            val authentications = fixture.auth.calls
            state.unlockWithBiometric()
            advanceUntilIdle()
            assertEquals(authentications, fixture.auth.calls)
            assertFalse(state.isUnlocked)
            state.unlock(NEW_MASTER)
            advanceUntilIdle()
            assertTrue(state.isUnlocked)
            assertEquals(listOf(ENTRY), state.entries)
        }
    }

    private suspend fun TestScope.enable(fixture: Fixture, state: VaultAppState) {
        fixture.auth.accepted = true
        state.enableBiometric(MASTER)
        advanceUntilIdle()
        assertTrue(state.biometricEnabled)
        assertTrue(fixture.store.hasAlias())
    }

    private suspend fun TestScope.withFixture(unlocked: Boolean = true, block: suspend TestScope.(Fixture, VaultAppState) -> Unit) {
        Fixture().use { fixture ->
            assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
            fixture.service.upsert(ENTRY)
            fixture.service.lock()
            val state = VaultAppState(fixture.service, this, nowEpochMillis = { 1000 },
                biometricAuthenticator = fixture.auth, secureSecretStore = fixture.store)
            try {
                state.initialize()
                advanceUntilIdle()
                assertTrue(state.biometricAvailable)
                assertTrue(state.vaultExists)
                assertFalse(state.biometricEnabled)
                if (unlocked) { state.unlock(MASTER); advanceUntilIdle(); assertTrue(state.isUnlocked) }
                block(fixture, state)
            } finally {
                state.lock()
                fixture.gates.forEach { it.release.complete(Unit) }
                advanceUntilIdle()
            }
        }
    }

    private class Gate {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        suspend fun waitNonCancellable() = withContext(NonCancellable) { started.complete(Unit); release.await() }
    }

    private class Auth : BiometricAuthenticator {
        override val isAvailable = true
        override val kind = BiometricAuthenticationKind.WINDOWS_HELLO
        var accepted = true
        var cancelNext = false
        var nextGate: Gate? = null
        var calls = 0
        override suspend fun authenticate(reason: String): Boolean {
            assertTrue(reason.isNotBlank())
            calls++
            val gate = nextGate.also { nextGate = null }
            gate?.waitNonCancellable()
            if (cancelNext) { cancelNext = false; throw CancellationException("Synthetic user cancellation") }
            return accepted
        }
    }

    private class Store : SecureSecretStore {
        private var stored: ByteArray? = null
        val putBuffers = mutableListOf<ByteArray>()
        val getBuffers = mutableListOf<ByteArray>()
        val events = mutableListOf<String>()
        var nextPutGate: Gate? = null
        var nextGetGate: Gate? = null
        private var deletions = 0
        override suspend fun contains(alias: String): Boolean { assertEquals(ALIAS, alias); return stored != null }
        override suspend fun put(alias: String, secret: ByteArray) {
            assertEquals(ALIAS, alias)
            putBuffers += secret
            val number = putBuffers.size
            val gate = nextPutGate.also { nextPutGate = null }
            gate?.waitNonCancellable()
            stored?.fill(0)
            stored = secret.copyOf()
            events += "put-$number"
        }
        override suspend fun get(alias: String): ByteArray? {
            assertEquals(ALIAS, alias)
            val bytes = stored?.copyOf()
            if (bytes != null) getBuffers += bytes
            val gate = nextGetGate.also { nextGetGate = null }
            gate?.waitNonCancellable()
            return bytes
        }
        override suspend fun delete(alias: String) {
            assertEquals(ALIAS, alias)
            stored?.fill(0)
            stored = null
            events += "delete-${++deletions}"
        }
        fun hasAlias() = stored != null
        fun snapshot(): ByteArray? = stored?.copyOf()
        fun clear() { stored?.fill(0); stored = null }
    }

    private class Storage(private val file: File) : VaultStorage {
        var reads = 0
        override suspend fun exists(): Boolean = file.isFile
        override suspend fun read(): ByteArray? { reads++; return if (file.isFile) file.readBytes() else null }
        override suspend fun write(data: ByteArray) { file.writeBytes(data) }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-biometric-state-").toFile()
        val file = File(directory, "synthetic-vault.mkv")
        val storage = Storage(file)
        val service = newService()
        val auth = Auth()
        val store = Store()
        val gates = mutableListOf<Gate>()
        fun gate() = Gate().also(gates::add)
        fun newService() = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        suspend fun coldEntries(masterPassword: String = MASTER): List<VaultEntry> {
            val cold = newService()
            try { assertIs<VaultOpenResult.Success>(cold.unlock(masterPassword)); return cold.getAll() }
            finally { cold.close() }
        }
        override fun close() {
            service.close()
            store.clear()
            check(directory.name.startsWith("monica-biometric-state-"))
            directory.deleteRecursively()
        }
    }

    private fun assertWiped(buffers: List<ByteArray>) {
        assertTrue(buffers.isNotEmpty())
        buffers.forEach { bytes -> assertTrue(bytes.all { it == 0.toByte() }, "Every buffer lent to application code must be wiped") }
    }

    private companion object {
        const val MASTER = "Synthetic-Biometric-State-Master!"
        const val NEW_MASTER = "Synthetic-New-Biometric-State-Master!"
        const val ALIAS = "monica.biometric.master.v1"
        val ENTRY = VaultEntry("synthetic-biometric-record", "Synthetic retained record", "synthetic-user", "synthetic-record-secret")
    }
}
