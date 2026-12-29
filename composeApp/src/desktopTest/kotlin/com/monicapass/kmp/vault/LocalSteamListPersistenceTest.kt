package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class LocalSteamListPersistenceTest {
    @Test fun searchUsesOriginalTitleAccountAndIdFieldsAndOnlyLocalCategories() {
        val rows = listOf(steam("a", 10, "red").copy(title = "Remark Alpha", notes = "unsearchable-note"),
            steam("b", 20, "blue"), steam("external", 1, "cloud").copy(bitwardenVaultId = 7),
            steam("deleted", 1, null).copy(isDeleted = true))
        assertEquals(listOf("a"), localSteamAccounts(rows, " ALPHA ").map { it.id })
        assertEquals(listOf("a"), localSteamAccounts(rows, "ACCOUNT-A").map { it.id })
        assertEquals(listOf("a"), localSteamAccounts(rows, "76561198000000001").map { it.id })
        assertTrue(localSteamAccounts(rows, "unsearchable-note").isEmpty())
        assertTrue(localSteamAccounts(rows, SECRET).isEmpty())
        assertEquals(listOf("b"), localSteamAccounts(rows, categoryId = "blue").map { it.id })
        assertEquals(listOf(RED, BLUE), localSteamCategories(listOf(BLUE, CLOUD, RED)))
    }

    @Test fun filteredReorderPreservesHiddenSlotsAndAllNonSteamOrProviderRecordsWithSparseAndDuplicateRanks() = runBlocking {
        Fixture().use { f ->
            val before = f.items(); val other = before.filter { it.id in setOf("otp", "external", "note", "deleted") }
            f.service.reorderLocalSteamAccounts(listOf("b", "a"), before, f.generation, 9_000)
            val after = f.items()
            assertEquals(listOf("b", "hidden", "a", "tail"), localSteamAccounts(after).map { it.id })
            assertEquals(other, after.filter { it.id in other.map { old -> old.id } })
            before.filter { it.id !in other.map { old -> old.id } }.forEach { old ->
                val changed = after.single { it.id == old.id }
                assertEquals(old, changed.copy(sortOrder = old.sortOrder, updatedAtEpochMillis = old.updatedAtEpochMillis))
            }
            assertEquals(after, f.cold())
            assertTrue(f.cold().filter { it.authenticator?.otpType == VaultOtpType.STEAM }.all { generateVaultOtp(it.authenticator!!, 59) == "PV9M4" })
        }
    }

    @Test fun unchangedFilteredOrderAndUnchangedCategoryAreExactNoWrites() = runBlocking {
        Fixture().use { f ->
            val initial = f.items(); val bytes = f.file.readBytes(); val writes = f.storage.writes
            f.service.reorderLocalSteamAccounts(listOf("a", "b"), initial, f.generation, 9_000)
            f.service.moveLocalSteamItems(setOf("a", "b"), RED, initial, f.generation, 9_000)
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(writes, f.storage.writes); assertEquals(initial, f.cold())
        }
    }

    @Test fun moveChangesOnlySelectedCategoryAndTimestampAndObservedReplacementIsAccepted() = runBlocking {
        Fixture().use { f ->
            val initial = f.items(); f.storage.throwAfter = true
            f.service.moveLocalSteamItems(setOf("a", "b"), BLUE, initial, f.generation, 9_000)
            val expected = initial.map { if (it.id in setOf("a", "b")) it.copy(categoryId = BLUE.id, updatedAtEpochMillis = 9_000) else it }
            assertEquals(expected, f.items()); assertEquals(expected, f.cold())
            val bytes = f.file.readBytes(); val writes = f.storage.writes
            f.service.moveLocalSteamItems(setOf("a", "b"), BLUE, f.items(), f.generation, 10_000)
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(writes, f.storage.writes)
            f.service.moveLocalSteamItems(setOf("a"), null, f.items(), f.generation, 11_000)
            assertNull(f.cold().single { it.id == "a" }.categoryId)
            assertEquals(BLUE.id, f.cold().single { it.id == "b" }.categoryId)
        }
    }

    @Test fun prewriteFailurePreservesExactCiphertextAndRetrySucceedsForBothActions() = runBlocking {
        Fixture().use { f ->
            val initial = f.items(); val bytes = f.file.readBytes(); f.storage.failBefore = true
            assertFailsWith<IllegalStateException> { f.service.moveLocalSteamItems(setOf("a"), BLUE, initial, f.generation, 9_000) }
            assertFailsWith<IllegalStateException> { f.service.reorderLocalSteamAccounts(listOf("b", "a"), initial, f.generation, 9_000) }
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(initial, f.cold())
            f.storage.failBefore = false; f.storage.throwAfter = true
            f.service.reorderLocalSteamAccounts(listOf("b", "a"), initial, f.generation, 9_000)
            f.service.moveLocalSteamItems(setOf("b"), BLUE, f.items(), f.generation, 10_000)
            assertEquals(listOf("b", "hidden", "a", "tail"), localSteamAccounts(f.cold()).map { it.id })
            assertEquals(BLUE.id, f.cold().single { it.id == "b" }.categoryId)
        }
    }

    @Test fun changedSourceDeletedTargetProviderAndExpiredGenerationAreRejectedWithoutWrites() = runBlocking {
        Fixture().use { f ->
            val initial = f.items(); val generation = f.generation
            f.service.saveSecureItem(initial.single { it.id == "a" }.copy(notes = "concurrent"), 3_000)
            var bytes = f.file.readBytes()
            assertFailsWith<IllegalArgumentException> { f.service.moveLocalSteamItems(setOf("a"), BLUE, initial, generation, 9_000) }
            assertFailsWith<IllegalArgumentException> { f.service.reorderLocalSteamAccounts(listOf("b", "a"), initial, generation, 9_000) }
            assertContentEquals(bytes, f.file.readBytes())
            f.service.deleteCategory(BLUE.id); bytes = f.file.readBytes()
            assertFailsWith<IllegalArgumentException> { f.service.moveLocalSteamItems(setOf("a"), BLUE, f.items(), generation, 9_000) }
            assertFailsWith<IllegalArgumentException> { f.service.moveLocalSteamItems(setOf("a"), CLOUD, f.items(), generation, 9_000) }
            assertFailsWith<IllegalArgumentException> { f.service.moveLocalSteamItems(setOf("external"), RED, f.items(), generation, 9_000) }
            assertFailsWith<IllegalArgumentException> { f.service.reorderLocalSteamAccounts(listOf("external", "a"), f.items(), generation, 9_000) }
            assertContentEquals(bytes, f.file.readBytes())
            f.service.lock(); assertIs<VaultOpenResult.Success>(f.service.unlock(PASSWORD))
            assertFailsWith<VaultLockedException> { f.service.moveLocalSteamItems(setOf("a"), RED, f.items(), generation, 9_000) }
            assertFailsWith<VaultLockedException> { f.service.reorderLocalSteamAccounts(listOf("b", "a"), f.items(), generation, 9_000) }
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(f.items(), f.cold())
        }
    }

    @Test fun unobservableReplacementLocksAndKeepsActualColdResult() = runBlocking {
        Fixture().use { f ->
            val initial = f.items(); f.storage.failObservation = true
            assertFailsWith<IllegalStateException> { f.service.moveLocalSteamItems(setOf("a"), BLUE, initial, f.generation, 9_000) }
            assertFalse(f.service.isUnlocked)
            assertEquals(initial.map { if (it.id == "a") it.copy(categoryId = BLUE.id, updatedAtEpochMillis = 9_000) else it }, f.cold())
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-kmp-steam-list-").toFile()
        val file = File(directory, "vault.mkv")
        val storage = FaultStorage(JvmFileVaultStorage(file))
        val service = newService(storage)
        val generation get() = service.sessionGeneration
        init { runBlocking {
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            listOf(RED, BLUE, CLOUD).forEach { service.upsertCategory(it) }
            listOf(steam("a", 10, "red"), steam("hidden", 10, "blue"), steam("b", 100, "red"), steam("tail", 1000, "blue"),
                steam("external", -20, "cloud").copy(bitwardenVaultId = 7), steam("otp", 999, null).copy(authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP")),
                steam("deleted", 13, "red").copy(isDeleted = true), VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", sortOrder = 500, note = VaultNoteData("Unrelated local note"))).forEach {
                service.saveSecureItem(it.copy(notes = "Preserve ${it.id}", isFavorite = true), 2_000)
            }
        } }
        suspend fun items() = service.getSecureItems()
        suspend fun cold(): List<VaultSecureItem> { val reader = newService(JvmFileVaultStorage(file)); return try { assertIs<VaultOpenResult.Success>(reader.unlock(PASSWORD)); reader.getSecureItems() } finally { reader.close() } }
        override fun close() { service.close(); check(directory.name.startsWith("monica-kmp-steam-list-")); directory.deleteRecursively() }
        private fun newService(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
    }
    private class FaultStorage(private val delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        var writes = 0; var failBefore = false; var throwAfter = false; var failObservation = false; private var unreadable = false
        override suspend fun read(): ByteArray? { check(!unreadable); return delegate.read() }
        override suspend fun intercept(commit: suspend () -> Unit) {
            check(!failBefore)
            writes++
            commit()
            if (failObservation) { unreadable = true; error("Unobservable replacement") }
            if (throwAfter) { throwAfter = false; error("Observed replacement") }
        }
    }
    private companion object {
        const val PASSWORD = "Steam-List-Synthetic!"
        const val SECRET = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
        val RED = VaultCategory("red", "Red", 1)
        val BLUE = VaultCategory("blue", "Blue", 2)
        val CLOUD = VaultCategory("cloud", "Cloud", 3, bitwardenVaultId = 7)
        fun steam(id: String, order: Int, category: String?) = VaultSecureItem(id, VaultSecureItemType.AUTHENTICATOR,
            title = when (id) { "a" -> "Alpha"; "hidden" -> "Middle"; "b" -> "Beta"; else -> id }, categoryId = category, sortOrder = order,
            authenticator = VaultAuthenticatorData("steam://$SECRET", accountName = "account-$id", otpType = VaultOtpType.STEAM,
                steamSharedSecretBase64 = SECRET, steamId = if (id == "a") "76561198000000001" else "76561198000000002"))
    }
}
