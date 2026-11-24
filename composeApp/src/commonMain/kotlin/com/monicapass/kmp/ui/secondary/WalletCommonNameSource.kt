package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.password.EmbeddedWalletContent
import com.monicapass.kmp.ui.password.EntryContentFields
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement

private val commonNameJson = Json { ignoreUnknownKeys = true }

/** Only explicit name fields in the already unlocked local snapshot. Never opens a provider. */
internal fun collectWalletCommonNames(
    entries: List<VaultEntry>, items: List<VaultSecureItem>,
    templates: List<VaultCommonAccountTemplate>, localizedNameType: String,
): CommonNameSuggestions {
    val names = buildList {
        templates.filter { isCommonNameTemplate(it.type, localizedNameType) }.forEach { add(it.content) }
        entries.filter { !it.isDeleted && !it.isArchived && it.keepassDatabaseId == null &&
            it.bitwardenVaultId == null && it.mdbxDatabaseId == null }.forEach { entry ->
            entry.creditCardHolder.readableScalarName()?.let(::add)
            entry.customFields.forEach { field ->
                when (field.title) {
                    EntryContentFields.key("CONTACT", "fullName"), EntryContentFields.key("ADDRESS", "fullName") -> field.value.readableScalarName()?.let(::add)
                    EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.BANK_CARD),
                    EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.DOCUMENT),
                    EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.ADDRESS) -> {
                        val snapshot = (EmbeddedWalletContent.read(field.value) as? EmbeddedWalletContent.ReadResult.Available)?.snapshot
                        if (snapshot != null && field.title == EmbeddedWalletContent.fieldName(snapshot.kind)) {
                            runCatching {
                                when (snapshot.kind) {
                                    EmbeddedWalletContent.Kind.BANK_CARD -> commonNameJson.decodeFromJsonElement<VaultBankCardData>(snapshot.itemData).cardholderName
                                    EmbeddedWalletContent.Kind.DOCUMENT -> commonNameJson.decodeFromJsonElement<VaultDocumentData>(snapshot.itemData).suggestedFullName()
                                    EmbeddedWalletContent.Kind.ADDRESS -> commonNameJson.decodeFromJsonElement<VaultBillingAddressData>(snapshot.itemData).fullName
                                    EmbeddedWalletContent.Kind.NOTE -> null
                                }
                            }.getOrNull()?.let(::add)
                        }
                    }
                }
            }
        }
        items.filter { !it.isDeleted && it.keepassDatabaseId == null && it.bitwardenVaultId == null && it.mdbxDatabaseId == null }
            .forEach { item -> when (item.itemType) {
                VaultSecureItemType.BANK_CARD -> item.bankCard?.cardholderName?.let(::add)
                VaultSecureItemType.DOCUMENT -> item.document?.suggestedFullName()?.let(::add)
                VaultSecureItemType.BILLING_ADDRESS -> item.billingAddress?.fullName?.let(::add)
                else -> Unit
            } }
    }
    return CommonNameSuggestions(names, templates, localizedNameType)
}

private fun VaultDocumentData.suggestedFullName(): String = fullName.ifBlank {
    listOf(firstName, middleName, lastName).filter(String::isNotBlank).joinToString(" ")
}

/** Imported legacy scalar ciphertext cannot be decrypted with the portable vault key. */
private fun String.readableScalarName(): String? = takeUnless {
    val trimmed = trim()
    trimmed.startsWith("MDK|") || trimmed.startsWith("V2|") || trimmed.startsWith("C2|")
}

@Composable
internal fun rememberWalletCommonNames(state: VaultAppState, active: Boolean, localizedNameType: String): CommonNameSuggestions {
    val entries = state.entries
    val items = state.secureItems
    val templates = state.commonAccountTemplates
    val unlocked = state.isUnlocked
    var suggestions by remember(entries, items, templates, active, unlocked, localizedNameType) {
        mutableStateOf(CommonNameSuggestions.Empty)
    }
    LaunchedEffect(entries, items, templates, active, unlocked, localizedNameType) {
        if (active && unlocked) suggestions = withContext(Dispatchers.Default) {
            collectWalletCommonNames(entries, items, templates, localizedNameType)
        }
    }
    return if (active && unlocked) suggestions else CommonNameSuggestions.Empty
}
