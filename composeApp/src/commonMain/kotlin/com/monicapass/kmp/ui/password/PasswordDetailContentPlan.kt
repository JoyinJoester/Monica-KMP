package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.VaultEntry

/** Read-only layout projection. The selected row remains the content owner in this migration. */
internal data class PasswordDetailContentPlan(
    val primaryGroup: ProjectCredentialGroup.Group?,
    val additionalGroups: Map<String, ProjectCredentialGroup.Group>,
    val unreadableCredentialRows: List<VaultEntry>,
    val blocks: Map<String, PasswordContentBlocks.Stored>,
    val tokens: List<String>,
    val firstWalletToken: String?,
)

internal fun passwordDetailContentPlan(
    entry: VaultEntry,
    projectEntries: List<VaultEntry>,
    includeCredentials: Boolean = true,
): PasswordDetailContentPlan {
    val rows = if (includeCredentials) passwordProjectEntries(entry, projectEntries) else emptyList()
    val restored = runCatching { ProjectCredentialGroup.restore(rows, rows.associate { it.id to it.customFields }) }
    val groups = restored.getOrDefault(emptyList())
    val additional = groups.drop(1).associateBy { ProjectCredentialGroup.token(it.id) }
    val blocks = PasswordContentBlocks.read(entry.customFields).associateBy { it.token }
    val defaults = listOf("AUTHENTICATOR", "PAYMENT", "DOCUMENT", "CUSTOM_FIELDS", "ATTACHMENTS", "NOTES", "ADDRESS")
    val tokens = (EntryContentFields.order(entry.customFields) + additional.keys + blocks.keys + defaults)
        .map { if (it == "CONTACT") "ADDRESS" else it }
        .distinct()
        .filter { it in defaults || it in additional || it in blocks }
    val walletTokens = buildSet {
        if (hasPasswordWalletSection(entry, EmbeddedWalletContent.Kind.BANK_CARD)) add("PAYMENT")
        if (hasPasswordWalletSection(entry, EmbeddedWalletContent.Kind.DOCUMENT)) add("DOCUMENT")
        if (hasPasswordWalletSection(entry, EmbeddedWalletContent.Kind.ADDRESS)) add("ADDRESS")
        // A future wallet kind still needs its preserved-content notice even with no readable card.
        val knownFields = EmbeddedWalletContent.Kind.entries.map { EmbeddedWalletContent.fieldName(it) }.toSet()
        if (entry.customFields.any { EmbeddedWalletContent.isMetadata(it.title) && it.title !in knownFields }) add("PAYMENT")
    }
    return PasswordDetailContentPlan(
        primaryGroup = groups.firstOrNull(),
        additionalGroups = additional,
        unreadableCredentialRows = if (restored.isFailure) rows else emptyList(),
        blocks = blocks,
        tokens = tokens,
        firstWalletToken = tokens.firstOrNull { it in walletTokens },
    )
}
