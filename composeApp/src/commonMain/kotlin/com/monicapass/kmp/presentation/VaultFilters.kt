package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*

fun filterVaultEntries(
    entries: List<VaultEntry>,
    query: String,
    favoriteOnly: Boolean = false,
    notesOnly: Boolean = false,
    authenticatorOnly: Boolean = false,
    attachmentsOnly: Boolean = false,
    category: String? = null,
    sourceFilter: PasswordSourceFilter = PasswordSourceFilter.ALL,
    smartDeduplicationEnabled: Boolean = false,
    applyAllViewDeduplication: Boolean = true,
): List<VaultEntry> {
    val normalized = query.trim().lowercase()
    val filtered = entries
        .asSequence()
        .filter { !favoriteOnly || it.isFavorite }
        .filter { !notesOnly || it.notes.isNotBlank() }
        .filter { !authenticatorOnly || it.hasAuthenticator }
        .filter { !attachmentsOnly || it.attachments.any { attachment -> !attachment.isDeleted } }
        .filter { category == null || it.category == category }
        .filter { it.matchesSourceFilter(sourceFilter) }
        .filter { !it.isDeleted && !it.isArchived }
        .filter { entry ->
            normalized.isEmpty() ||
                entry.title.lowercase().contains(normalized) ||
                entry.username.lowercase().contains(normalized) ||
                entry.website.lowercase().contains(normalized) ||
                entry.websites.any { it.lowercase().contains(normalized) } ||
                entry.email.lowercase().contains(normalized) ||
                entry.appName.lowercase().contains(normalized) ||
                entry.category.lowercase().contains(normalized) ||
                entry.customFields.any { field ->
                    !field.isProtected && when (field.title) {
                        VaultCustomField.USERNAME_ALIAS_FIELD_TITLE -> field.value.lowercase().contains(normalized)
                        VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE,
                        VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE,
                        VaultCustomField.NO_STACK_FIELD_TITLE -> false
                        else -> field.title.lowercase().contains(normalized) ||
                            field.value.lowercase().contains(normalized)
                    }
                }
        }
        .toList()

    val isUnfilteredAllView = applyAllViewDeduplication && normalized.isEmpty() &&
        !favoriteOnly && !notesOnly && !authenticatorOnly && !attachmentsOnly &&
        category == null && sourceFilter == PasswordSourceFilter.ALL
    val displayEntries = when {
        !isUnfilteredAllView -> filtered
        smartDeduplicationEnabled -> smartDedupeVaultEntries(filtered)
        else -> dedupeExactVaultEntries(filtered)
    }
    if (displayEntries.size < 2) return displayEntries
    // Normalize once per row, including titles whose Unicode lowercasing expands characters.
    val keyed = displayEntries.mapTo(ArrayList(displayEntries.size)) { it to it.title.lowercase() }
    keyed.sortWith(compareByDescending<Pair<VaultEntry, String>> { it.first.isFavorite }.thenBy { it.second })
    return keyed.map { it.first }
}

fun smartDedupeVaultEntries(entries: List<VaultEntry>): List<VaultEntry> {
    if (entries.size <= 1) return entries
    val indexById = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
    val result = entries
        .groupBy(::buildSmartDedupeKey)
        .values
        .flatMap { accountEntries ->
            if (accountEntries.size <= 1) {
                accountEntries
            } else {
                accountEntries.groupBy(VaultEntry::password).values.mapNotNull(::pickBestVaultEntry)
            }
        }
    return result.sortedBy { indexById[it.id] ?: Int.MAX_VALUE }
}

private fun dedupeExactVaultEntries(entries: List<VaultEntry>): List<VaultEntry> {
    if (entries.size <= 1) return entries
    val indexById = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
    return entries
        .groupBy(::buildExactDisplayKey)
        .values
        .mapNotNull(::pickBestVaultEntry)
        .sortedBy { indexById[it.id] ?: Int.MAX_VALUE }
}

private fun VaultEntry.matchesSourceFilter(filter: PasswordSourceFilter): Boolean = when (filter) {
    PasswordSourceFilter.ALL -> true
    PasswordSourceFilter.LOCAL -> resolveOwnership() is VaultPasswordOwnership.MonicaLocal
    PasswordSourceFilter.KEEPASS -> when (val ownership = resolveOwnership()) {
        is VaultPasswordOwnership.KeePass -> true
        is VaultPasswordOwnership.Conflict -> ownership.hasKeePass
        else -> false
    }
    PasswordSourceFilter.BITWARDEN -> when (val ownership = resolveOwnership()) {
        is VaultPasswordOwnership.Bitwarden -> true
        is VaultPasswordOwnership.Conflict -> ownership.hasBitwarden
        else -> false
    }
    PasswordSourceFilter.MDBX -> when (val ownership = resolveOwnership()) {
        is VaultPasswordOwnership.Mdbx -> true
        is VaultPasswordOwnership.Conflict -> ownership.hasMdbx
        else -> false
    }
}

private fun buildSmartDedupeKey(entry: VaultEntry): String = listOf(
    normalizeComparableText(entry.title),
    normalizeComparableText(entry.username),
    normalizeWebsiteForDedupe(entry.website),
).joinToString("|")

private fun buildExactDisplayKey(entry: VaultEntry): String = listOf(
    exactSourceKey(entry),
    normalizeComparableText(entry.title),
    normalizeComparableText(entry.username),
    normalizeWebsiteForDedupe(entry.website),
    entry.password,
).joinToString("|")

private fun exactSourceKey(entry: VaultEntry): String = when (val ownership = entry.resolveOwnership()) {
    is VaultPasswordOwnership.KeePass ->
        "kp:${ownership.databaseId}:${entry.keepassEntryUuid.orEmpty()}:${entry.keepassGroupPath.orEmpty()}"
    is VaultPasswordOwnership.Bitwarden ->
        "bw:${ownership.vaultId}:${entry.bitwardenCipherId.orEmpty()}:${entry.bitwardenFolderId.orEmpty()}"
    is VaultPasswordOwnership.Mdbx -> "mdbx:${ownership.databaseId}"
    is VaultPasswordOwnership.Conflict ->
        "conflict:${entry.keepassDatabaseId}:${entry.bitwardenVaultId}:${entry.mdbxDatabaseId}:" +
            "${entry.keepassEntryUuid.orEmpty()}:${entry.bitwardenCipherId.orEmpty()}"
    VaultPasswordOwnership.MonicaLocal -> "local:${entry.categoryId.orEmpty()}"
}

private fun pickBestVaultEntry(candidates: List<VaultEntry>): VaultEntry? = candidates.maxWithOrNull(
    compareBy<VaultEntry> { it.notes.trim().length }
        .thenBy { normalizeWebsiteForDedupe(it.website).length }
        .thenBy { normalizeComparableText(it.username).length }
        .thenBy { if (it.isFavorite) 1 else 0 }
        .thenBy(::ownershipPreference)
        .thenBy(VaultEntry::updatedAtEpochMillis),
)

private fun ownershipPreference(entry: VaultEntry): Int = when (entry.resolveOwnership()) {
    is VaultPasswordOwnership.Conflict -> 2
    is VaultPasswordOwnership.KeePass,
    is VaultPasswordOwnership.Mdbx,
    is VaultPasswordOwnership.Bitwarden -> 1
    VaultPasswordOwnership.MonicaLocal -> 0
}

private fun normalizeComparableText(value: String): String = value.trim().lowercase()

private fun normalizeWebsiteForDedupe(value: String): String {
    val raw = value.trim().lowercase()
    if (raw.isEmpty()) return ""
    val withoutFragment = raw.substringBefore('#').substringBefore('?')
    val scheme = withoutFragment.substringBefore("://", missingDelimiterValue = "")
    val withoutScheme = if (scheme.isNotEmpty()) withoutFragment.substringAfter("://") else withoutFragment
    val authority = withoutScheme.substringBefore('/').substringAfterLast('@')
    val path = withoutScheme.substringAfter('/', missingDelimiterValue = "").trimEnd('/')
    val withoutWww = authority.removePrefix("www.")
    val host = when {
        withoutWww.endsWith(":80") && (scheme.isEmpty() || scheme == "http") -> withoutWww.removeSuffix(":80")
        withoutWww.endsWith(":443") && (scheme.isEmpty() || scheme == "https") -> withoutWww.removeSuffix(":443")
        else -> withoutWww
    }
    return if (path.isBlank()) host else "$host/$path"
}
