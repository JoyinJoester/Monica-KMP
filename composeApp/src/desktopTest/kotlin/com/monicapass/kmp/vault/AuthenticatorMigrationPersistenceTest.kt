package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.*

class AuthenticatorMigrationPersistenceTest {
    @Test fun selectionCommitsOnceAndColdReopenPreservesEveryParameterAndCategory() = runTest {
        val storage = FaultStorage()
        val service = service(storage)
        service.create("master")
        service.upsertCategory(VaultCategory("work", "Work"))
        val items = GoogleMigrationFixture.items().map { it.copy(categoryId = "work") }
        val plan = buildAuthenticatorMigrationPlan(items, emptyList(), service.sessionGeneration)
        val beforeWrites = storage.writes
        assertEquals(2, service.importAuthenticatorMigrationBatch(plan, items.mapTo(mutableSetOf()) { it.id }))
        assertEquals(beforeWrites + 1, storage.writes)
        val bytes = storage.read()!!
        assertFalse(bytes.decodeToString().contains(items[0].authenticator!!.secret))
        val cold = service(storage)
        assertIs<VaultOpenResult.Success>(cold.unlock("master"))
        assertEquals(items, cold.getSecureItems())
        assertEquals(2, service.importAuthenticatorMigrationBatch(plan, items.mapTo(mutableSetOf()) { it.id }))
        assertEquals(beforeWrites + 1, storage.writes, "Retrying the same reviewed IDs must not write duplicates")
        assertContentEquals(bytes, storage.read())
        cold.close(); service.close()
    }

    @Test fun failureBeforeReplaceKeepsExactOriginalBytesAndRetryCommitsWholeBatch() = runTest {
        val storage = FaultStorage()
        val service = service(storage)
        service.create("master")
        val items = GoogleMigrationFixture.items()
        val plan = buildAuthenticatorMigrationPlan(items, emptyList(), service.sessionGeneration)
        val original = storage.read()!!
        storage.failure = Failure.BEFORE
        assertFailsWith<IllegalStateException> { service.importAuthenticatorMigrationBatch(plan, items.mapTo(mutableSetOf()) { it.id }) }
        assertContentEquals(original, storage.read())
        assertTrue(service.getSecureItems().isEmpty())
        storage.failure = Failure.NONE
        assertEquals(2, service.importAuthenticatorMigrationBatch(plan, items.mapTo(mutableSetOf()) { it.id }))
        assertEquals(items, service.getSecureItems())
        service.close()
    }

    @Test fun failureAfterReplaceReportsTheObservedCompleteCommitWithoutDuplicatingOnRetry() = runTest {
        val storage = FaultStorage()
        val service = service(storage)
        service.create("master")
        val items = GoogleMigrationFixture.items()
        val plan = buildAuthenticatorMigrationPlan(items, emptyList(), service.sessionGeneration)
        storage.failure = Failure.AFTER
        val before = storage.writes
        assertEquals(2, service.importAuthenticatorMigrationBatch(plan, items.mapTo(mutableSetOf()) { it.id }))
        assertEquals(items, service.getSecureItems())
        assertEquals(2, service.importAuthenticatorMigrationBatch(plan, items.mapTo(mutableSetOf()) { it.id }))
        assertEquals(before + 1, storage.writes)
        val cold = service(storage)
        assertIs<VaultOpenResult.Success>(cold.unlock("master"))
        assertEquals(items, cold.getSecureItems())
        cold.close(); service.close()
    }

    @Test fun unreadableObservedWriteRevokesSessionInsteadOfReportingZeroOrSuccess() = runTest {
        val storage = FaultStorage()
        val service = service(storage)
        service.create("master")
        val items = GoogleMigrationFixture.items()
        val plan = buildAuthenticatorMigrationPlan(items, emptyList(), service.sessionGeneration)
        storage.failure = Failure.UNREADABLE_AFTER
        assertFailsWith<IllegalStateException> { service.importAuthenticatorMigrationBatch(plan, items.mapTo(mutableSetOf()) { it.id }) }
        assertFalse(service.isUnlocked)
        storage.failure = Failure.NONE
        val cold = service(storage)
        assertIs<VaultOpenResult.Success>(cold.unlock("master"))
        assertEquals(items, cold.getSecureItems(), "Atomic replacement survived; an uncertain result must not be reported as zero imported")
        cold.close(); service.close()
    }

    @Test fun newDuplicatesRequireFreshReviewAndExplicitExistingCopyIsAllowed() = runTest {
        val storage = FaultStorage()
        val service = service(storage)
        service.create("master")
        val items = GoogleMigrationFixture.items()
        val stale = buildAuthenticatorMigrationPlan(items, emptyList(), service.sessionGeneration)
        val existing = items[0].copy(id = "preexisting")
        service.saveSecureItem(existing, 1_000)
        val before = storage.read()!!
        assertFailsWith<AuthenticatorMigrationReviewChangedException> { service.importAuthenticatorMigrationBatch(stale, setOf(items[0].id)) }
        assertContentEquals(before, storage.read())
        val reviewed = buildAuthenticatorMigrationPlan(items, service.getSecureItems(), service.sessionGeneration)
        assertEquals(1, service.importAuthenticatorMigrationBatch(reviewed, setOf(items[0].id)))
        assertEquals(setOf(existing.id, items[0].id), service.getSecureItems().mapTo(mutableSetOf()) { it.id })
        service.close()
    }

    @Test fun invalidSelectionInBatchDuplicatesAndOldSessionNeverWrite() = runTest {
        val storage = FaultStorage()
        val service = service(storage)
        service.create("master")
        val source = GoogleMigrationFixture.items()
        val items = source + source[0].copy(id = "duplicate")
        val plan = buildAuthenticatorMigrationPlan(items, emptyList(), service.sessionGeneration)
        val before = storage.read()!!
        for (selection in listOf(emptySet(), setOf("missing"), setOf("duplicate"))) {
            assertFailsWith<IllegalArgumentException> { service.importAuthenticatorMigrationBatch(plan, selection) }
            assertContentEquals(before, storage.read())
        }
        service.lock()
        assertIs<VaultOpenResult.Success>(service.unlock("master"))
        assertFailsWith<VaultLockedException> { service.importAuthenticatorMigrationBatch(plan, setOf(source[0].id)) }
        assertContentEquals(before, storage.read())
        service.close()
    }

    private fun service(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(10_000))
    private enum class Failure { NONE, BEFORE, AFTER, UNREADABLE_AFTER }
    private class FaultStorage : VaultStorage {
        var failure = Failure.NONE
        var writes = 0
        private var data: ByteArray? = null
        override suspend fun exists() = data != null
        override suspend fun read(): ByteArray? {
            check(failure != Failure.UNREADABLE_AFTER) { "Synthetic observation failure" }
            return data?.copyOf()
        }
        override suspend fun write(data: ByteArray) {
            writes++
            check(failure != Failure.BEFORE) { "Synthetic pre-replace failure" }
            this.data = data.copyOf()
            check(failure != Failure.AFTER && failure != Failure.UNREADABLE_AFTER) { "Synthetic post-replace failure" }
        }
    }
}
