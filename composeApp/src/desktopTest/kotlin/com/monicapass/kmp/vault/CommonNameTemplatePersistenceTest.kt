package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class CommonNameTemplatePersistenceTest {
    @Test fun independentNameSaveIsEncryptedDeduplicatedAndColdReadableWithoutSavingParentCard() = runTest {
        val storage = Storage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        service.create(MASTER)
        val card = VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("4111", "Saved holder", "", ""))
        service.saveSecureItem(card, 1)
        val storedCard = service.getSecureItems().single()
        val writes = storage.writes
        val generation = service.sessionGeneration
        val results = listOf("  New   Holder  ", "new holder", "NEW\tHOLDER").map { name ->
            async { service.saveCommonNameTemplate(name, "Name", generation) }
        }.awaitAll()
        assertEquals(1, results.map { it.id }.distinct().size)
        assertEquals(writes + 1, storage.writes)
        assertFalse(checkNotNull(storage.bytes).decodeToString().contains("New Holder"))
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
        assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
        assertEquals("NAME", cold.getCommonAccountTemplates().single().type)
        assertEquals("New Holder", cold.getCommonAccountTemplates().single().content)
        assertEquals(storedCard, cold.getSecureItems().single())
        service.close(); cold.close()
    }

    @Test fun failureDoesNotPublishTemplateAndRetrySavesOnlyOnce() = runTest {
        val storage = Storage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        service.create(MASTER)
        val before = checkNotNull(storage.bytes).copyOf()
        storage.fail = true
        assertFailsWith<IllegalStateException> { service.saveCommonNameTemplate("Retry holder", "Name", service.sessionGeneration) }
        assertTrue(service.getCommonAccountTemplates().isEmpty())
        assertContentEquals(before, storage.bytes)
        storage.fail = false
        service.saveCommonNameTemplate("Retry holder", "Name", service.sessionGeneration)
        service.saveCommonNameTemplate(" retry HOLDER ", "Name", service.sessionGeneration)
        assertEquals(1, service.getCommonAccountTemplates().size)
        service.close()
    }

    @Test fun completionWaitsForEncryptedWriteAndStaleGenerationCannotSaveAfterUnlock() = runTest {
        val storage = Storage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        service.create(MASTER)
        val generation = service.sessionGeneration
        val gate = CompletableDeferred<Unit>()
        storage.gate = gate
        val saving = async { service.saveCommonNameTemplate("Pending holder", "Name", generation) }
        storage.entered.await()
        assertFalse(saving.isCompleted)
        gate.complete(Unit)
        assertEquals("Pending holder", saving.await().content)
        storage.gate = null
        service.lock(); service.unlock(MASTER)
        val before = checkNotNull(storage.bytes).copyOf()
        assertFailsWith<VaultLockedException> { service.saveCommonNameTemplate("Late holder", "Name", generation) }
        assertContentEquals(before, storage.bytes)
        assertEquals(listOf("Pending holder"), service.getCommonAccountTemplates().map { it.content })
        service.close()
    }

    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        var writes = 0
        var fail = false
        var gate: CompletableDeferred<Unit>? = null
        val entered = CompletableDeferred<Unit>()
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) {
            if (fail) error("Synthetic storage failure")
            gate?.let { entered.complete(Unit); it.await() }
            bytes = data.copyOf(); writes++
        }
    }
    private companion object { const val MASTER = "Common-Name-Synthetic-Master!" }
}
