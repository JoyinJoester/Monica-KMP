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
        val sections = groupUnifiedVaultItemsByInitial(rows)
        assertEquals(9, rows.size)
        assertEquals(rows.size, rows.map { it.key }.distinct().size)
        assertEquals(2, rows.count { it.kind == UnifiedVaultKind.PASSWORD })
        for (secret in listOf("secret-password", "secret-note", "secret-key"))
            assertTrue(filterUnifiedVaultSections(sections, VaultV2UiPreferences(), secret).isEmpty())
    }

    @Test fun groupsOnlyRealProjectsAndSearchesEveryMember() {
        val first = VaultEntry("one", "Shared", "first", "secret", passwordGroupId = "project")
        val second = first.copy(id = "two", username = "second", isFavorite = true, categoryId = "folder")
        val unrelated = first.copy(id = "three", passwordGroupId = null)
        val rows = localUnifiedVaultItems(listOf(first, second, unrelated), emptyList(), emptyList())
        assertEquals(2, rows.size)
        val project = filterUnifiedVaultSections(groupUnifiedVaultItemsByInitial(rows),
            VaultV2UiPreferences(favoritesOnly = true, categoryId = "folder"), "second").values.flatten().single()
        assertEquals(2, project.members)
        assertEquals("one", project.id)
    }

    @Test fun sourceIdentityKeepsSameIdsAndTitlesDistinctAndUnknownTypesVisible() {
        val native = NativeItemSummary("same", "Same title", NativeItemPage.VAULT_V2, "api-token")
        val rows = listOf(nativeUnifiedVaultItem("mdbx:a", "A", native), nativeUnifiedVaultItem("mdbx:b", "B", native))
        assertEquals(2, rows.map { it.key }.distinct().size)
        assertEquals(UnifiedVaultKind.OTHER, rows.first().kind)
        assertEquals(rows.take(1), filterUnifiedVaultSections(
            groupUnifiedVaultItemsByInitial(rows), VaultV2UiPreferences(), "", "mdbx:a").values.flatten())
    }

    @Test fun categoriesFavoritesKindsAndSearchComposeWithoutMutatingInput() {
        val rows = localUnifiedVaultItems(listOf(VaultEntry("p", "Alpha", "alice", "secret", isFavorite = true, categoryId = "work")),
            listOf(VaultSecureItem("n", VaultSecureItemType.NOTE, "Alpha note", note = VaultNoteData("hidden"))), emptyList())
        val sections = groupUnifiedVaultItemsByInitial(rows)
        assertEquals("p", filterUnifiedVaultSections(sections, VaultV2UiPreferences(favoritesOnly = true), "alpha alice").values.flatten().single().id)
        assertEquals("n", filterUnifiedVaultSections(sections, VaultV2UiPreferences(uncategorizedOnly = true), "").values.flatten().single().id)
        assertTrue(filterUnifiedVaultSections(sections, VaultV2UiPreferences(filter = "PASSKEY"), "").isEmpty())
        assertEquals(2, filterUnifiedVaultSections(sections, VaultV2UiPreferences(filter = "old-unknown"), "").values.flatten().size)
    }

    @Test fun chineseTitlesUseLatinInitialsAndPinyinOrder() {
        val titles = listOf("123", "希", "西安", "汪", "Steam", "热", "蒋", "École", "裕", "Xi account", "!!!", "　")
        val rows = localUnifiedVaultItems(titles.mapIndexed { index, title -> VaultEntry("test-$index", title, "", "") },
            emptyList(), emptyList())
        val sections = groupUnifiedVaultItemsByInitial(rows)

        assertEquals(listOf("E", "J", "R", "S", "W", "X", "Y", "#"), sections.keys.toList())
        assertEquals(listOf("École", "蒋", "热", "Steam", "汪", "希", "Xi account", "西安", "裕", "!!!", "　", "123"),
            sections.values.flatten().map { it.title })

        val matches = filterUnifiedVaultSections(sections, VaultV2UiPreferences(), "西")
        assertEquals(listOf("X"), matches.keys.toList())
        assertEquals("西安", matches.getValue("X").single().title)
    }

    @Test fun phrasesSourceAndTitleFiltersDoNotCombineUnrelatedFields() {
        val entry = VaultEntry("one", "Team Mail", "Alice", "hidden", websites = listOf("https://alternate.invalid"))
        val local = localUnifiedVaultItems(listOf(entry), emptyList(), emptyList()).single()
        val other = local.copy(key = "other", id = "two", title = "Team Shared Mail", sourceName = "My Work", source = "work", searchValues = emptyList())
        val rows = groupUnifiedVaultItemsByInitial(listOf(local, other))
        fun ids(q: String) = filterUnifiedVaultSections(rows, VaultV2UiPreferences(), q).values.flatten().map { it.id }
        assertEquals(listOf("one"), ids("“Team Mail” alternate.invalid"))
        assertEquals(listOf("two"), ids("=vault:\"My Work\" =title:shared alice"))
        assertTrue(ids("=vault:Work").isEmpty())
        assertTrue(ids("=title:alice").isEmpty())
        assertTrue(ids("\"Mail Alice\"").isEmpty())
        assertEquals(2, ids("team mail").size)
    }

    @Test fun preparedPinyinIsSearchableWithoutChangingTheDisplayedTitle() {
        val rows = localUnifiedVaultItems(listOf(VaultEntry("p", "西安", "", "")), emptyList(), emptyList())
        val keys = mapOf("西安" to unifiedVaultTitleSortKey("西安"))
        val matches = filterUnifiedVaultSections(groupUnifiedVaultItemsByInitial(rows, keys), VaultV2UiPreferences(), "Xian", preparedKeys = keys)
        assertEquals("西安", matches.getValue("X").single().title)
    }
}
