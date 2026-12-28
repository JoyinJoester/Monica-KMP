package com.monicapass.kmp.providers

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.providers.bitwarden.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class ProviderSearchKind { LOCAL, KEEPASS, BITWARDEN, MDBX }
enum class LocalSearchType { ENTRY, SECURE, PASSKEY }
enum class ProviderSearchIssue { LOCKED, UNAVAILABLE, REAUTHENTICATE, PROTECTED }

/** Only display summaries and opaque revision hashes survive a search. */
data class ProviderSearchResult(val kind: ProviderSearchKind, val sourceId: String, val entryId: String,
    val revision: String, val sourceName: String, val title: String, val username: String, val website: String,
    val mdbxType: String? = null, val readOnly: Boolean = false,
    val localType: LocalSearchType = LocalSearchType.ENTRY, val keywords: List<String> = emptyList()) {
    val identity: String get() = listOf(kind.name, sourceId, localType.name, entryId).joinToString("") { "${it.length}:$it" }
    override fun toString() = "ProviderSearchResult(<summary>)"
}
data class ProviderSearchSource(val kind: ProviderSearchKind, val sourceId: String, val name: String, val issue: ProviderSearchIssue)

internal suspend fun localSearchRevision(entry: VaultEntry): String = searchHash(Json.encodeToString(entry))
internal suspend fun bitwardenSearchRevision(saved: SavedBitwardenConnection): String = searchHash(Json.encodeToString(saved))
internal suspend fun searchHash(value: String): String {
    val bytes = value.encodeToByteArray()
    return try { providerSha256(bytes) } finally { bytes.fill(0) }
}

internal fun searchableLocalEntry(entry: VaultEntry) = !entry.isDeleted && !entry.isArchived &&
    entry.loginType == VaultEntry.LOGIN_TYPE_PASSWORD && entry.keepassDatabaseId == null &&
    entry.bitwardenVaultId == null && entry.mdbxDatabaseId == null

internal fun searchableBitwardenCipher(cipher: BitwardenVaultCipher) = cipher.deletedDate == null && cipher.reprompt == 0 &&
    cipher.readOnlyReason in setOf(null, BitwardenVaultReadOnlyReason.SERVER_READ_ONLY) && cipher.name.isNotBlank()

internal fun ProviderConnections.canSearch(saved: SavedBitwardenConnection): Boolean {
    val id = saved.account.providerIdentity()
    return searchableBitwardenAccount(saved) && "bitwarden:$id" !in pendingWrites &&
        bitwarden.singleOrNull { it.account.providerIdentity() == id } == saved
}

internal fun SavedBitwardenConnection.matchesSearchView(view: BitwardenVaultView) =
    searchableBitwardenAccount(this) && searchableBitwardenAccount(copy(account = view.account)) &&
        account.providerIdentity() == view.account.providerIdentity() &&
        account.vaultKeyBase64 == view.account.vaultKeyBase64 && snapshot == view.snapshot

internal fun searchableBitwardenAccount(saved: SavedBitwardenConnection) = !saved.account.requiresReauthentication &&
    !saved.account.serverDeleted && saved.account.securityOperationId == null && !saved.account.requiresReconciliation
