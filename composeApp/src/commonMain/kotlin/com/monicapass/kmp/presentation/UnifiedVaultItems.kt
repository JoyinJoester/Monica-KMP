package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.NativeItemSummary

internal enum class UnifiedVaultKind { ALL, PASSWORD, AUTHENTICATOR, NOTE, WALLET, PASSKEY, STEAM, OTHER }
internal enum class UnifiedVaultTarget { PASSWORD, SECURE, PASSKEY, NATIVE }

/** Display metadata only. The original owner revalidates and opens the ID when selected. */
internal data class UnifiedVaultItem(
    val key: String,
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: UnifiedVaultKind,
    val target: UnifiedVaultTarget,
    val favorite: Boolean = false,
    val categoryIds: Set<String> = emptySet(),
    val searchValues: List<String> = emptyList(),
    val source: String = "local",
    val sourceName: String = "Monica",
    val members: Int = 1,
) {
    override fun toString() = "UnifiedVaultItem(<redacted>)"
}

internal fun localUnifiedVaultItems(entries: List<VaultEntry>, secure: List<VaultSecureItem>, passkeys: List<VaultPasskey>): List<UnifiedVaultItem> = buildList {
    entries.filter { !it.isDeleted && !it.isArchived }.groupBy { it.localPasswordProjectIdentity() }.forEach { (identity, group) ->
        val first = group.first()
        add(UnifiedVaultItem("password:$identity", first.id, first.title,
            first.username.ifBlank { first.website }, UnifiedVaultKind.PASSWORD, UnifiedVaultTarget.PASSWORD,
            group.any { it.isFavorite }, group.mapNotNull { it.categoryId }.toSet(),
            group.flatMap { listOf(it.title, it.username, it.website, it.appName) }, members = group.size))
    }
    secure.filter { !it.isDeleted && !it.isArchived }.forEach { item ->
        val kind = when (item.itemType) {
            VaultSecureItemType.AUTHENTICATOR -> if (item.authenticator?.otpType == VaultOtpType.STEAM) UnifiedVaultKind.STEAM else UnifiedVaultKind.AUTHENTICATOR
            VaultSecureItemType.NOTE -> UnifiedVaultKind.NOTE
            else -> UnifiedVaultKind.WALLET
        }
        val subtitle = when (item.itemType) {
            VaultSecureItemType.AUTHENTICATOR -> listOf(item.authenticator?.issuer, item.authenticator?.accountName)
            VaultSecureItemType.NOTE -> item.note?.tags.orEmpty()
            VaultSecureItemType.BANK_CARD -> listOf(item.bankCard?.bankName, item.bankCard?.cardholderName)
            VaultSecureItemType.DOCUMENT -> listOf(item.document?.fullName)
            VaultSecureItemType.BILLING_ADDRESS -> listOf(item.billingAddress?.fullName, item.billingAddress?.city)
            VaultSecureItemType.PAYMENT_ACCOUNT -> listOf(item.paymentAccount?.provider, item.paymentAccount?.accountName)
        }.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
        add(UnifiedVaultItem("secure:${item.id}", item.id, item.title, subtitle, kind, UnifiedVaultTarget.SECURE,
            item.isFavorite, setOfNotNull(item.categoryId)))
    }
    passkeys.forEach { item ->
        add(UnifiedVaultItem("passkey:${item.id}", item.id, item.displayTitle(),
            listOf(item.rpId, item.userName).filter { it.isNotBlank() }.joinToString(" · "),
            UnifiedVaultKind.PASSKEY, UnifiedVaultTarget.PASSKEY, item.isFavorite, setOfNotNull(item.categoryId)))
    }
}

internal fun nativeUnifiedVaultItem(source: String, name: String, row: NativeItemSummary): UnifiedVaultItem {
    val kind = when (row.type?.lowercase()) {
        "login", "password", "sso", "wifi", "ssh-key", "barcode" -> UnifiedVaultKind.PASSWORD
        "totp" -> UnifiedVaultKind.AUTHENTICATOR
        "note" -> UnifiedVaultKind.NOTE
        "bank_card", "document", "billing_address", "payment_account", "card", "document-ref", "billing-address", "payment-account" -> UnifiedVaultKind.WALLET
        "passkey" -> UnifiedVaultKind.PASSKEY
        "steam-mafile", "steam_mafile" -> UnifiedVaultKind.STEAM
        else -> UnifiedVaultKind.OTHER
    }
    return UnifiedVaultItem("native:${source.length}:$source${row.id}", row.id, row.title, "", kind,
        UnifiedVaultTarget.NATIVE, row.favorite, source = source, sourceName = name)
}

internal fun groupUnifiedVaultItemsByInitial(
    items: List<UnifiedVaultItem>,
    preparedKeys: Map<String, String> = emptyMap(),
): Map<String, List<UnifiedVaultItem>> {
    val sortKeys = items.asSequence().map { it.title }.distinct().associateWith { title ->
        preparedKeys[title] ?: unifiedVaultTitleSortKey(title)
    }
    return items.groupBy { item ->
        sortKeys.getValue(item.title).firstOrNull()?.takeIf { it in 'a'..'z' }?.uppercase() ?: "#"
    }.entries.sortedWith(compareBy({ it.key == "#" }, { it.key })).associate { (initial, rows) ->
        initial to rows.sortedWith(compareBy({ sortKeys.getValue(it.title) }, { it.key }))
    }
}

internal fun filterUnifiedVaultSections(sections: Map<String, List<UnifiedVaultItem>>, preferences: VaultV2UiPreferences,
    query: String, source: String? = null): Map<String, List<UnifiedVaultItem>> {
    val filter = UnifiedVaultKind.entries.firstOrNull { it.name == preferences.filter } ?: UnifiedVaultKind.ALL
    val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return buildMap {
        sections.forEach { (initial, rows) ->
            val matches = rows.filter { item ->
                (source == null || source == item.source) && (filter == UnifiedVaultKind.ALL || item.kind == filter) &&
                    (!preferences.favoritesOnly || item.favorite) && (!preferences.uncategorizedOnly || item.categoryIds.isEmpty()) &&
                    (preferences.categoryId == null || preferences.categoryId in item.categoryIds) &&
                    terms.all { term -> (item.searchValues + listOf(item.title, item.subtitle, item.sourceName)).any { it.contains(term, true) } }
            }
            if (matches.isNotEmpty()) put(initial, matches)
        }
    }
}

internal fun vaultTitleNeedsTransliteration(title: String): Boolean = title.any { it.code > 0x7f }

internal fun unifiedVaultTitleSortKey(title: String): String {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return "#"
    val latin = if (vaultTitleNeedsTransliteration(trimmed)) transliterateVaultTitle(trimmed) else trimmed
    return buildString(latin.length) {
        latin.forEach { char ->
            when {
                char.isLetterOrDigit() -> append(char)
                char.isWhitespace() && isNotEmpty() && last() != ' ' -> append(' ')
            }
        }
    }.trimEnd().ifEmpty { trimmed }.lowercase()
}

internal expect fun transliterateVaultTitle(title: String): String
