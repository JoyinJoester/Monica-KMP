package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.monicapass.kmp.domain.*

/** In-memory editing values only. A host decides whether, when and where to persist them. */
internal class NoteEditorDraftState(
    val base: VaultSecureItem,
    initial: VaultSecureItem = base,
    selectionStart: Int = initial.note?.content?.length ?: 0,
    selectionEnd: Int = selectionStart,
    private val forceMarkdown: Boolean = false,
) {
    private var initialNote = requireNotNull(initial.note)
    init { require(base.itemType == VaultSecureItemType.NOTE && initial.itemType == VaultSecureItemType.NOTE) }
    var id by mutableStateOf(initial.id)
    var title by mutableStateOf(initial.title)
    var contentField by mutableStateOf(TextFieldValue(initialNote.content,
        TextRange(selectionStart.coerceIn(0, initialNote.content.length), selectionEnd.coerceIn(0, initialNote.content.length))))
    var tags by mutableStateOf(initialNote.tags.joinToString(", "))
    var isFavorite by mutableStateOf(initial.isFavorite)
    var categoryId by mutableStateOf(initial.categoryId)
    var attachments by mutableStateOf(initial.attachments)
    var customFields by mutableStateOf(initialNote.customFields)
    var previewMode by mutableStateOf(false)
    var fullScreen by mutableStateOf(false)

    fun item(normalized: Boolean = false, baseOverride: VaultSecureItem = base): VaultSecureItem {
        val content = if (normalized) contentField.text.trimEnd() else contentField.text
        return baseOverride.copy(id = id,
            title = if (normalized) resolveNoteTitle(title, content) else title,
            note = initialNote.copy(content = content,
                tags = tags.split(',', '\n').map(String::trim).filter(String::isNotBlank).distinct(),
                isMarkdown = forceMarkdown || initialNote.isMarkdown, customFields = customFields),
            attachments = attachments, isFavorite = isFavorite, categoryId = categoryId)
    }

    fun restore(item: VaultSecureItem, selectionStart: Int, selectionEnd: Int) {
        require(item.itemType == VaultSecureItemType.NOTE)
        initialNote = requireNotNull(item.note)
        id = item.id
        title = item.title
        contentField = TextFieldValue(initialNote.content, TextRange(
            selectionStart.coerceIn(0, initialNote.content.length), selectionEnd.coerceIn(0, initialNote.content.length)))
        tags = initialNote.tags.joinToString(", ")
        customFields = initialNote.customFields
        attachments = item.attachments
        categoryId = item.categoryId
        isFavorite = item.isFavorite
    }
}
