package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.*

class AuthenticatorReorderPersistenceTest {
    @Test fun filteredReorderPreservesHiddenSlotsAndUnrelatedRecordsExactly() = runTest {
        val storage = FaultStorage(); val service = service(storage)
        try {
            service.create("master")
            val items = listOf(auth("a"), auth("hidden"), auth("z"),
                VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", sortOrder = 7, note = VaultNoteData("private note")),
                auth("deleted").copy(isDeleted = true, deletedAtEpochMillis = 10))
            items.forEach { service.saveSecureItem(it, 10) }
            val baseline = service.getSecureItems()
            service.reorderAuthenticators(listOf("z", "a"), baseline, service.sessionGeneration, 20)
            val saved = service.getSecureItems()
            assertEquals(listOf("z", "hidden", "a"), saved.filter { !it.isDeleted && it.authenticator != null }.sortedBy { it.sortOrder }.map { it.id })
            for (id in listOf("note", "deleted")) assertEquals(baseline.single { it.id == id }, saved.single { it.id == id })
            for (item in saved.filter { it.id !in setOf("note", "deleted") }) {
                val original = baseline.single { it.id == item.id }
                assertEquals(original, item.copy(sortOrder = original.sortOrder, updatedAtEpochMillis = original.updatedAtEpochMillis))
            }
            val cold = service(storage)
            try { assertIs<VaultOpenResult.Success>(cold.unlock("master")); assertEquals(saved, cold.getSecureItems()) }
            finally { cold.close() }
        } finally { service.close() }
    }

    @Test fun unchangedOrderAndInvalidIdsDoNotRewriteEncryptedBytes() = runTest {
        val storage = FaultStorage(); val service = service(storage)
        try {
            seed(service)
            val baseline = service.getSecureItems(); val bytes = storage.read(); val writes = storage.writes
            service.reorderAuthenticators(listOf("a", "b"), baseline, service.sessionGeneration, 20)
            for (ids in listOf(emptyList(), listOf("a", "a"), listOf("b", "missing"))) {
                assertFailsWith<IllegalArgumentException> { service.reorderAuthenticators(ids, baseline, service.sessionGeneration, 20) }
            }
            assertContentEquals(bytes, storage.read()); assertEquals(writes, storage.writes)
        } finally { service.close() }
    }

    @Test fun staleSourceAndOldUnlockedSessionCannotOverwriteNewerData() = runTest {
        val storage = FaultStorage(); val service = service(storage)
        try {
            seed(service)
            val baseline = service.getSecureItems(); val generation = service.sessionGeneration
            service.saveSecureItem(baseline[0].copy(notes = "Concurrent change"), 30)
            val changed = storage.read()
            assertFailsWith<IllegalArgumentException> { service.reorderAuthenticators(listOf("b", "a"), baseline, generation, 40) }
            assertContentEquals(changed, storage.read())
            val current = service.getSecureItems()
            service.lock(); assertIs<VaultOpenResult.Success>(service.unlock("master"))
            assertFailsWith<VaultLockedException> { service.reorderAuthenticators(listOf("b", "a"), current, generation, 40) }
            assertContentEquals(changed, storage.read())
        } finally { service.close() }
    }

    @Test fun failedWriteKeepsBytesAndRetryCommitsTheReviewedOrder() = runTest {
        val storage = FaultStorage(); val service = service(storage)
        try {
            seed(service)
            val baseline = service.getSecureItems(); val bytes = storage.read()
            storage.failure = Failure.BEFORE
            assertFailsWith<IllegalStateException> { service.reorderAuthenticators(listOf("b", "a"), baseline, service.sessionGeneration, 20) }
            assertContentEquals(bytes, storage.read()); assertEquals(baseline, service.getSecureItems())
            storage.failure = Failure.NONE
            service.reorderAuthenticators(listOf("b", "a"), baseline, service.sessionGeneration, 20)
            val cold = service(storage)
            try { assertIs<VaultOpenResult.Success>(cold.unlock("master")); assertEquals(listOf("b", "a"), cold.getSecureItems().sortedBy { it.sortOrder }.map { it.id }) }
            finally { cold.close() }
        } finally { service.close() }
    }

    @Test fun observedPostReplacementCommitReportsSuccessAndNoOpDoesNotWriteAgain() = runTest {
        val storage = FaultStorage(); val service = service(storage)
        try {
            seed(service); val baseline = service.getSecureItems(); val writes = storage.writes
            storage.failure = Failure.AFTER
            service.reorderAuthenticators(listOf("b", "a"), baseline, service.sessionGeneration, 20)
            val saved = service.getSecureItems()
            service.reorderAuthenticators(listOf("b", "a"), saved, service.sessionGeneration, 20)
            assertEquals(writes + 1, storage.writes)
            val cold = service(storage)
            try { assertIs<VaultOpenResult.Success>(cold.unlock("master")); assertEquals(saved, cold.getSecureItems()) }
            finally { cold.close() }
        } finally { service.close() }
    }

    @Test fun unobservableReplacementRevokesSessionAndColdReadSeesActualCommit() = runTest {
        val storage = FaultStorage(); val service = service(storage)
        try {
            seed(service); val baseline = service.getSecureItems()
            storage.failure = Failure.UNREADABLE_AFTER
            assertFailsWith<IllegalStateException> { service.reorderAuthenticators(listOf("b", "a"), baseline, service.sessionGeneration, 20) }
            assertFalse(service.isUnlocked)
            storage.failure = Failure.NONE
            val cold = service(storage)
            try { assertIs<VaultOpenResult.Success>(cold.unlock("master")); assertEquals(listOf("b", "a"), cold.getSecureItems().sortedBy { it.sortOrder }.map { it.id }) }
            finally { cold.close() }
        } finally { service.close() }
    }

    private suspend fun seed(service: SecureVaultService) {
        service.create("master"); service.saveSecureItem(auth("a"), 10); service.saveSecureItem(auth("b"), 10)
    }
    private fun auth(id: String) = VaultSecureItem(id, VaultSecureItemType.AUTHENTICATOR, id,
        authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", accountName = "$id@example.test"))
    private fun service(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(10_000))
    private enum class Failure { NONE, BEFORE, AFTER, UNREADABLE_AFTER }
    private class FaultStorage : VaultStorage {
        var failure = Failure.NONE; var writes = 0; private var data: ByteArray? = null
        override suspend fun exists() = data != null
        override suspend fun read(): ByteArray? { check(failure != Failure.UNREADABLE_AFTER) { "Synthetic observation failure" }; return data?.copyOf() }
        override suspend fun write(data: ByteArray) {
            writes++; check(failure != Failure.BEFORE) { "Synthetic pre-replace failure" }
            this.data = data.copyOf()
            check(failure != Failure.AFTER && failure != Failure.UNREADABLE_AFTER) { "Synthetic post-replace failure" }
        }
    }
}
