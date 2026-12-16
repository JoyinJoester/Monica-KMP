package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType

internal enum class TransferIssue { INCOMPLETE, BINDING, ATTACHMENTS, CHANGED, ENCRYPTED }
internal class TransferBlocked(val issue: TransferIssue) : IllegalArgumentException(issue.name)

internal fun BitwardenImportResult.checkedImport(): PortableVaultData {
    if (skippedCipherIds.isNotEmpty() || data.passkeys.any { it.signCount != 0L })
        throw TransferBlocked(TransferIssue.INCOMPLETE)
    return data
}

/** Check incoming links against exactly the objects which survive the selected write mode. */
internal fun PortableVaultData.checkImportLinks(
    mode: PortableImportMode, existing: List<VaultEntry>, existingItems: List<VaultSecureItem>,
) {
    if (entries.isEmpty() && secureItems.isEmpty() && passkeys.isEmpty() &&
        (mode == PortableImportMode.REPLACE || categories.isEmpty() && androidBackupExtras.isEmpty()))
        throw TransferBlocked(TransferIssue.INCOMPLETE)
    val passwords = entries.mapTo(hashSetOf()) { it.id }
    val items = mutableMapOf<String, VaultSecureItem>()
    if (mode == PortableImportMode.MERGE) {
        existing.mapTo(passwords) { it.id }
        existingItems.associateByTo(items) { it.id }
    }
    secureItems.associateByTo(items) { it.id }
    if (passkeys.any { it.boundPasswordId != null && it.boundPasswordId !in passwords } ||
        secureItems.any { item -> item.authenticator?.boundPasswordId?.let { it !in passwords } == true } ||
        entries.any { entry -> entry.ssoRefEntryId?.let { it !in passwords || it == entry.id } == true ||
            entry.boundNoteId?.let { items[it]?.itemType != VaultSecureItemType.NOTE } == true }) {
        throw TransferBlocked(TransferIssue.BINDING)
    }
}

/** Counts only. Never retain field values or attachment names in the confirmation UI. */
internal data class CsvExportReview(
    val target: com.monicapass.kmp.vault.ImportTarget,
    val extraUrls: Int, val urlRules: Int, val customFields: Int, val history: Int, val attachments: Int,
    val otp: Int, val secureItems: Int, val passkeys: Int,
)
