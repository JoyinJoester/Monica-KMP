package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

/** Narrow UI save actions retain the reviewed record, session and exact observed commit. */
class LocalSteamEditStateTest {
    @Test fun remarkNoOpAndPrewriteFailurePreserveExactFileThenRetryChangesOnlyTitleAndTimestamp() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val item = state.secureItems.single(); val generation = state.localSteamEditGeneration
            val bytes = f.file.readBytes(); val writes = f.storage.writes
            assertTrue(state.saveLocalSteamRemark(item, "  ${item.title}  ", generation))
            assertEquals(writes, f.storage.writes); assertContentEquals(bytes, f.file.readBytes())
            f.storage.failBefore = true
            assertFalse(state.saveLocalSteamRemark(item, "New remark", generation))
            assertEquals(listOf(item), state.secureItems); assertEquals(listOf(item), f.coldItems())
            assertContentEquals(bytes, f.file.readBytes())
            f.storage.failBefore = false
            assertTrue(state.saveLocalSteamRemark(item, "New remark", generation))
            val changed = state.secureItems.single()
            assertEquals(item.copy(title = "New remark", updatedAtEpochMillis = NOW), changed)
            assertEquals(listOf(changed), f.coldItems())
        }
    }

    @Test fun concurrentCredentialEditAndOldLockGenerationCannotBeOverwrittenByRemark() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val reviewed = state.secureItems.single(); val generation = state.localSteamEditGeneration
            val changed = reviewed.copy(notes = "Concurrent note", authenticator = reviewed.authenticator!!.copy(steamDeviceId = "android:concurrent"))
            f.service.saveSecureItem(changed, 3_000)
            val latest = f.service.getSecureItems().single(); val bytes = f.file.readBytes()
            assertFalse(state.saveLocalSteamRemark(reviewed, "Stale remark", generation))
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(listOf(latest), f.coldItems())
            state.lock(); await { !f.service.isUnlocked }
            state.unlock(PASSWORD); await { !state.isBusy }
            assertTrue(state.isUnlocked)
            assertNotEquals(generation, state.localSteamEditGeneration)
            assertFalse(state.saveLocalSteamRemark(latest, "Old session remark", generation))
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(listOf(latest), state.secureItems)
            assertEquals(listOf(latest), f.coldItems())
        }
    }

    @Test fun observedReplacementReportsRemarkSuccessAndRepeatedSaveIsNoWrite() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val original = state.secureItems.single(); val generation = state.localSteamEditGeneration
            val writes = f.storage.writes
            f.storage.throwAfter = true
            assertTrue(state.saveLocalSteamRemark(original, "Observed remark", generation))
            val committed = state.secureItems.single(); val bytes = f.file.readBytes()
            assertEquals(original.copy(title = "Observed remark", updatedAtEpochMillis = NOW), committed)
            assertEquals(listOf(committed), f.coldItems())
            assertTrue(state.saveLocalSteamRemark(committed, "Observed remark", generation))
            assertEquals(writes + 1, f.storage.writes)
            assertContentEquals(bytes, f.file.readBytes())
        }
    }

    @Test fun unobservableRemarkReplacementLocksUiWithoutPublishingAClaimOfSuccess() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val item = state.secureItems.single()
            f.storage.failObservation = true
            assertFalse(state.saveLocalSteamRemark(item, "Unobserved remark", state.localSteamEditGeneration))
            assertFalse(state.isUnlocked); assertFalse(f.service.isUnlocked); assertTrue(state.secureItems.isEmpty())
            assertEquals(listOf(item.copy(title = "Unobserved remark", updatedAtEpochMillis = NOW)), f.coldItems())
        }
    }

    @Test fun keyOnlySaveUsesStableIdentityAndRepeatAfterLocalEditsDoesNotRevertThem() = runBlocking {
        Fixture(empty = true).use { f ->
            val state = f.state(this); val generation = state.localSteamEditGeneration; val bytes = f.file.readBytes()
            assertFalse(state.saveLocalSteamKeyOnly("synthetic", "invalid", "Code only", emptyList(), generation))
            assertContentEquals(bytes, f.file.readBytes())
            f.storage.throwAfter = true
            assertTrue(state.saveLocalSteamKeyOnly("synthetic", SECRET, "Code only", emptyList(), generation))
            val imported = state.secureItems.single()
            assertEquals(LOCAL_ID, imported.authenticator!!.steamId)
            assertTrue(state.saveLocalSteamRemark(imported, "Later local remark", generation))
            val edited = state.secureItems.single(); val editedBytes = f.file.readBytes(); val writes = f.storage.writes
            assertTrue(state.saveLocalSteamKeyOnly("synthetic", SECRET, "Code only", state.secureItems, generation))
            assertEquals(listOf(edited), state.secureItems); assertEquals(listOf(edited), f.coldItems())
            assertContentEquals(editedBytes, f.file.readBytes()); assertEquals(writes, f.storage.writes)
            assertEquals("PV9M4", generateVaultOtp(edited.authenticator!!, 59))
        }
    }

    @Test fun keyOnlySaveRejectsChangedSourceAndExpiredDialogGeneration() = runBlocking {
        Fixture(empty = true).use { f ->
            val state = f.state(this); val generation = state.localSteamEditGeneration
            assertTrue(state.saveLocalSteamKeyOnly("synthetic", SECRET, "Code only", emptyList(), generation))
            val item = state.secureItems.single(); val bytes = f.file.readBytes()
            assertFalse(state.saveLocalSteamKeyOnly("different", SECRET, "Different", emptyList(), generation))
            assertContentEquals(bytes, f.file.readBytes())
            state.lock(); await { !f.service.isUnlocked }; state.unlock(PASSWORD); await { !state.isBusy }
            assertTrue(state.isUnlocked)
            assertFalse(state.saveLocalSteamKeyOnly("different", SECRET, "Different", state.secureItems, generation))
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(listOf(item), f.coldItems())
        }
    }

    private class Fixture(empty: Boolean = false) : AutoCloseable {
        private val directory = Files.createTempDirectory("monica-kmp-steam-edit-").toFile()
        val file = File(directory, "vault.mkv")
        val storage = FaultStorage(JvmFileVaultStorage(file))
        val service = newService(storage)
        init { runBlocking {
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            if (!empty) {
                val item = service.upsertLocalSteamImport(localSteamKeyOnlyPayload("synthetic", SECRET, "Initial remark"),
                    emptyList(), service.sessionGeneration, 1_000)
                service.saveSecureItem(item.copy(notes = "Retained note", isFavorite = true, categoryId = "synthetic-category",
                    authenticator = item.authenticator!!.copy(boundPasswordId = "synthetic-binding")), 2_000)
            }
            service.lock()
        } }
        suspend fun state(scope: CoroutineScope): VaultAppState {
            val state = VaultAppState(service, scope, { NOW })
            state.initialize(); await { state.isInitialized }; state.unlock(PASSWORD); await { !state.isBusy }
            assertTrue(state.isUnlocked)
            return state
        }
        suspend fun coldItems(): List<VaultSecureItem> {
            val cold = newService(JvmFileVaultStorage(file))
            return try { assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD)); cold.getSecureItems() } finally { cold.close() }
        }
        private fun newService(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        override fun close() { service.close(); check(directory.name.startsWith("monica-kmp-steam-edit-")); directory.deleteRecursively() }
    }
    private class FaultStorage(private val delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        var failBefore = false
        var throwAfter = false
        var failObservation = false
        private var unreadable = false
        var writes = 0
        override suspend fun read(): ByteArray? { check(!unreadable) { "Synthetic observation failure" }; return delegate.read() }
        override suspend fun intercept(commit: suspend () -> Unit) {
            check(!failBefore) { "Synthetic prewrite failure" }
            writes++
            commit()
            if (failObservation) { unreadable = true; error("Synthetic unobservable replacement") }
            if (throwAfter) { throwAfter = false; error("Synthetic observed replacement") }
        }
    }
    private companion object {
        suspend fun await(done: () -> Boolean) = withTimeout(30_000) { while (!done()) delay(5) }
        const val PASSWORD = "Steam-Edit-Synthetic!"
        const val SECRET = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
        const val LOCAL_ID = "monica-missing-steamid-edbd8d16a7cb0f85e79a2f18"
        const val NOW = 4_000L
    }
}
