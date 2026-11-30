package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.vault.*
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.exchange.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class LocalVaultLifecycleTest {
    @Test fun generatedCopyCompletingAfterLockAndUnlockCannotRestoreOldHistory() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        state.createVault("local-password", "local-password")
        advanceUntilIdle()
        val pending = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val copyJob = launch {
            state.copyGeneratedValue("SYMBOL", "late-secret") { started.complete(Unit); pending.await() }
        }
        started.await()
        state.lock()
        advanceUntilIdle()
        assertTrue(state.generatorHistory.isEmpty())
        state.unlock("local-password")
        advanceUntilIdle()
        pending.complete(Unit)
        copyJob.join()
        advanceUntilIdle()
        assertTrue(state.generatorHistory.isEmpty())
        assertTrue(service.getUiPreferences().generatorHistory.isEmpty())
        state.copyGeneratedValue("SYMBOL", "current-secret") { }
        advanceUntilIdle()
        assertEquals("current-secret", service.getUiPreferences().generatorHistory.single().value)
    }

    @Test fun repeatedSaveBeforeCompletionCreatesOneRecord() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        state.createVault("local-password", "local-password")
        advanceUntilIdle()
        val draft = PasswordEntryDraft(title = "Local test", username = "synthetic", password = "secret")
        state.saveEntry(null, draft)
        state.saveEntry(null, draft)
        assertTrue(state.editorSaveBusy)
        advanceUntilIdle()
        assertFalse(state.editorSaveBusy)
        assertEquals(1, service.getAll().size)
        state.lock()
        advanceUntilIdle()
        state.unlock("local-password")
        advanceUntilIdle()
        assertEquals("Local test", state.entries.single().title)
    }

    @Test fun lockCancelsAnAccessOperationQueuedBeforeItStarts() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        state.createVault("local-password", "local-password")
        state.lock()
        advanceUntilIdle()
        assertFalse(state.isUnlocked)
        assertFalse(service.isUnlocked)
        assertFalse(storage.exists())
        assertFalse(state.isBusy)
    }

    @Test fun staleEditorCannotCreateAReplacementForAMissingRecord() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        state.createVault("local-password", "local-password")
        advanceUntilIdle()
        state.saveEntry("missing-id", PasswordEntryDraft(title = "Old editor", password = "secret"))
        advanceUntilIdle()
        assertNotNull(state.operationError)
        assertTrue(service.getAll().isEmpty())
    }

    @Test fun storageCheckFailureIsNotReportedAsAnEmptyNewVault() = runTest {
        val storage = object : VaultStorage {
            override suspend fun exists(): Boolean = error("unreadable")
            override suspend fun read(): ByteArray? = error("must not read")
            override suspend fun write(data: ByteArray) = error("must not write")
        }
        val state = VaultAppState(SecureVaultService(storage, JvmVaultCrypto(10_000)), this, { 1L })
        state.initialize()
        advanceUntilIdle()
        assertTrue(state.isInitialized)
        assertTrue(state.initializationFailed)
        assertFalse(state.isUnlocked)
    }


    @Test fun slowEnrollmentDoesNotDelayPasswordOrPublishAfterLock() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val store = object : SecureSecretStore {
            override suspend fun contains(alias: String): Boolean {
                calls++
                return kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { gate.await(); true }
            }
            override suspend fun get(alias: String): ByteArray? = null
            override suspend fun put(alias: String, secret: ByteArray) = error("unexpected")
            override suspend fun delete(alias: String) = error("unexpected")
        }
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        service.create("synthetic-master"); service.lock()
        val state = VaultAppState(service, this, { 1L }, secureSecretStore=store)
        state.initialize(); testScheduler.runCurrent()
        assertTrue(state.isInitialized); assertEquals(1,calls)
        val recreated = VaultAppState(service, this, { 2L }, secureSecretStore=store)
        recreated.initialize(); state.initialize(); testScheduler.runCurrent()
        assertTrue(recreated.isInitialized)
        state.unlock("synthetic-master"); testScheduler.runCurrent()
        assertTrue(state.isUnlocked); state.lock()
        testScheduler.advanceTimeBy(60_000); testScheduler.runCurrent()
        assertEquals(1,calls)
        gate.complete(Unit); advanceUntilIdle()
        assertFalse(state.biometricEnabled); assertFalse(state.isUnlocked)
        assertFalse(recreated.biometricEnabled)
        recreated.initialize(); advanceUntilIdle()
        assertTrue(recreated.biometricEnabled); assertEquals(2,calls)
    }

    @Test fun unavailableBiometricStorageDoesNotBlockMasterPasswordUnlock() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        service.create("local-password")
        service.lock()
        val unavailable = object : SecureSecretStore {
            override suspend fun contains(alias: String): Boolean = error("provider unavailable")
            override suspend fun get(alias: String): ByteArray? = error("provider unavailable")
            override suspend fun put(alias: String, secret: ByteArray) = error("provider unavailable")
            override suspend fun delete(alias: String) = error("provider unavailable")
        }
        val state = VaultAppState(service, this, { 1L }, secureSecretStore = unavailable)
        state.initialize()
        advanceUntilIdle()
        assertFalse(state.initializationFailed)
        assertTrue(state.vaultExists)
        state.unlock("local-password")
        advanceUntilIdle()
        assertTrue(state.isUnlocked)
    }

    @Test fun titleOnlyEntryAndDraftFavoriteSurviveReopening() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        state.createVault("local-password", "local-password")
        advanceUntilIdle()
        state.saveEntry(null, PasswordEntryDraft(title = "Title only", isFavorite = true))
        advanceUntilIdle()
        state.lock()
        advanceUntilIdle()
        state.unlock("local-password")
        advanceUntilIdle()
        assertEquals("", state.entries.single().password)
        assertTrue(state.entries.single().isFavorite)
        val draft = PasswordEntryDraft.fromEntry(state.entries.single())
        state.saveEntry(state.entries.single().id, draft.copy(title = "Renamed"))
        advanceUntilIdle()
        assertTrue(service.getAll().single().isFavorite)
    }

    @Test fun lockingCancelsPendingImportAcrossASecondUnlock() = runTest {
        val selected = CompletableDeferred<ExchangeFile?>()
        val picker = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = selected.await()
            override suspend fun save(request: ExchangeSaveRequest): String? = null
        }
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L }, fileGateway = picker)
        state.createVault("local-password", "local-password")
        advanceUntilIdle()
        state.importPasswordCsv(PortableImportMode.MERGE)
        advanceUntilIdle()
        assertTrue(state.exchangeBusy)
        state.lock()
        advanceUntilIdle()
        state.unlock("local-password")
        advanceUntilIdle()
        selected.complete(ExchangeFile("old.csv", "name,username,password\nLate,user,secret".encodeToByteArray()))
        advanceUntilIdle()
        assertTrue(state.isUnlocked)
        assertTrue(service.getAll().isEmpty())
        assertNull(state.exchangeMessage)
        assertFalse(state.exchangeBusy)
    }
}
