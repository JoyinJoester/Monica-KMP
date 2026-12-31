package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PasswordUrlEditor
import com.monicapass.kmp.domain.PasswordUrlRules
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.localPasswordProjectIdentity
import com.monicapass.kmp.domain.completeEmbeddedWalletAttachments
import com.monicapass.kmp.platform.keys.PasswordTemplateCodec
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Matches Android PasswordProjectIdentity: a visual stack never establishes project membership. */
internal fun VaultEntry.passwordProjectKey(): String = localPasswordProjectIdentity()

/** A manual visual group selects only its displayed projects, including their live credential rows. */
internal fun togglePasswordGroupSelection(selected: Set<String>, visible: List<VaultEntry>, all: List<VaultEntry>): Set<String> {
    val members = expandPasswordProjectSelection(visible.mapTo(linkedSetOf(), VaultEntry::id), all)
    return if (members.all { it in selected }) selected - members else selected + members
}

/** Storage row IDs are opaque; the Android credential envelope requires canonical UUIDs. */
@OptIn(ExperimentalUuidApi::class)
internal fun passwordEditorProjectId(entry: VaultEntry?): String = listOfNotNull(
    entry?.passwordGroupId,
    entry?.replicaGroupId,
    entry?.let { ProjectCredentialGroup.read(it.customFields)?.projectId },
).firstOrNull { candidate -> runCatching { Uuid.parse(candidate).toString() == candidate }.getOrDefault(false) }
    ?: Uuid.random().toString()

internal fun passwordProjectEntries(entry: VaultEntry, entries: List<VaultEntry>): List<VaultEntry> {
    val key = entry.passwordProjectKey()
    return entries.filter { !it.isDeleted && it.passwordProjectKey() == key }.ifEmpty { listOf(entry) }
}

/** Navigation remains the clicked row. Shared content is a separately verified project capability. */
internal data class PasswordDetailScope(
    val navigationEntry: VaultEntry,
    val contentOwner: VaultEntry,
    val projectEntries: List<VaultEntry>,
    val ownerResolved: Boolean,
) {
    fun matches(entries: List<VaultEntry>): Boolean =
        entries.singleOrNull { it.id == navigationEntry.id && !it.isDeleted } == navigationEntry &&
            entries.filter { !it.isDeleted && it.passwordProjectKey() == navigationEntry.passwordProjectKey() }
                .sortedBy { it.id } == projectEntries
}

internal fun resolvePasswordDetailScope(selected: VaultEntry, entries: List<VaultEntry>): PasswordDetailScope {
    val members = passwordProjectEntries(selected, entries).sortedBy { it.id }
    fun unresolved() = PasswordDetailScope(selected, selected, members, ownerResolved = false)
    if (selected.isDeleted || members.singleOrNull { it.id == selected.id } != selected) return unresolved()
    if (members.any { it.resolveOwnership() is com.monicapass.kmp.domain.VaultPasswordOwnership.Conflict }) return unresolved()
    val fieldsPresent = members.any { row -> row.customFields.any { it.title == ProjectCredentialGroup.FIELD } }
    if (!fieldsPresent) return PasswordDetailScope(selected, selected, members, ownerResolved = members.size == 1)
    val metadata = members.map { row -> row to (ProjectCredentialGroup.read(row.customFields) ?: return unresolved()) }
    if (metadata.any { (row, meta) -> meta.projectId != null &&
            meta.projectId != (row.passwordGroupId?.takeIf(String::isNotBlank) ?: row.replicaGroupId) }) return unresolved()
    if (runCatching { ProjectCredentialGroup.restoreForEditing(members, members.associate { it.id to it.customFields }) }.isFailure) return unresolved()
    val groups = metadata.groupBy { it.second.groupId }.values
    if (groups.any { group -> group.map { it.second.primary }.distinct().size != 1 ||
            group.map { it.second.groupOrder }.distinct().size != 1 ||
            group.map { it.second.passwordOrder }.distinct().size != group.size }) return unresolved()
    val primary = groups.singleOrNull { it.first().second.primary } ?: return unresolved()
    if (groups.map { it.first().second.groupOrder }.distinct().size != groups.size) return unresolved()
    if (primary.any { it.second.groupOrder != 0 } || groups.filterNot { it === primary }.any { it.first().second.groupOrder == 0 }) return unresolved()
    val owner = primary.minBy { it.second.passwordOrder }.first
    return PasswordDetailScope(selected, owner, members, ownerResolved = true)
}

internal fun expandPasswordProjectSelection(ids: Set<String>, entries: List<VaultEntry>): Set<String> {
    val projects = entries.filter { !it.isDeleted && it.id in ids }.mapTo(hashSetOf()) { it.passwordProjectKey() }
    return entries.filter { !it.isDeleted && it.passwordProjectKey() in projects }.mapTo(linkedSetOf(), VaultEntry::id)
}

internal fun togglePasswordProjectSelection(ids: Set<String>, id: String, entries: List<VaultEntry>): Set<String> {
    val project = expandPasswordProjectSelection(setOf(id), entries)
    return if (project.all { it in ids }) ids - project else ids + project
}

internal fun passwordProjectSelectionCount(ids: Set<String>, entries: List<VaultEntry>): Int =
    entries.filter { it.id in ids }.map { it.passwordProjectKey() }.distinct().size

internal fun VaultCustomField.isPasswordContentMetadata(): Boolean =
    title == ProjectCredentialGroup.FIELD || title == EntryContentFields.ORDER ||
        title.startsWith("monica.content.") || PasswordTemplateCodec.owns(title)

// Android compatibility metadata is hidden only at display time. Keep the original fields on save.
internal fun VaultCustomField.isLegacyPasswordMetadata(): Boolean = when (title) {
    "MonicaId", "MonicaLocalId" -> value.toLongOrNull()?.let { it >= 0 } == true
    "LoginType", "MonicaLoginType" -> value == VaultEntry.LOGIN_TYPE_PASSWORD || value == VaultEntry.LOGIN_TYPE_SSO
    else -> false
}

internal fun passwordContactValues(raw: String): List<String> =
    raw.split('|').map(String::trim).filter(String::isNotEmpty)

internal fun formatPasswordPhone(value: String): String {
    val digits = value.replace(" ", "").replace("-", "")
    if (digits.length != 11 || !digits.startsWith('1') || !digits.all(Char::isDigit)) return value
    return digits.take(3) + " " + digits.substring(3, 7) + " " + digits.takeLast(4)
}

internal fun editablePasswordCustomFields(fields: List<VaultCustomField>): List<VaultCustomField> =
    fields.filterNot { it.isInternalMonicaField() || it.isPasswordContentMetadata() }

internal fun replaceEditablePasswordCustomFields(
    original: List<VaultCustomField>, edited: List<VaultCustomField>,
): List<VaultCustomField> = original.filter { it.isInternalMonicaField() || it.isPasswordContentMetadata() } +
    edited.filterNot { it.isInternalMonicaField() || it.isPasswordContentMetadata() }

/** Every original row is retained until the caller confirms a removal and submits all rows once. */
internal data class PasswordProjectSave(
    val drafts: List<Pair<String?, PasswordEntryDraft>>,
    val removedEntryIds: Set<String>,
)

internal fun buildPasswordProjectSave(
    commonDraft: PasswordEntryDraft,
    groups: List<ProjectCredentialGroup.Group>,
    originalEntries: List<VaultEntry>,
    projectId: String,
    editedEntryId: String? = originalEntries.firstOrNull()?.id,
    preservePrivateRows: Boolean = false,
): PasswordProjectSave {
    val originals = originalEntries.associateBy(VaultEntry::id)
    val primaryOriginal = originals[editedEntryId]
    val rows = ProjectCredentialGroup.rows(groups)
    val retainedIds = rows.mapNotNull { it.password.originalEntryId }.toSet()
    require(retainedIds.all { it in originals }) { "Unknown original credential row" }
    require(rows.mapNotNull { it.password.originalEntryId }.distinct().size == rows.count { it.password.originalEntryId != null })
    val drafts = rows.map { row ->
        val original = row.password.originalEntryId?.let(originals::get)
        // The verified content-owner editor never spreads the primary's sections or new
        // ordinary attachments to existing sibling rows. Their private fields stay intact.
        if (preservePrivateRows && row !== rows.first()) {
            val fields = ProjectCredentialGroup.put(original?.customFields.orEmpty(), row.metadata.forProject(projectId))
            return@map row.password.originalEntryId to (original?.let(PasswordEntryDraft::fromEntry) ?: commonDraft).copy(
                title = commonDraft.title, category = commonDraft.category, categoryId = commonDraft.categoryId, isFavorite = commonDraft.isFavorite,
                username = row.username, password = row.password.value, authenticatorKey = row.otp,
                passwordGroupId = projectId, customFields = fields, attachments = original?.attachments.orEmpty(),
            )
        }
        if (preservePrivateRows && original != null && original.id != editedEntryId) {
            // Promoting another row is safe only when its private flat sections do not
            // compete for the same slots. Never overwrite those sections to move ownership.
            require(preserveSiblingCredentialContent(commonDraft, primaryOriginal, original) == commonDraft) {
                "The new primary account has private content; retain the existing primary account"
            }
        }
        // The shared project sections follow the primary edited draft. Unknown row-local metadata
        // and fields remain on that row; no raw chunk or unknown field is flattened or discarded.
        val commonFields = commonDraft.customFields.filterNot { it.title == ProjectCredentialGroup.FIELD }
        val commonIds = commonFields.mapTo(hashSetOf(), VaultCustomField::id)
        val primaryFields = primaryOriginal?.customFields.orEmpty().associateBy(VaultCustomField::id)
        val commonById = commonFields.associateBy(VaultCustomField::id)
        original?.takeUnless { it.id == editedEntryId }?.customFields.orEmpty().filter {
            it.id in commonIds && it.title != ProjectCredentialGroup.FIELD && it.title != EntryContentFields.ORDER
        }.forEach { siblingField ->
            // A matching id alone proves no shared meaning. Only an identical loaded primary
            // field may follow a project edit; otherwise retain both rows by rejecting the save.
            require(primaryFields[siblingField.id] == siblingField || commonById[siblingField.id] == siblingField) {
                "Conflicting same-id credential fields must be preserved"
            }
        }
        val rowOnlyFields = original?.takeUnless { it.id == editedEntryId }?.customFields.orEmpty().filter {
            it.id !in commonIds && it.title != ProjectCredentialGroup.FIELD &&
                it.title != EntryContentFields.ORDER
        }
        // The same encoded block header/chunk on different rows must agree before sharing it.
        rowOnlyFields.filter(VaultCustomField::isPasswordContentMetadata).forEach { field ->
            require(commonFields.none { it.title == field.title && it.value != field.value }) {
                "Conflicting project content must be retained without replacement"
            }
        }
        val fields = ProjectCredentialGroup.put(
            EntryContentFields.withOrder(
                commonFields + rowOnlyFields.filterNot { field ->
                    field.isPasswordContentMetadata() && commonFields.any { it.title == field.title && it.value == field.value }
                },
                EntryContentFields.order(commonFields) + EntryContentFields.order(original?.takeUnless { it.id == editedEntryId }?.customFields.orEmpty()),
            ) + original?.customFields.orEmpty().filter { it.title == ProjectCredentialGroup.FIELD },
            row.metadata.forProject(projectId),
        )
        val rowDraft = if (original == null || original.id == editedEntryId) commonDraft
            else preserveSiblingCredentialContent(commonDraft, primaryOriginal, original)
        val rowAttachments = if (original == null || original.id == editedEntryId) commonDraft.attachments
            else if (preservePrivateRows) (original.attachments + commonDraft.attachments).groupBy { it.id }.map { (_, copies) ->
                require(copies.distinct().size == 1) { "Conflicting attachment identities must be preserved" }
                copies.first()
            }
            else (original.attachments + commonDraft.attachments.filter { edited ->
                originals[editedEntryId]?.attachments.orEmpty().none { it.id == edited.id }
            }).distinctBy { it.id }
        row.password.originalEntryId to rowDraft.copy(
            username = row.username, password = row.password.value, authenticatorKey = row.otp,
            passwordGroupId = projectId, customFields = fields,
            attachments = completeEmbeddedWalletAttachments(fields, rowAttachments, commonDraft.attachments,
                original?.takeIf { it.attachments == rowAttachments }?.customFields.orEmpty()),
        )
    }
    return PasswordProjectSave(drafts, originals.keys - retainedIds)
}

/** Project identity, title/category/favorite can be common; credential-local content is not inferred.
 * A sibling's differing loaded content remains on that sibling, including its separate long note. */
private fun preserveSiblingCredentialContent(
    edited: PasswordEntryDraft, primary: VaultEntry?, sibling: VaultEntry,
): PasswordEntryDraft = edited.copy(
    urlEditor = if (primary != null && sibling.allWebsites == primary.allWebsites &&
        sibling.customFields.filter { it.title == PasswordUrlRules.FIELD } == primary.customFields.filter { it.title == PasswordUrlRules.FIELD })
        edited.urlEditor else PasswordUrlEditor.load(sibling),
    website = if (primary != null && sibling.website == primary.website) edited.website else sibling.website,
    websites = if (primary != null && sibling.websites == primary.websites) edited.websites else sibling.websites,
    notes = if (primary != null && sibling.notes == primary.notes) edited.notes else sibling.notes,
    loginType = if (primary != null && sibling.loginType == primary.loginType) edited.loginType else sibling.loginType,
    ssoProvider = if (primary != null && sibling.ssoProvider == primary.ssoProvider) edited.ssoProvider else sibling.ssoProvider,
    appPackageName = if (primary != null && sibling.appPackageName == primary.appPackageName) edited.appPackageName else sibling.appPackageName,
    appName = if (primary != null && sibling.appName == primary.appName) edited.appName else sibling.appName,
    email = if (primary != null && sibling.email == primary.email) edited.email else sibling.email,
    phone = if (primary != null && sibling.phone == primary.phone) edited.phone else sibling.phone,
    addressLine = if (primary != null && sibling.addressLine == primary.addressLine) edited.addressLine else sibling.addressLine,
    city = if (primary != null && sibling.city == primary.city) edited.city else sibling.city,
    state = if (primary != null && sibling.state == primary.state) edited.state else sibling.state,
    zipCode = if (primary != null && sibling.zipCode == primary.zipCode) edited.zipCode else sibling.zipCode,
    country = if (primary != null && sibling.country == primary.country) edited.country else sibling.country,
    creditCardNumber = if (primary != null && sibling.creditCardNumber == primary.creditCardNumber) edited.creditCardNumber else sibling.creditCardNumber,
    creditCardHolder = if (primary != null && sibling.creditCardHolder == primary.creditCardHolder) edited.creditCardHolder else sibling.creditCardHolder,
    creditCardExpiry = if (primary != null && sibling.creditCardExpiry == primary.creditCardExpiry) edited.creditCardExpiry else sibling.creditCardExpiry,
    creditCardCVV = if (primary != null && sibling.creditCardCVV == primary.creditCardCVV) edited.creditCardCVV else sibling.creditCardCVV,
    wifiMetadata = if (primary != null && sibling.wifiMetadata == primary.wifiMetadata) edited.wifiMetadata else sibling.wifiMetadata,
    barcodePayload = if (primary != null && sibling.barcodePayload == primary.barcodePayload) edited.barcodePayload else sibling.barcodePayload,
    sshKeyData = if (primary != null && sibling.sshKeyData == primary.sshKeyData) edited.sshKeyData else sibling.sshKeyData,
    customIconType = if (primary != null && sibling.customIconType == primary.customIconType) edited.customIconType else sibling.customIconType,
    customIconValue = if (primary != null && sibling.customIconValue == primary.customIconValue) edited.customIconValue else sibling.customIconValue,
    linkedApps = if (primary != null && sibling.linkedApps == primary.linkedApps) edited.linkedApps else sibling.linkedApps,
    boundNoteId = if (primary != null && sibling.boundNoteId == primary.boundNoteId) edited.boundNoteId else sibling.boundNoteId,
    ssoRefEntryId = if (primary != null && sibling.ssoRefEntryId == primary.ssoRefEntryId) edited.ssoRefEntryId else sibling.ssoRefEntryId,
)
