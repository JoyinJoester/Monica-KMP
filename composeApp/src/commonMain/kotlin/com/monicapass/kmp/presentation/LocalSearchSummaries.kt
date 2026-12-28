package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.PasswordTags
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal suspend fun SecureVaultService.localSearchSummaries(only: ProviderSearchResult? = null) = buildList {
    fun include(type: LocalSearchType, id: String) = only == null || only.localType == type && only.entryId == id
    for (entry in getAll()) {
        currentCoroutineContext().ensureActive()
        if (!include(LocalSearchType.ENTRY, entry.id) || entry.isDeleted || entry.isArchived ||
            entry.keepassDatabaseId != null || entry.bitwardenVaultId != null || entry.mdbxDatabaseId != null) continue
        add(ProviderSearchResult(ProviderSearchKind.LOCAL, "local", entry.id, localSearchRevision(entry), "",
            entry.title, entry.username, entry.website, keywords = PasswordTags.read(entry.customFields) + entry.allWebsites))
    }
    val secure = getSecureItems().filter { include(LocalSearchType.SECURE, it.id) && it.keepassDatabaseId == null &&
        it.bitwardenVaultId == null && it.mdbxDatabaseId == null }.associateBy { it.id }
    val keys = getPasskeys().filter { include(LocalSearchType.PASSKEY, it.id) && it.keepassDatabaseId == null &&
        it.bitwardenVaultId == null && it.mdbxDatabaseId == null }.associateBy { it.id }
    for (row in localUnifiedVaultItems(emptyList(), secure.values.toList(), keys.values.toList())) {
        currentCoroutineContext().ensureActive()
        val key = row.target == UnifiedVaultTarget.PASSKEY
        val revision = if (key) searchHash(Json.encodeToString(keys.getValue(row.id)))
            else searchHash(Json.encodeToString(secure.getValue(row.id)))
        add(ProviderSearchResult(ProviderSearchKind.LOCAL, "local", row.id, revision, "", row.title, row.subtitle, "",
            localType = if (key) LocalSearchType.PASSKEY else LocalSearchType.SECURE))
    }
}
