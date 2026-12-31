package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopMasterDetail

@Composable
fun NoteVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    val savedList = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if (com.monicapass.kmp.ui.desktop.isDesktopUi) {
        DesktopNoteActivationSurface(state, modifier) {
        if (state.isSecondaryEditorOpen || state.secondaryDetailItemId != null) {
            DesktopNoteWorkspace(state, Modifier)
        } else {
            savedList.SaveableStateProvider("note-list") { MigratedNoteList(state, Modifier) }
        }
        }
        return
    }
    val route = when { state.isSecondaryEditorOpen -> "edit:${state.secondaryEditorItemId}"; state.secondaryDetailItemId != null -> "detail:${state.secondaryDetailItemId}"; else -> "list" }
    val animatedModifier = modifier.then(com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion(route))
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.NOTE }
    }
    if (state.isSecondaryEditorOpen) {
        // Saving a new note in fullscreen keeps the same creation session and title.
        val startedWithExistingNote = remember { state.secondaryEditorItemId != null }
        key(state.secondaryEditorItemId) {
        NoteEditor(
            item = editorItem, state = state, createId = state::createItemId,
            startedWithExistingNote = startedWithExistingNote,
            onBack = state::closeSecondaryEditor,
            onSave = { state.saveSecureItem(it) },
            onSaveAndStay = { state.saveSecureItem(it, closeEditorAfterSave = false) },
            modifier = animatedModifier,
        )
        }
        return
    }
    val detailItem = state.secondaryDetailItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && !it.isDeleted && it.itemType == VaultSecureItemType.NOTE }
    }
    val detail: (@Composable (Modifier) -> Unit)? = if (detailItem != null) { contentModifier ->
        NoteDetailPage(detailItem, state, state::closeSecondaryDetail,
            onEdit = { state.openSecondaryEditor(detailItem.id) }, modifier = contentModifier)
    } else null
    DesktopMasterDetail(animatedModifier,
        list = { contentModifier -> savedList.SaveableStateProvider("note-list") { MigratedNoteList(state, contentModifier) } },
        detail = detail)
}

@Composable
private fun NoteDetailPage(item: VaultSecureItem, state: VaultAppState, onBack: () -> Unit,
    onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val note = item.note ?: return
    val access = remember(item, state) { state.createSecureItemAttachmentDetailAccess(item) }
    DisposableEffect(access) { onDispose { access.close() } }
    NoteDetailContent(item = item, unlocked = state.isUnlocked,
        readAttachment = access::read,
        onExportAttachment = { id -> state.exportSecureItemImage(item.id, id) },
        onBack = onBack, onEdit = onEdit, modifier = modifier, searchQuery = state.searchQuery,
        onSend = if (state.canStartNoteSend && !state.editorSaveBusy) ({ state.startNoteSend(item) }) else null,
        attachmentIsCurrent = { access.isCurrent }, onSaveAttachment = access::export, attachmentOwnerKey = access,
        onTaskToggle = { lineIndex, checked ->
            val updated = toggleNoteTaskLine(note.content, lineIndex, checked)
            if (updated != null && updated != note.content) {
                state.saveSecureItem(item.copy(note = note.copy(content = updated)), closeEditorAfterSave = false)
            }
        })
}
