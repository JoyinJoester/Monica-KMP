package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_ATTACHMENTS
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_FAVORITE
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_LOCAL_ONLY
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_MANUAL_STACK_ONLY
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_NEVER_STACK
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_NOTE
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_NOTES
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_PASSKEY
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_TWO_FA
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_UNCATEGORIZED
import com.monicapass.kmp.domain.UiCustomizationPreferences.Companion.QUICK_FILTER_UNSTACKED

/** Metadata only. Neither a filter nor a folder choice holds credentials or provider callbacks. */
data class PasswordFolderFilter(val sourceKey: String, val id: String, val name: String, val ids: Set<String>)

data class PasswordFilterOptions(val quick: Set<String> = emptySet(), val types: Set<String> = emptySet()) {
    fun matches(facts: PasswordFilterFacts): Boolean =
        (types.isEmpty() || facts.type in types) && quick.all { filter ->
            when (filter) {
                QUICK_FILTER_FAVORITE -> facts.favorite
                QUICK_FILTER_TWO_FA -> facts.twoFa
                QUICK_FILTER_NOTES -> facts.notes
                QUICK_FILTER_UNCATEGORIZED -> facts.uncategorized
                QUICK_FILTER_LOCAL_ONLY -> facts.local
                QUICK_FILTER_MANUAL_STACK_ONLY -> facts.manualStack
                QUICK_FILTER_NEVER_STACK -> facts.neverStack
                QUICK_FILTER_UNSTACKED -> facts.unstacked
                QUICK_FILTER_PASSKEY -> facts.passkey
                QUICK_FILTER_NOTE -> facts.boundNote
                QUICK_FILTER_ATTACHMENTS -> facts.attachments
                else -> false
            }
        }

    companion object {
        val QUICK_FILTERS = listOf(QUICK_FILTER_FAVORITE, QUICK_FILTER_TWO_FA, QUICK_FILTER_NOTES,
            QUICK_FILTER_UNCATEGORIZED, QUICK_FILTER_LOCAL_ONLY, QUICK_FILTER_MANUAL_STACK_ONLY,
            QUICK_FILTER_NEVER_STACK, QUICK_FILTER_UNSTACKED, QUICK_FILTER_PASSKEY, QUICK_FILTER_NOTE,
            QUICK_FILTER_ATTACHMENTS)
        val TYPES = listOf(VaultEntry.LOGIN_TYPE_PASSWORD, VaultEntry.LOGIN_TYPE_SSO, VaultEntry.LOGIN_TYPE_WIFI,
            VaultEntry.LOGIN_TYPE_SSH_KEY, VaultEntry.LOGIN_TYPE_BARCODE)
        val MODULES = listOf("databases", "folders", "quick")
    }
}

data class PasswordFilterFacts(
    val favorite: Boolean = false, val twoFa: Boolean = false, val notes: Boolean = false,
    val uncategorized: Boolean = false, val local: Boolean = false, val manualStack: Boolean = false,
    val neverStack: Boolean = false, val unstacked: Boolean = true, val passkey: Boolean = false,
    val boundNote: Boolean = false, val attachments: Boolean = false,
    val type: String = VaultEntry.LOGIN_TYPE_PASSWORD,
)

internal fun VaultSecureItem.activeAuthenticatorPasswordId(): String? =
    if (isDeleted || isArchived || itemType != VaultSecureItemType.AUTHENTICATOR) null
    else authenticator?.boundPasswordId?.takeIf(String::isNotBlank)

internal fun VaultEntry.filterFacts(
    passkeyIds: Set<String>, unstackedIds: Set<String>, authenticatorIds: Set<String> = emptySet(),
) = PasswordFilterFacts(
    favorite = isFavorite, twoFa = hasAuthenticator || authenticatorKey.isNotBlank() || id in authenticatorIds, notes = notes.isNotBlank(),
    uncategorized = categoryId == null && category in setOf("", "未分类"),
    local = resolveOwnership() is VaultPasswordOwnership.MonicaLocal,
    manualStack = customFields.any { it.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE && it.value.isNotBlank() },
    neverStack = customFields.any { it.title == VaultCustomField.NO_STACK_FIELD_TITLE && it.value != "0" },
    unstacked = id in unstackedIds, passkey = id in passkeyIds || passkeyBindings.isNotBlank(),
    boundNote = !boundNoteId.isNullOrBlank() || legacyBoundNoteId != null,
    attachments = attachments.any { !it.isDeleted }, type = loginType,
)
