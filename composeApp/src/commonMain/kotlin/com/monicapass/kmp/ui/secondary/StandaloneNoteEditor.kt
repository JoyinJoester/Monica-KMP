package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Standalone notes alone restore, checkpoint and consume persistent note drafts. */
@Composable
internal fun NoteEditor(item: VaultSecureItem?, startedWithExistingNote: Boolean, state: VaultAppState,
    createId: () -> String, onBack: () -> Unit, onSave: (VaultSecureItem) -> Unit,
    onSaveAndStay: (VaultSecureItem) -> Unit, modifier: Modifier = Modifier,
    saveInPlace: ((VaultSecureItem, (Boolean) -> Unit) -> Unit)? = null,
    closeRequested: Boolean = false, onCloseRejected: () -> Unit = {}) {
    val editorBase = rememberDesktopEditorValue("note.editorBase", item?.id) { item }
    val draftKey = item?.id ?: VaultNoteDraft.NEW_NOTE_KEY
    val storedDraft = rememberDesktopEditorValue("note.storedDraft", draftKey) { state.noteDraft(draftKey) }
    val restoredItem = rememberDesktopEditorValue("note.restoredItem", draftKey) { if (item != null) storedDraft?.item ?: item else null }
    val draft = rememberDesktopEditorValue("note.draft", item?.id) {
        val base = editorBase ?: VaultSecureItem(createId(), VaultSecureItemType.NOTE, "", note = VaultNoteData("", isMarkdown = true))
        val initial = restoredItem ?: base
        val contentLength = initial.note!!.content.length
        NoteEditorDraftState(base, initial,
            selectionStart = if (item != null) storedDraft?.selectionStart ?: contentLength else contentLength,
            selectionEnd = if (item != null) storedDraft?.selectionEnd ?: contentLength else contentLength,
            forceMarkdown = true)
    }
    var showRestoreDraft by rememberDesktopEditorValue("note.showRestoreDraft", draftKey) { mutableStateOf(item == null && storedDraft != null) }
    var saveRequested by rememberDesktopEditorValue("note.saveRequested", item?.id) { mutableStateOf<VaultSecureItem?>(null) }
    var leaving by remember(item?.id) { mutableStateOf(false) }
    var savingDraft by remember(item?.id) { mutableStateOf(false) }
    val draftScope = rememberCoroutineScope()
    fun snapshot() = VaultNoteDraft(draftKey, draft.item(), draft.contentField.selection.start, draft.contentField.selection.end)
    val currentDraft = snapshot()
    val emptyBaseline = rememberDesktopEditorValue("note.emptyBaseline", item?.id) { currentDraft.item }
    // Saving in fullscreen updates the baseline without replacing the editor's in-memory input.
    val publishedBaseline = item?.let { published ->
        (editorBase ?: published).copy(title = published.title,
            note = published.note?.copy(tags = published.note.tags.map(String::trim).filter(String::isNotBlank).distinct(), isMarkdown = true),
            attachments = published.attachments, isFavorite = published.isFavorite, categoryId = published.categoryId)
    } ?: emptyBaseline
    val submittedSnapshot = saveRequested == currentDraft.item
    val hasUnsavedChanges = currentDraft.item != publishedBaseline && !submittedSnapshot
    val latestDraft by rememberUpdatedState(currentDraft)
    val latestRestorePrompt by rememberUpdatedState(showRestoreDraft)
    val latestSaveRequested by rememberUpdatedState(saveRequested)
    val latestLeaving by rememberUpdatedState(leaving)
    val latestUnsavedChanges by rememberUpdatedState(hasUnsavedChanges)
    val latestPublishedBaseline by rememberUpdatedState(publishedBaseline)
    val latestPublishedItem by rememberUpdatedState(item)
    SideEffect {
        if (!showRestoreDraft && !leaving) {
            if (hasUnsavedChanges || savingDraft) state.cacheNoteDraft(currentDraft) else state.clearCachedNoteDraft(draftKey)
        }
    }
    LaunchedEffect(hasUnsavedChanges, showRestoreDraft, leaving, submittedSnapshot) {
        if (!showRestoreDraft && !leaving && !submittedSnapshot && !hasUnsavedChanges) {
            state.discardNoteDraftConfirmed(draftKey)
        }
    }
    // A debounce restarts on every keystroke and can leave continuous typing only in memory.
    LaunchedEffect(draftKey, showRestoreDraft, leaving) {
        if (showRestoreDraft || leaving) return@LaunchedEffect
        var checkpoint: VaultNoteDraft? = null
        while (true) {
            delay(2000)
            val value = latestDraft
            if (latestUnsavedChanges && latestSaveRequested != value.item && checkpoint != value) {
                if (state.saveNoteDraftConfirmed(value)) checkpoint = value
            }
        }
    }
    val desktopWorkspace = LocalDesktopWorkspace.current
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (desktopWorkspace != null && !focused && !latestRestorePrompt && !latestLeaving && latestUnsavedChanges &&
            latestSaveRequested != latestDraft.item) state.saveNoteDraftConfirmed(latestDraft)
    }
    DisposableEffect(draftKey) {
        onDispose {
            if (!latestRestorePrompt && !latestLeaving && latestUnsavedChanges && latestSaveRequested != latestDraft.item) {
                state.saveNoteDraft(latestDraft)
            }
        }
    }
    fun leaveEditor() {
        if (leaving || savingDraft || state.editorSaveBusy) return
        // A callback can outlive the composition that created it. Decide from current input.
        val leavingDraft = snapshot()
        val submitted = saveRequested == leavingDraft.item
        val changed = leavingDraft.item != latestPublishedBaseline && !submitted
        leaving = true
        draftScope.launch {
            val saved = when {
                showRestoreDraft || submitted -> true
                changed -> state.saveNoteDraftConfirmed(leavingDraft)
                else -> state.discardNoteDraftConfirmed(draftKey)
            }
            if (saved) {
                state.discardSecureItemAttachmentDrafts(draft.id)
                onBack()
            } else { leaving = false; onCloseRejected() }
        }
    }
    LaunchedEffect(closeRequested, savingDraft, state.editorSaveBusy) {
        if (closeRequested && !savingDraft && !state.editorSaveBusy) leaveEditor()
    }
    fun save(closeAfterSave: Boolean) {
        if (leaving || savingDraft || state.editorSaveBusy || !canSaveNote(draft.title, draft.contentField.text.trimEnd(), draft.attachments)) return
        val savingSnapshot = snapshot()
        val updatedItem = draft.item(normalized = true, baseOverride = latestPublishedItem ?: draft.base)
        // Lock/background must see the last input even while the draft worker is queued.
        state.cacheNoteDraft(savingSnapshot)
        saveRequested = savingSnapshot.item
        savingDraft = true
        draftScope.launch {
            if (state.saveNoteDraftConfirmed(savingSnapshot)) {
                if (!closeAfterSave && saveInPlace != null) {
                    saveInPlace(updatedItem) { succeeded ->
                        if (!succeeded) saveRequested = null
                        savingDraft = false
                    }
                    return@launch
                } else if (closeAfterSave) onSave(updatedItem) else {
                    onSaveAndStay(updatedItem)
                    draft.fullScreen = false
                }
            } else saveRequested = null
            savingDraft = false
        }
    }
    val access = remember(draft.id, item?.attachments, state) {
        secureWalletAttachmentAccess(draft.id, state, item?.attachments?.mapTo(hashSetOf()) { it.id }.orEmpty())
    }
    NoteDraftEditorContent(draft, draft.id, access, state.isUnlocked, state.reduceAnimations,
        // Local function references compare equal despite changed captures across this boundary.
        onBack = { leaveEditor() }, onSave = { close -> save(close) }, modifier = modifier,
        busy = state.editorSaveBusy || savingDraft || leaving, backEnabled = !showRestoreDraft,
        startedWithExistingNote = startedWithExistingNote, showImageSection = item != null,
        hasUnsavedChanges = hasUnsavedChanges,
        onDelete = item?.let { current -> {
            state.requestSecureItemsDeletion(setOf(current.id))
            saveRequested = currentDraft.item
            onBack()
        } },
        storageContent = { NoteStorageSection(item, draft.categoryId, state.categoryRecords, { draft.categoryId = it }) })
    if (showRestoreDraft && storedDraft != null) {
        AlertDialog(onDismissRequest = { leaveEditor() },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.migration_notes_note_draft_restore_title)) },
            text = { Text(stringResource(Res.string.migration_notes_note_draft_restore_message)) },
            confirmButton = { TextButton(onClick = {
                draft.restore(storedDraft.item, storedDraft.selectionStart, storedDraft.selectionEnd)
                showRestoreDraft = false
            }) { Text(stringResource(Res.string.migration_notes_note_draft_restore_action)) } },
            dismissButton = { TextButton(onClick = {
                state.discardNoteDraft(draftKey)
                showRestoreDraft = false
            }) { Text(stringResource(Res.string.migration_notes_note_draft_discard_action)) } })
    }
}
