package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import kotlin.test.Test
import kotlin.test.assertEquals

class PasswordDisplayPolicyTest {
    @Test
    fun smartDedupeMergesSameAccountAndPasswordWithoutMutatingSource() {
        val local = duplicateEntry(
            id = "local",
            title = "GitHub",
            username = "user@example.com",
            website = "https://www.github.com/",
            updatedAtEpochMillis = 10,
        )
        val bitwarden = duplicateEntry(
            id = "bitwarden",
            title = " github ",
            username = "USER@example.com",
            website = "github.com:443",
            bitwardenVaultId = 7,
            bitwardenCipherId = "cipher",
            updatedAtEpochMillis = 20,
        )
        val source = listOf(local, bitwarden)
        val sourceSnapshot = source.toList()

        val displayed = smartDedupeVaultEntries(source)

        assertEquals(bitwarden, displayed.single())
        assertEquals(sourceSnapshot, source)
    }

    @Test
    fun smartDedupeKeepsCompletenessAheadOfFavoriteSourceAndUpdateTime() {
        val completeLocal = duplicateEntry(
            id = "complete-local",
            notes = "Recovery instructions",
            updatedAtEpochMillis = 10,
        )
        val favoriteExternalNewer = duplicateEntry(
            id = "favorite-external-newer",
            isFavorite = true,
            bitwardenVaultId = 7,
            bitwardenCipherId = "cipher",
            updatedAtEpochMillis = 40,
        )

        assertEquals(
            "complete-local",
            smartDedupeVaultEntries(listOf(completeLocal, favoriteExternalNewer)).single().id,
        )
    }

    @Test
    fun smartDedupeKeepsFavoriteAheadOfSourceAndUpdateTime() {
        val favoriteLocal = duplicateEntry(
            id = "favorite-local",
            isFavorite = true,
            updatedAtEpochMillis = 10,
        )
        val externalNewer = duplicateEntry(
            id = "external-newer",
            bitwardenVaultId = 7,
            bitwardenCipherId = "cipher",
            updatedAtEpochMillis = 40,
        )

        assertEquals(
            "favorite-local",
            smartDedupeVaultEntries(listOf(favoriteLocal, externalNewer)).single().id,
        )
    }

    @Test
    fun smartDedupeKeepsConflictAndExternalSourceAheadOfUpdateTime() {
        val localNewest = duplicateEntry(id = "local-newest", updatedAtEpochMillis = 40)
        val externalNewer = duplicateEntry(
            id = "external-newer",
            bitwardenVaultId = 7,
            bitwardenCipherId = "cipher",
            updatedAtEpochMillis = 30,
        )
        val conflictOldest = duplicateEntry(
            id = "conflict-oldest",
            keepassDatabaseId = 8,
            keepassEntryUuid = "uuid",
            bitwardenVaultId = 7,
            bitwardenCipherId = "cipher",
            updatedAtEpochMillis = 10,
        )

        assertEquals(
            "conflict-oldest",
            smartDedupeVaultEntries(listOf(localNewest, externalNewer, conflictOldest)).single().id,
        )
    }

    @Test
    fun smartDedupeUsesUpdateTimeAsTheFinalTieBreaker() {
        val older = duplicateEntry(id = "older", updatedAtEpochMillis = 10)
        val newer = duplicateEntry(id = "newer", updatedAtEpochMillis = 20)

        assertEquals("newer", smartDedupeVaultEntries(listOf(older, newer)).single().id)
    }

    @Test
    fun smartDedupeKeepsDistinctPasswordsForTheSameAccount() {
        val source = listOf(
            VaultEntry("old", "Example", "user", "old-secret", "https://example.com/login"),
            VaultEntry("new", "Example", "user", "new-secret", "example.com/login/"),
        )

        assertEquals(setOf("old", "new"), smartDedupeVaultEntries(source).mapTo(mutableSetOf(), VaultEntry::id))
    }

    @Test
    fun searchCategoryAndExplicitSourceViewsKeepRawRows() {
        val entries = listOf(
            VaultEntry("local", "Example", "user", "secret", "example.com", category = "工作"),
            VaultEntry(
                id = "keepass",
                title = "Example",
                username = "user",
                password = "secret",
                website = "https://example.com",
                category = "工作",
                keepassDatabaseId = 8,
                keepassEntryUuid = "uuid",
            ),
        )

        assertEquals(2, filterVaultEntries(entries, "example", smartDeduplicationEnabled = true).size)
        assertEquals(
            2,
            filterVaultEntries(entries, "", category = "工作", smartDeduplicationEnabled = true).size,
        )
        assertEquals(
            listOf("keepass"),
            filterVaultEntries(
                entries,
                "",
                sourceFilter = PasswordSourceFilter.KEEPASS,
                smartDeduplicationEnabled = true,
            ).map(VaultEntry::id),
        )
    }

    private fun duplicateEntry(
        id: String,
        title: String = "Example",
        username: String = "user",
        website: String = "example.com",
        notes: String = "",
        isFavorite: Boolean = false,
        keepassDatabaseId: Long? = null,
        keepassEntryUuid: String? = null,
        bitwardenVaultId: Long? = null,
        bitwardenCipherId: String? = null,
        updatedAtEpochMillis: Long = 0,
    ): VaultEntry = VaultEntry(
        id = id,
        title = title,
        username = username,
        password = "same-secret",
        website = website,
        notes = notes,
        isFavorite = isFavorite,
        keepassDatabaseId = keepassDatabaseId,
        keepassEntryUuid = keepassEntryUuid,
        bitwardenVaultId = bitwardenVaultId,
        bitwardenCipherId = bitwardenCipherId,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )
}
