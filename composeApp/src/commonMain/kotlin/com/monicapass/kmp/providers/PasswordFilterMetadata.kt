package com.monicapass.kmp.providers

import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.PasswordFilterFacts

internal fun hasPasswordFavoriteFlag(value: (String) -> String?): Boolean {
    fun enabled(flag: String?) = flag == "true" || flag == "1"
    return enabled(value("MonicaIsFavorite")) || enabled(value("isFavorite")) || enabled(value("is_favorite"))
}

/** Called within a revocable read; only booleans and the credential kind escape the operation. */
internal fun passwordFilterFacts(fields: Map<String, String>, attachments: Boolean, uncategorized: Boolean,
    favorite: Boolean): PasswordFilterFacts {
    fun present(vararg keys: String) = keys.any { !fields[it].isNullOrBlank() }
    fun enabled(vararg keys: String) = keys.any { fields[it] in setOf("true", "1") }
    val manual = present(VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE)
    val never = fields[VaultCustomField.NO_STACK_FIELD_TITLE]?.let { it != "0" } == true
    return PasswordFilterFacts(favorite = favorite || hasPasswordFavoriteFlag(fields::get), notes = present("Notes", "notes"),
        twoFa = present("otp", "totp", "TOTP Seed", "TimeOtp-Secret-Base32", "authenticatorKey", "authenticator_key", "MonicaTotpData") ||
            enabled("hasAuthenticator", "has_authenticator"),
        uncategorized = uncategorized, manualStack = manual, neverStack = never,
        unstacked = !manual || never, passkey = present("passkeyBindings", "passkey_bindings", "KPEX_PASSKEY_CREDENTIAL_ID", "MonicaPasskeyCredentialId", "MonicaPasskeyBindings"),
        boundNote = present("boundNoteId", "bound_note_id", "bound_note_entry_id", "boundNoteEntryId", "MonicaBoundNoteId", "MonicaBoundNoteUuid"),
        attachments = attachments, type = (fields["loginType"] ?: fields["login_type"] ?: fields["MonicaLoginType"] ?: VaultEntry.LOGIN_TYPE_PASSWORD)
            .takeIf { it in com.monicapass.kmp.presentation.PasswordFilterOptions.TYPES } ?: VaultEntry.LOGIN_TYPE_PASSWORD)
}
