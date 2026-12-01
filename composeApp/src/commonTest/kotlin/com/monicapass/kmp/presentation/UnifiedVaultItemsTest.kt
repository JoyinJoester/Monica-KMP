package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.*
import kotlin.test.*

class UnifiedVaultItemsTest {
    @Test fun includesEveryLocalTypeWithoutIndexingSecretsOrArchivedRows() {
        val password = VaultEntry("same", "Account", "user", "secret-password")
        val secure = VaultSecureItemType.entries.map { type ->
            VaultSecureItem(type.name, type, "Same title", note = if (type == VaultSecureItemType.NOTE) VaultNoteData("secret-note") else null)
        }
        val passkey = VaultPasskey("same", "credential", "example.invalid", "Example", "user-id", "user", "User", publicKey = "public", privateKeyReference = "secret-key")
        val rows = localUnifiedVaultItems(listOf(password, password.copy(id = "wifi", loginType = VaultEntry.LOGIN_TYPE_WIFI),
            password.copy(id = "trash", isDeleted = true), password.copy(id = "archive", isArchived = true)), secure, listOf(passkey))
        assertEquals(9, rows.size)
        assertEquals(rows.size, rows.map { it.key }.distinct().size)
        assertEquals(2, rows.count { it.kind == UnifiedVaultKind.PASSWORD })
        for (secret in listOf("secret-password", "secret-note", "secret-key"))
            assertTrue(filterUnifiedVaultItems(rows, VaultV2UiPreferences(), secret).isEmpty())
    }

    @Test fun groupsOnlyRealProjectsAndSearchesEveryMember() {
        val first = VaultEntry("one", "Shared", "first", "secret", passwordGroupId = "project")
        val second = first.copy(id = "two", username = "second", isFavorite = true, categoryId = "folder")
        val unrelated = first.copy(id = "three", passwordGroupId = null)
        val rows = localUnifiedVaultItems(listOf(first, second, unrelated), emptyList(), emptyList())
        assertEquals(2, rows.size)
        val project = filterUnifiedVaultItems(rows, VaultV2UiPreferences(favoritesOnly = true, categoryId = "folder"), "second").single()
        assertEquals(2, project.members)
        assertEquals("one", project.id)
    }

    @Test fun sourceIdentityKeepsSameIdsAndTitlesDistinctAndUnknownTypesVisible() {
        val native = NativeItemSummary("same", "Same title", NativeItemPage.VAULT_V2, "api-token")
        val rows = listOf(nativeUnifiedVaultItem("mdbx:a", "A", native), nativeUnifiedVaultItem("mdbx:b", "B", native))
        assertEquals(2, rows.map { it.key }.distinct().size)
        assertEquals(UnifiedVaultKind.OTHER, rows.first().kind)
        assertEquals(rows.take(1), filterUnifiedVaultItems(rows, VaultV2UiPreferences(), "", "mdbx:a"))
    }

    @Test fun categoriesFavoritesKindsAndSearchComposeWithoutMutatingInput() {
        val rows = localUnifiedVaultItems(listOf(VaultEntry("p", "Alpha", "alice", "secret", isFavorite = true, categoryId = "work")),
            listOf(VaultSecureItem("n", VaultSecureItemType.NOTE, "Alpha note", note = VaultNoteData("hidden"))), emptyList())
        assertEquals("p", filterUnifiedVaultItems(rows, VaultV2UiPreferences(favoritesOnly = true), "alpha alice").single().id)
        assertEquals("n", filterUnifiedVaultItems(rows, VaultV2UiPreferences(uncategorizedOnly = true), "").single().id)
        assertTrue(filterUnifiedVaultItems(rows, VaultV2UiPreferences(filter = "PASSKEY"), "").isEmpty())
        assertEquals(2, filterUnifiedVaultItems(rows, VaultV2UiPreferences(filter = "old-unknown"), "").size)
        assertEquals("中", unifiedVaultSection("中文"))
        assertEquals("#", unifiedVaultSection("123"))
    }
}
