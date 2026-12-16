package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Editor state only. Independent accounts remain separate VaultEntry records after saving. */
@OptIn(ExperimentalUuidApi::class)
internal data class IndependentCredentialDraft(
    val id: String = Uuid.random().toString(),
    val originalEntryId: String? = null,
    val draft: PasswordEntryDraft = PasswordEntryDraft(),
    val shortNote: String = "",
    val metadataGroup: ProjectCredentialGroup.Group = ProjectCredentialGroup.Group(),
    val attachmentOwner: String = Uuid.random().toString(),
    val requestedSections: Set<PasswordContentSection> = emptySet(),
    val separatedUsername: String = "",
) {
    override fun toString() = "IndependentCredentialDraft(id=$id, redacted)"
}

internal data class IndependentCredentialSession(
    val common: PasswordEntryDraft,
    val accounts: List<IndependentCredentialDraft>,
    val baseline: List<VaultEntry>,
) {
    fun update(id: String, change: (IndependentCredentialDraft) -> IndependentCredentialDraft) =
        copy(accounts = accounts.map { if (it.id == id) change(it) else it })

    fun add() = copy(accounts = accounts + IndependentCredentialDraft())

    fun remove(id: String): IndependentCredentialSession {
        require(accounts.size > 1 && accounts.single { it.id == id }.originalEntryId == null)
        return copy(accounts = accounts.filterNot { it.id == id })
    }

    fun saveDrafts(): List<Pair<String?, PasswordEntryDraft>> {
        require(accounts.isNotEmpty() && accounts.map { it.id }.distinct().size == accounts.size)
        require(accounts.map { it.attachmentOwner }.distinct().size == accounts.size)
        require(accounts.mapNotNull { it.originalEntryId }.toSet() == baseline.map { it.id }.toSet())
        return accounts.map { account ->
            val own = account.draft.withSeparatedUsername(account.separatedUsername,
                account.draft.customFields.filter { it.isInternalMonicaField() &&
                    it.title !in setOf(VaultCustomField.USERNAME_ALIAS_FIELD_TITLE, VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE) })
            // Ordinary duplicate titles have independent meaning. Never merge them by title.
            require((common.customFields + own.customFields).groupBy { it.id }.values.all { copies -> copies.distinct().size == 1 })
            val ownById = own.customFields.associateBy(VaultCustomField::id)
            require(common.customFields.none { ownById[it.id]?.let { own -> own != it } == true })
            var fields = common.customFields + own.customFields.filterNot { field -> common.customFields.any { it == field } }
            if (account.shortNote.isNotEmpty()) {
                val metadata = ProjectCredentialGroup.rows(listOf(account.metadataGroup.copy(
                    username = own.username, otp = own.authenticatorKey, note = account.shortNote,
                    passwords = listOf(account.metadataGroup.passwords.single().copy(value = own.password)),
                ))).single().metadata
                fields = ProjectCredentialGroup.put(fields, metadata)
            }
            val merged = own.copy(
                title = common.title, website = common.website, websites = common.websites, urlEditor = common.urlEditor,
                category = common.category, categoryId = common.categoryId, isFavorite = common.isFavorite,
                appPackageName = common.appPackageName, appName = common.appName, linkedApps = common.linkedApps,
                customIconType = common.customIconType, customIconValue = common.customIconValue,
                loginType = VaultEntry.LOGIN_TYPE_PASSWORD, customFields = fields,
                attachmentDraftOwnerId = account.attachmentOwner,
            )
            require(merged.canSave && missingRequiredCustomFieldNames(fields).isEmpty())
            account.originalEntryId to merged
        }
    }

    override fun toString() = "IndependentCredentialSession(accounts=${accounts.size}, redacted)"

    companion object {
        fun start(draft: PasswordEntryDraft, baseline: List<VaultEntry>, shortNote: String, attachmentOwner: String): IndependentCredentialSession {
            require(baseline.size <= 1 && draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD)
            require(baseline.all { it.resolveOwnership() == VaultPasswordOwnership.MonicaLocal })
            require(draft.customFields.none { it.title == ProjectCredentialGroup.FIELD })
            // Existing ordinary fields are the explicit common-fields area in the Android editor.
            // Opaque envelopes, content order/blocks and provider metadata stay with account zero.
            val commonFields = editablePasswordCustomFields(draft.customFields)
                .filterNot { it.title.startsWith("__") || it.title.startsWith("monica.") }
            val first = IndependentCredentialDraft(originalEntryId = baseline.singleOrNull()?.id,
                draft = draft.copy(customFields = draft.customFields.filterNot { it in commonFields }),
                shortNote = shortNote, attachmentOwner = attachmentOwner,
                separatedUsername = draft.customFields.firstOrNull { it.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE }?.value.orEmpty())
            return IndependentCredentialSession(draft.copy(customFields = commonFields), listOf(first), baseline).add()
        }
    }
}
