package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class CategoryTreeMutationTest {
    @Test fun failedEncryptedWriteLeavesWholeCategoryTreeAndRecordsUnchanged() = runBlocking {
        val memory = MemoryVaultStorage()
        var fail = false
        val storage = object : InterceptingVaultStorage(memory) {
            override suspend fun intercept(commit: suspend () -> Unit) {
                if (fail) error("synthetic failure before write")
                commit()
            }
        }
        val service = fixture(storage)
        try {
            val categories = service.getCategories(); val entries = service.getAll(); val before = memory.read()!!.copyOf()
            fail = true
            assertFails { service.changeCategoryTree(categories, "work", "Moved", service.sessionGeneration) }
            assertContentEquals(before, memory.read())
            assertEquals(categories, service.getCategories()); assertEquals(entries, service.getAll())
        } finally { service.close() }
    }
    @Test fun movingSubtreeKeepsIdsUnknownFieldsAndLinkedItemsAcrossColdUnlock() = runBlocking {
        val storage = MemoryVaultStorage()
        val service = fixture(storage)
        val before = service.getAll()
        try {
            service.changeCategoryTree(service.getCategories(), "work", "Archive/Work", service.sessionGeneration)
            assertEquals(setOf("Archive/Work", "Archive/Work/Sites", "Personal"), service.getCategories().map { it.name }.toSet())
            val after = service.getAll()
            assertEquals(before.map { it.id }, after.map { it.id })
            assertEquals("Archive/Work/Sites", after.single { it.id == "login" }.category)
            assertEquals(before.single { it.id == "login" }.copy(category = "Archive/Work/Sites"), after.single { it.id == "login" })
            service.lock(); assertIs<VaultOpenResult.Success>(service.unlock("category-master"))
            assertEquals(after, service.getAll())
            assertEquals("child", service.getSecureItems().single().categoryId)
        } finally { service.close() }
    }

    @Test fun deletingSubtreeUncategorizesWithoutDeletingRecordsOrAttachments() = runBlocking {
        val service = fixture(MemoryVaultStorage())
        try {
            val before = service.getAll().single { it.id == "login" }
            service.changeCategoryTree(service.getCategories(), "work", null, service.sessionGeneration)
            assertEquals(listOf("personal"), service.getCategories().map { it.id })
            assertEquals(before.copy(categoryId = null, category = "未分类"), service.getAll().single { it.id == "login" })
            assertNull(service.getSecureItems().single().categoryId)
            assertFalse(service.getAll().single { it.id == "login" }.isDeleted)
        } finally { service.close() }
    }

    @Test fun collisionCycleStaleMenuAndForeignCategoryLeaveCiphertextUnchanged() = runBlocking {
        val storage = MemoryVaultStorage(); val service = fixture(storage)
        try {
            val expected = service.getCategories(); val generation = service.sessionGeneration
            for (path in listOf("Personal", "Work/Sites/Nested", "../Bad")) {
                val bytes = storage.read()!!.copyOf()
                assertFails { service.changeCategoryTree(expected, "work", path, generation) }
                assertContentEquals(bytes, storage.read())
            }
            service.upsertCategory(VaultCategory("foreign", "Foreign", bitwardenVaultId = 5))
            val bytes = storage.read()!!.copyOf()
            assertFails { service.changeCategoryTree(expected, "work", "Renamed", generation) }
            assertFails { service.changeCategoryTree(service.getCategories(), "foreign", "Renamed", generation) }
            assertContentEquals(bytes, storage.read())
            service.lock(); assertIs<VaultOpenResult.Success>(service.unlock("category-master"))
            assertFails { service.changeCategoryTree(service.getCategories(), "work", "Renamed", generation) }
            assertContentEquals(bytes, storage.read())
        } finally { service.close() }
    }

    private suspend fun fixture(storage: VaultStorage): SecureVaultService {
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000)); service.create("category-master")
        listOf(VaultCategory("work", "Work", sortOrder = 2), VaultCategory("child", "Work/Sites", sortOrder = 1), VaultCategory("personal", "Personal", sortOrder = 0)).forEach { service.upsertCategory(it) }
        service.upsert(VaultEntry("login", "Synthetic", "u", "secret", categoryId = "child", category = "Work/Sites",
            customFields = listOf(VaultCustomField("unknown", "Future field", "retained", true))))
        service.saveSecureItem(VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", categoryId = "child", note = VaultNoteData("body")), 1)
        return service
    }
}
