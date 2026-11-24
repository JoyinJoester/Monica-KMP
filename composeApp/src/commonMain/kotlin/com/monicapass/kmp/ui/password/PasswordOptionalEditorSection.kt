package com.monicapass.kmp.ui.password

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.domain.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordOptionalEditorSection(
    section: PasswordContentSection, draft: PasswordEntryDraft, onChange: (PasswordEntryDraft) -> Unit,
    availableNotes: List<VaultSecureItem>, createId: () -> String, addingAttachment: Boolean,
    onAddAttachment: () -> Unit, onLoadAttachmentPreview: suspend (String) -> ByteArray?,
) {
    when (section) {
        PasswordContentSection.NOTES -> {
            PasswordCredentialField(draft.notes, { onChange(draft.copy(notes = it)) }, stringResource(Res.string.notes),
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).testTag("password_content_notes"),
                icon = MonicaIcons.Action.edit, shape = RoundedCornerShape(24.dp), minLines = 5, maxLines = 12)
            PasswordEmbeddedWalletSection(draft, EmbeddedWalletContent.Kind.NOTE, onChange)
        }
        PasswordContentSection.CONTACT -> PersonalEditorSection(draft, onChange, true, false)
        PasswordContentSection.ADDRESS -> PasswordEmbeddedWalletSection(draft, EmbeddedWalletContent.Kind.ADDRESS, onChange)
        PasswordContentSection.PAYMENT -> PasswordEmbeddedWalletSection(draft, EmbeddedWalletContent.Kind.BANK_CARD, onChange)
        PasswordContentSection.DOCUMENT -> PasswordEmbeddedWalletSection(draft, EmbeddedWalletContent.Kind.DOCUMENT, onChange)
        PasswordContentSection.AUTHENTICATOR -> PasswordCredentialField(draft.authenticatorKey, { onChange(draft.copy(authenticatorKey = it)) }, stringResource(Res.string.authenticator_key_optional))
        PasswordContentSection.CUSTOM_FIELDS -> CustomFieldsEditorSection(editablePasswordCustomFields(draft.customFields),
            { onChange(draft.copy(customFields = replaceEditablePasswordCustomFields(draft.customFields, it))) },
            { onChange(draft.copy(customFields = draft.customFields + VaultCustomField(createId(), "", "", sortOrder = draft.customFields.size))) })
        PasswordContentSection.BOUND_NOTE -> PasswordBoundNoteSection(draft.boundNoteId, availableNotes, onOpen = null, onBind = { onChange(draft.copy(boundNoteId = it)) })
        PasswordContentSection.ATTACHMENTS -> PasswordAttachmentEditor(draft.attachments, addingAttachment, onAddAttachment,
            { id -> onChange(draft.copy(attachments = draft.attachments.filterNot { it.id == id })) }, onLoadAttachmentPreview)
    }
}

internal fun passwordSectionSummary(section: PasswordContentSection, draft: PasswordEntryDraft): String = when (section) {
    PasswordContentSection.NOTES -> maskPasswordNotePreview(draft.notes)
    PasswordContentSection.CONTACT -> listOf(draft.email, draft.phone).filter(String::isNotBlank).joinToString(" · ")
    PasswordContentSection.ADDRESS -> listOf(draft.city, draft.country).filter(String::isNotBlank).joinToString(" · ")
    PasswordContentSection.PAYMENT -> draft.creditCardNumber.takeIf(String::isNotBlank)?.let { "•••• ${it.takeLast(4)}" }.orEmpty()
    PasswordContentSection.CUSTOM_FIELDS -> editablePasswordCustomFields(draft.customFields).joinToString(" · ") { it.title }
    PasswordContentSection.ATTACHMENTS -> draft.attachments.filterNot(VaultAttachment::isDeleted).joinToString(" · ") { it.fileName }
    PasswordContentSection.AUTHENTICATOR -> if (draft.authenticatorKey.isBlank()) "" else "••••••"
    PasswordContentSection.BOUND_NOTE, PasswordContentSection.DOCUMENT -> ""
}

internal fun removePasswordContentSection(draft: PasswordEntryDraft, section: PasswordContentSection): PasswordEntryDraft {
    val updated = when (section) {
        PasswordContentSection.NOTES -> draft.copy(notes = "")
        PasswordContentSection.AUTHENTICATOR -> draft.copy(authenticatorKey = "")
        PasswordContentSection.CONTACT -> draft.copy(email = "", phone = "")
        PasswordContentSection.ADDRESS -> draft.copy(addressLine = "", city = "", state = "", zipCode = "", country = "")
        PasswordContentSection.PAYMENT -> draft.copy(creditCardNumber = "", creditCardHolder = "", creditCardExpiry = "", creditCardCVV = "")
        PasswordContentSection.CUSTOM_FIELDS -> draft.copy(customFields = replaceEditablePasswordCustomFields(draft.customFields, emptyList()))
        PasswordContentSection.ATTACHMENTS -> draft.copy(attachments = emptyList())
        PasswordContentSection.BOUND_NOTE -> draft.copy(boundNoteId = null)
        PasswordContentSection.DOCUMENT -> draft
    }
    return updated.copy(customFields = updated.customFields.filterNot { field ->
        embeddedPasswordKind(section)?.let { field.title == EmbeddedWalletContent.fieldName(it) } == true &&
            EmbeddedWalletContent.read(field.value) is EmbeddedWalletContent.ReadResult.Available
    }.map { field ->
        if (field.title == EntryContentFields.ORDER) field.copy(value = field.value.split(',').filterNot { it == section.name }.joinToString(",")) else field
    })
}
