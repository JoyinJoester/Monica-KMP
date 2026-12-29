package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class LocalSteamBindingStateTest {
    @Test fun bindingAndClearingChangeOnlyReferenceAndTimestampAndSameValueNeverWrites() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val initial = state.secureItems.single(); val target = state.entries.single(); val generation = state.localSteamEditGeneration
            assertTrue(state.saveLocalSteamBinding(initial, target, generation))
            val bound = initial.copy(authenticator = initial.authenticator!!.copy(boundPasswordId = target.id), updatedAtEpochMillis = NOW)
            assertEquals(listOf(bound), state.secureItems); assertEquals(listOf(bound), f.coldItems()); assertEquals(listOf(target), f.coldEntries())
            val bytes = f.file.readBytes(); val writes = f.storage.writes
            assertTrue(state.saveLocalSteamBinding(bound, target, generation)); assertEquals(writes, f.storage.writes); assertContentEquals(bytes, f.file.readBytes())
            assertTrue(state.saveLocalSteamBinding(bound, null, generation))
            val cleared = bound.copy(authenticator = bound.authenticator!!.copy(boundPasswordId = null))
            assertEquals(listOf(cleared), f.coldItems()); assertEquals(listOf(target), f.coldEntries())
            val clearBytes = f.file.readBytes(); val clearWrites = f.storage.writes
            assertTrue(state.saveLocalSteamBinding(cleared, null, generation)); assertEquals(clearWrites, f.storage.writes); assertContentEquals(clearBytes, f.file.readBytes())
        }
    }

    @Test fun changedSteamSourceAndProviderOrDeletedSourcesRejectBeforeWriting() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val original = state.secureItems.single(); val target = state.entries.single(); val generation = state.localSteamEditGeneration
            f.service.saveSecureItem(original.copy(notes = "Later edit"), 3_000)
            val current = f.service.getSecureItems().single(); val bytes = f.file.readBytes()
            assertFalse(state.saveLocalSteamBinding(original, target, generation)); assertContentEquals(bytes, f.file.readBytes()); assertEquals(listOf(current), f.coldItems())
            for (invalid in listOf(current.copy(bitwardenVaultId = 7), current.copy(isDeleted = true))) {
                f.service.saveSecureItem(invalid, 3_000); val stored = f.service.getSecureItems().single(); val storedBytes = f.file.readBytes()
                assertFalse(state.saveLocalSteamBinding(stored, target, generation)); assertContentEquals(storedBytes, f.file.readBytes())
            }
        }
    }

    @Test fun changedDeletedArchivedOrMissingTargetRejectsWithoutTouchingEitherRecord() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val source = state.secureItems.single(); val target = state.entries.single(); val generation = state.localSteamEditGeneration
            for (current in listOf(target.copy(password = "later secret"), target.copy(isDeleted = true), target.copy(isArchived = true))) {
                f.service.upsert(current); val bytes = f.file.readBytes()
                assertFalse(state.saveLocalSteamBinding(source, target, generation))
                if (current.isDeleted || current.isArchived) assertFalse(state.saveLocalSteamBinding(source, current, generation))
                assertContentEquals(bytes, f.file.readBytes()); assertEquals(listOf(source), f.coldItems()); assertEquals(listOf(current), f.coldEntries())
            }
            val bytes = f.file.readBytes()
            assertFalse(state.saveLocalSteamBinding(source, target.copy(id = "not-stored"), generation)); assertContentEquals(bytes, f.file.readBytes())
        }
    }

    @Test fun expiredDialogGenerationCannotBindAfterRelock() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val source = state.secureItems.single(); val target = state.entries.single(); val generation = state.localSteamEditGeneration
            val bytes = f.file.readBytes(); state.lock(); await { !f.service.isUnlocked }; state.unlock(PASSWORD); await { !state.isBusy }
            assertTrue(state.isUnlocked); assertNotEquals(generation, state.localSteamEditGeneration)
            assertFalse(state.saveLocalSteamBinding(source, target, generation)); assertContentEquals(bytes, f.file.readBytes())
        }
    }

    @Test fun prewriteFailureIsUnchangedAndObservedReplacementReturnsSuccess() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val source = state.secureItems.single(); val target = state.entries.single(); val generation = state.localSteamEditGeneration
            val bytes = f.file.readBytes(); f.storage.failBefore = true
            assertFalse(state.saveLocalSteamBinding(source, target, generation)); assertContentEquals(bytes, f.file.readBytes()); assertEquals(listOf(source), f.coldItems())
            f.storage.failBefore = false; f.storage.throwAfter = true
            assertTrue(state.saveLocalSteamBinding(source, target, generation)); assertEquals(target.id, state.secureItems.single().authenticator!!.boundPasswordId)
            assertEquals(state.secureItems, f.coldItems()); assertEquals(listOf(target), f.coldEntries())
            val bound = state.secureItems.single(); val boundBytes = f.file.readBytes(); f.storage.failBefore = true
            assertFalse(state.saveLocalSteamBinding(bound, null, generation)); assertContentEquals(boundBytes, f.file.readBytes()); assertEquals(listOf(bound), f.coldItems())
        }
    }

    @Test fun unobservableReplacementLocksStateWithoutClaimingSuccess() = runBlocking {
        Fixture().use { f ->
            val state = f.state(this); val source = state.secureItems.single(); val target = state.entries.single()
            f.storage.failObservation = true
            assertFalse(state.saveLocalSteamBinding(source, target, state.localSteamEditGeneration))
            assertFalse(state.isUnlocked); assertFalse(f.service.isUnlocked); assertTrue(state.secureItems.isEmpty())
            assertEquals(listOf(source.copy(authenticator = source.authenticator!!.copy(boundPasswordId = target.id), updatedAtEpochMillis = NOW)), f.coldItems())
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-kmp-steam-binding-").toFile()
        val file = File(directory, "vault.mkv")
        val storage = FaultStorage(JvmFileVaultStorage(file))
        val service = service(storage)
        init { runBlocking {
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            val imported = service.upsertLocalSteamImport(localSteamKeyOnlyPayload("synthetic", SECRET, "Personal remark"), emptyList(), service.sessionGeneration, 1_000)
            service.saveSecureItem(imported.copy(notes = "Preserved notes", isFavorite = true, categoryId = "retained-category"), 2_000)
            service.upsert(VaultEntry("password", "Synthetic login", " account ", " secret with spaces ", notes = "Untouched", customFields = emptyList()))
            service.lock()
        } }
        suspend fun state(scope: CoroutineScope): VaultAppState = VaultAppState(service, scope, { NOW }).also {
            it.initialize(); await { it.isInitialized }; it.unlock(PASSWORD); await { !it.isBusy }; assertTrue(it.isUnlocked)
        }
        suspend fun coldItems(): List<VaultSecureItem> = cold { getSecureItems() }
        suspend fun coldEntries(): List<VaultEntry> = cold { getAll() }
        private suspend fun <T> cold(read: suspend SecureVaultService.() -> T): T {
            val reader = service(JvmFileVaultStorage(file))
            return try { assertIs<VaultOpenResult.Success>(reader.unlock(PASSWORD)); reader.read() } finally { reader.close() }
        }
        override fun close() { service.close(); check(directory.name.startsWith("monica-kmp-steam-binding-")); directory.deleteRecursively() }
        private fun service(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
    }
    private class FaultStorage(private val delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        var failBefore = false; var throwAfter = false; var failObservation = false; var writes = 0; private var unreadable = false
        override suspend fun read(): ByteArray? { check(!unreadable); return delegate.read() }
        override suspend fun intercept(commit: suspend () -> Unit) {
            check(!failBefore)
            writes++
            commit()
            if (failObservation) { unreadable = true; error("Unobservable write") }
            if (throwAfter) { throwAfter = false; error("Observed write") }
        }
    }
    private companion object {
        suspend fun await(done: () -> Boolean) = withTimeout(30_000) { while (!done()) delay(5) }
        const val PASSWORD = "Steam-Binding-Synthetic!"
        const val SECRET = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
        const val NOW = 4_000L
    }
}
