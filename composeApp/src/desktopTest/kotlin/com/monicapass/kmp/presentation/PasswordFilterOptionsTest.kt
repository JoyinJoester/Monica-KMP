package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_FAVORITE
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_NOTES
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_UNCATEGORIZED
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_LOCAL_ONLY
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_PASSKEY
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_NOTE
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

class PasswordFilterOptionsTest {
    @Test fun conditionsIntersectButCredentialKindsAreAlternatives() {
        val filter = PasswordFilterOptions(setOf(QUICK_FILTER_FAVORITE, QUICK_FILTER_NOTES), setOf(VaultEntry.LOGIN_TYPE_SSO, VaultEntry.LOGIN_TYPE_WIFI))
        assertTrue(filter.matches(PasswordFilterFacts(favorite = true, notes = true, type = VaultEntry.LOGIN_TYPE_WIFI)))
        assertTrue(filter.matches(PasswordFilterFacts(favorite = true, notes = true, type = VaultEntry.LOGIN_TYPE_SSO)))
        assertFalse(filter.matches(PasswordFilterFacts(favorite = true, notes = true)))
        assertFalse(filter.matches(PasswordFilterFacts(favorite = false, notes = true, type = VaultEntry.LOGIN_TYPE_WIFI)))
        assertFalse(filter.matches(PasswordFilterFacts(favorite = true, notes = false, type = VaultEntry.LOGIN_TYPE_WIFI)))
    }

    @Test fun categoryIdsDistinguishLiteralUncategorizedNameAndBindingsAreIndependent() {
        val entry = VaultEntry("entry", "Test", "user", "secret", categoryId = "named-category", category = "未分类", boundNoteId = "note")
        val facts = entry.filterFacts(setOf("entry"), setOf("entry"))
        assertFalse(PasswordFilterOptions(setOf(QUICK_FILTER_UNCATEGORIZED)).matches(facts))
        assertTrue(PasswordFilterOptions(setOf(QUICK_FILTER_PASSKEY, QUICK_FILTER_NOTE, QUICK_FILTER_LOCAL_ONLY)).matches(facts))
        assertFalse(PasswordFilterOptions(setOf(QUICK_FILTER_PASSKEY)).matches(entry.filterFacts(emptySet(), emptySet())))
    }

    @Test fun localOnlyNeverResetsDatabaseAndFolderIdentityExcludesSameNamedForeignCategory() = runBlocking {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            service.create("filter-master")
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, customization = UiCustomizationPreferences(
                passwordListQuickFiltersEnabled = false, passwordListCategoryQuickFiltersEnabled = false)))
            service.upsertCategory(VaultCategory("work", "Work"))
            service.upsertCategory(VaultCategory("remote", "Work", bitwardenVaultId = 1, bitwardenFolderId = "remote"))
            service.upsert(VaultEntry("local", "Local", "u", "p", categoryId = "work", category = "Work"))
            service.upsert(VaultEntry("remote", "Remote", "u", "p", categoryId = "remote", category = "Work", bitwardenVaultId = 1, bitwardenCipherId = "cipher"))
            val app = VaultAppState(service, scope, System::currentTimeMillis)
            app.initialize(); withTimeout(20_000) { while (!app.isInitialized) delay(5) }
            if (!app.isUnlocked) { app.unlock("filter-master"); withTimeout(20_000) { while (!app.isUnlocked) delay(5) } }
            assertTrue(app.uiCustomizationPreferences.passwordListQuickFiltersEnabled)
            assertTrue(app.uiCustomizationPreferences.passwordListCategoryQuickFiltersEnabled)
            app.selectPasswordFolder(PasswordFolderFilter("local", "work", "Work", setOf("work")))
            assertEquals(listOf("local"), app.visibleEntries.map { it.id })
            app.selectPasswordDatabase("bitwarden:chosen", PasswordSourceFilter.BITWARDEN)
            app.togglePasswordFilter(QUICK_FILTER_LOCAL_ONLY)
            assertEquals("bitwarden:chosen", app.selectedPasswordSourceKey)
            assertTrue(app.visibleEntries.isEmpty())
            app.clearFilters()
            assertNull(app.selectedPasswordSourceKey)
            assertTrue(app.passwordFilterOptions.quick.isEmpty())
        } finally { scope.cancel(); service.close() }
    }
}
