package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.PasswordUrlRules
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.platform.keys.PasswordTemplateCodec
import com.monicapass.kmp.vault.ImportTarget
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private val reservedPrefixes = listOf("monica", "kpxc:", "otp", "timeotp", "hmacotp", "_etm_", "passkey", "keePass")

internal fun isReservedLoginField(name: String) = name.isBlank() || name.startsWith("__") ||
    reservedPrefixes.any { name.startsWith(it, ignoreCase = true) }

internal class BitwardenExportReview(
    val target: ImportTarget,
    val omittedItems: Int,
    val otherItems: Int,
    val otp: Int,
    val history: Int,
)

internal fun VaultEntry.isExportableLogin() = !isDeleted && !isArchived &&
    loginType.equals(VaultEntry.LOGIN_TYPE_PASSWORD, ignoreCase = true) && bitwardenCipherType == 1 &&
    sshKeyData.isBlank() && wifiMetadata.isBlank() && barcodePayload.isBlank() &&
    customFields.none { PasswordTemplateCodec.owns(it.title) }

internal fun VaultEntry.isExportableSshKey() = !isDeleted && !isArchived && isSshKeyEntry() && sshKeyData.isNotBlank()

internal fun VaultSecureItem.isExportableBitwardenItem() = !isDeleted && !isArchived && itemType in setOf(
    VaultSecureItemType.NOTE, VaultSecureItemType.BANK_CARD, VaultSecureItemType.DOCUMENT, VaultSecureItemType.BILLING_ADDRESS,
)

/** Project only reviewed fields. Source IDs, provider metadata and internal content stay in the vault. */
@OptIn(ExperimentalUuidApi::class)
internal fun bitwardenLoginData(
    entries: List<VaultEntry>, categories: List<VaultCategory>, now: Long,
    includeOtp: Boolean, includeHistory: Boolean, secureItems: List<VaultSecureItem> = emptyList(), includeSsh: Boolean = false,
): PortableVaultData {
    val categoryNames = categories.associate { it.id to it.name }
    val folders = linkedMapOf<String, VaultCategory>()
    fun folderFor(name: String?): VaultCategory? = name?.takeIf(String::isNotBlank)?.let {
        folders.getOrPut(it) { VaultCategory(Uuid.random().toString(), it) }
    }
    val logins = entries.filter { it.isExportableLogin() || includeSsh && it.isExportableSshKey() }.map { row ->
        val name = categoryNames[row.categoryId] ?: row.category.takeUnless { it == "未分类" }
        val folder = folderFor(name)
        val fields = row.customFields.mapNotNull { field ->
            if (field.title != PasswordUrlRules.FIELD && isReservedLoginField(field.title)) return@mapNotNull null
            VaultCustomField(field.id, field.title, field.value,
                isProtected = field.isProtected || field.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD)
        }
        VaultEntry(
            id = Uuid.random().toString(), title = row.title, username = row.username, password = row.password,
            website = row.website, websites = row.websites, notes = row.notes, isFavorite = row.isFavorite,
            categoryId = folder?.id, customFields = fields,
            loginType = row.loginType, sshKeyData = row.sshKeyData,
            authenticatorKey = if (includeOtp) row.authenticatorKey.ifBlank { "" } else "",
            passwordHistory = if (includeHistory) row.passwordHistory.map {
                VaultPasswordHistoryEntry(it.id, it.password, it.lastUsedAtEpochMillis)
            } else emptyList(),
        )
    }
    val other = secureItems.filter(VaultSecureItem::isExportableBitwardenItem).map { item ->
        item.copy(id = Uuid.random().toString(), categoryId = folderFor(categoryNames[item.categoryId])?.id,
            bitwardenCipherId = null, bitwardenFolderId = null, bitwardenRevisionDate = null, attachments = emptyList())
    }
    return PortableVaultData(exportedAtEpochMillis = now, entries = logins, categories = folders.values.toList(), secureItems = other)
}
