package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Complete embedded note editor. Confirmation returns a draft; this path has no persistent draft lifecycle. */
@Composable
internal fun NoteDraftEditor(initial: VaultSecureItem, ownerId: String, state: VaultAppState,
    attachmentAccess: WalletEditorAttachmentAccess, onConfirm: (VaultSecureItem) -> Unit, onCancel: () -> Unit,
    modifier: Modifier = Modifier, busy: Boolean = false, attachmentBusy: Boolean = false) {
    require(initial.itemType == VaultSecureItemType.NOTE && initial.note != null)
    require(attachmentAccess.ownerId == ownerId)
    val draft = rememberDesktopEditorValue("note.embedded.draft", initial.id, ownerId) { NoteEditorDraftState(initial) }
    if (!state.isUnlocked) return
    NoteDraftEditorContent(draft, ownerId, attachmentAccess, state.isUnlocked, state.reduceAnimations,
        onBack = onCancel, onSave = { onConfirm(draft.item(normalized = true)) },
        modifier = modifier, busy = busy, attachmentBusy = attachmentBusy, startedWithExistingNote = false,
        showImageSection = true, allowAttachmentOnly = false)
}

/** One visual/editor implementation, with persistence and storage controls provided by its host. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteDraftEditorContent(draft: NoteEditorDraftState, ownerId: String,
    attachmentAccess: WalletEditorAttachmentAccess, unlocked: Boolean, reduceAnimations: Boolean,
    onBack: () -> Unit, onSave: (closeAfterSave: Boolean) -> Unit,
    modifier: Modifier = Modifier, busy: Boolean = false, backEnabled: Boolean = true,
    startedWithExistingNote: Boolean, showImageSection: Boolean, allowAttachmentOnly: Boolean = true,
    onDelete: (() -> Unit)? = null, storageContent: @Composable () -> Unit = {},
    attachmentBusy: Boolean = false, hasUnsavedChanges: Boolean = true) {
    require(attachmentAccess.ownerId == ownerId)
    with(draft) {
        val motion = rememberNoteEditorMotion(fullScreen, !reduceAnimations)
        val draftScope = rememberCoroutineScope()
        val currentAccess by rememberUpdatedState(attachmentAccess)
        val currentUnlocked by rememberUpdatedState(unlocked)
        var showDeleteConfirm by remember(draft) { mutableStateOf(false) }
        var selectedImageId by remember(draft) { mutableStateOf<String?>(null) }
        var pendingPhoto by remember(draft) { mutableStateOf<Pair<Int, com.monicapass.kmp.presentation.PhotoImportSelection>?>(null) }
        var openingAttachment by remember(draft) { mutableStateOf(false) }
        var openingPhoto by remember(draft) { mutableStateOf(false) }
        var photoOpenFailed by remember(draft) { mutableStateOf(false) }
        var photoSourceCursor by remember(draft) { mutableStateOf<Int?>(null) }
        val imageAttachments = attachments.filter { it.mimeType.startsWith("image/") }
        val photoPreviews = rememberNoteImagePreviews(ownerId, imageAttachments, unlocked, attachmentAccess.read)
        val imageBitmaps = photoPreviews.bitmaps
        val canSaveDraft = canSaveNote(title, contentField.text, attachments, allowAttachmentOnly) &&
            !attachmentBusy && !openingAttachment && !openingPhoto
        fun leaveEditor() { if (!busy) onBack() }
        fun save(closeAfterSave: Boolean = true) {
            if (!busy && !attachmentBusy && !openingAttachment && !openingPhoto &&
                canSaveNote(title, contentField.text, attachments, allowAttachmentOnly)) onSave(closeAfterSave)
        }
        val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi && LocalDesktopNotePane.current != null
        val activePane = LocalDesktopNotePane.current?.active != false
        if (!desktop || activePane) RegisterDesktopCommand(DesktopCommand.SAVE, canSaveDraft && !busy && !attachmentBusy) {
            save(closeAfterSave = !desktop)
        }
        com.monicapass.kmp.ui.platform.PlatformBackHandler(backEnabled && (!desktop || activePane) && !showDeleteConfirm && selectedImageId == null &&
            pendingPhoto == null && photoSourceCursor == null && !photoOpenFailed) {
            if (!motion.running && !busy) { if (fullScreen && !desktop) fullScreen = false else leaveEditor() }
        }
        fun requestAttachment(imageOnly: Boolean) {
            if (busy || attachmentBusy || openingAttachment || openingPhoto || pendingPhoto != null) return
            val insertionIndex = contentField.selection.start.coerceIn(0, contentField.text.length)
            openingAttachment = true
            draftScope.launch {
                try {
                    val attachment = currentAccess.pick(imageOnly) ?: return@launch
                    currentCoroutineContext().ensureActive()
                    if (!currentUnlocked) return@launch
                    attachments = attachments + attachment
                    if (imageOnly) {
                        val insertion = insertNoteImageReference(contentField.text, attachment.id, insertionIndex)
                        contentField = contentField.copy(text = insertion.text, selection = TextRange(insertion.cursor))
                    }
                } finally { openingAttachment = false }
            }
        }
        fun requestPhoto(camera: Boolean, cursor: Int) {
            if (busy || attachmentBusy || openingAttachment || openingPhoto || pendingPhoto != null) return
            photoSourceCursor = null
            openingPhoto = true; photoOpenFailed = false
            draftScope.launch {
                try { currentAccess.preparePhoto(camera)?.let {
                    currentCoroutineContext().ensureActive()
                    require(it.ownerId == ownerId)
                    if (currentUnlocked) pendingPhoto = cursor to it
                } }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { photoOpenFailed = true }
                finally { openingPhoto = false }
            }
        }
        fun requestImage() {
            if (busy || attachmentBusy || openingAttachment || openingPhoto || pendingPhoto != null) return
            photoSourceCursor = contentField.selection.start.coerceIn(0, contentField.text.length)
        }
        fun removeImage(attachment: VaultAttachment) {
            val content = removeNoteImageReference(contentField.text, attachment.id)
            contentField = contentField.copy(text = content, selection = TextRange(content.length))
            attachments = attachments.filterNot { it.id == attachment.id }
        }
        val toolbarContent: @Composable () -> Unit = {
            MarkdownQuickToolbar(onAction = { action ->
                if (action == MarkdownEditorAction.IMAGE) requestImage()
                else contentField = applyMarkdownAction(contentField, action)
            })
        }

        if (desktop) {
            EditorInteractionGate(busy) {
                DesktopMarkdownEditor(draft, imageBitmaps, modifier,
                    canSave = canSaveDraft && !busy, busy = busy, dirty = hasUnsavedChanges,
                    onSave = { save(false) }, onImage = { requestImage() }, onFile = { requestAttachment(false) },
                    onPreviewImage = { selectedImageId = it }, onRemoveImage = ::removeImage,
                    attachmentAccess = attachmentAccess, storageContent = storageContent,
                    onDelete = onDelete?.let { { showDeleteConfirm = true } })
            }
        } else {
        EditorInteractionGate(busy) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val compactEditorViewportHeight = (maxHeight * .38f).coerceIn(220.dp, 420.dp)
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = {
                NoteEditorModeLayers(motion) { shownFullScreen ->
                if (shownFullScreen) {
                    NoteFullscreenTopBar(
                        previewMode = previewMode, onModeChange = { previewMode = it },
                        canSave = canSaveDraft && !busy,
                        isSaving = busy,
                        onExit = { fullScreen = false }, onSave = { save(closeAfterSave = false) },
                    )
                } else {
                    TopAppBar(
                        title = { Text(stringResource(if (startedWithExistingNote) Res.string.edit_note else Res.string.new_note)) },
                        navigationIcon = {
                            IconButton(onClick = { leaveEditor() }, enabled = !busy) { Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.migration_notes_back)) }
                        },
                        actions = {
                            IconButton(onClick = { isFavorite = !isFavorite }) {
                                Icon(
                                    if (isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                    contentDescription = stringResource(if (isFavorite) Res.string.migration_notes_remove_from_favorites else Res.string.migration_notes_favorite),
                                )
                            }
                            if (onDelete != null) {
                                IconButton(onClick = { showDeleteConfirm = true }) {
                                    Icon(MonicaIcons.Action.delete, contentDescription = stringResource(Res.string.migration_notes_delete), tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            IconButton(onClick = { fullScreen = true }) {
                                Icon(MonicaIcons.Action.fullScreen, contentDescription = stringResource(Res.string.migration_notes_legacy_ui_fullscreen_edit))
                            }
                        },
                    )
                }
                }
            },
            floatingActionButton = {
                if (motion.saveFabAlpha > 0f) {
                    FloatingActionButton(
                        modifier = Modifier.navigationBarsPadding().padding(bottom = if (!fullScreen && !previewMode) 88.dp else 0.dp)
                            .graphicsLayer { alpha = motion.saveFabAlpha; scaleX = .92f + .08f * motion.saveFabAlpha; scaleY = scaleX },
                        onClick = { if (!motion.running) save() },
                        containerColor = if (canSaveDraft) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (canSaveDraft) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    ) { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.migration_notes_save)) }
                }
            },
            bottomBar = {},
        ) { padding ->
            NoteEditorModeLayers(motion, Modifier.fillMaxSize()) { shownFullScreen ->
            if (shownFullScreen) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                ) {
                    NoteEditorFields(
                        modifier = Modifier.weight(1f),
                        title = title,
                        onTitleChange = { title = it },
                        content = contentField,
                        onContentChange = { contentField = it },
                        previewMode = previewMode,
                        onPreviewModeChange = { previewMode = it },
                        imageBitmaps = imageBitmaps,
                        onPreviewImage = { selectedImageId = it },
                        onTaskToggle = { lineIndex, checked ->
                            toggleNoteTaskLine(contentField.text, lineIndex, checked)?.let { updated ->
                                contentField = contentField.copy(text = updated)
                            }
                        },
                        showModeSwitcher = false,
                        showTags = false,
                        fillRemaining = true,
                    )
                    if (!previewMode) NoteFloatingToolbar(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), toolbarContent)
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp, vertical = 12.dp).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        storageContent()
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
                            NoteEditorFields(
                                modifier = Modifier.padding(14.dp),
                                title = title,
                                onTitleChange = { title = it },
                                content = contentField,
                                onContentChange = { contentField = it },
                                previewMode = previewMode,
                                onPreviewModeChange = { previewMode = it },
                                imageBitmaps = imageBitmaps,
                                onPreviewImage = { selectedImageId = it },
                                onTaskToggle = { lineIndex, checked ->
                                    toggleNoteTaskLine(contentField.text, lineIndex, checked)?.let { updated ->
                                        contentField = contentField.copy(text = updated)
                                    }
                                },
                                showModeSwitcher = true,
                                showTags = true,
                                tags = tags,
                                onTagsChange = { tags = it },
                                compactEditorViewportHeight = compactEditorViewportHeight,
                            )
                        }
                        NoteCustomFieldEditor(customFields, onChange = { customFields = it })
                        if (showImageSection || imageAttachments.isNotEmpty()) NoteImagesSection(
                            exportableIds = attachmentAccess.exportableIds,
                            attachments = imageAttachments,
                            imageBitmaps = imageBitmaps,
                            failedImageIds = photoPreviews.failed,
                            onAdd = { requestImage() },
                            onPreview = { selectedImageId = it },
                            onExport = attachmentAccess.onExport,
                            onRemove = { removeImage(it) },
                        )
                        NoteFileAttachments(attachments.filterNot { it.mimeType.startsWith("image/") },
                            onAdd = { requestAttachment(imageOnly = false) },
                            onExport = attachmentAccess.onExport,
                            exportableIds = attachmentAccess.exportableIds,
                            onRemove = { id -> attachments = attachments.filterNot { it.id == id } })
                    }
                    if (!previewMode) NoteFloatingToolbar(Modifier.fillMaxWidth().padding(top = 12.dp).navigationBarsPadding(), toolbarContent)
                }
            }
        }
        }
        }
        }

        }
        if (showDeleteConfirm && onDelete != null) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
                title = { Text(stringResource(Res.string.migration_notes_delete_note_title)) },
                text = { Text(stringResource(Res.string.migration_notes_delete_note_confirm)) },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    }) { Text(stringResource(Res.string.migration_notes_delete), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(Res.string.migration_notes_cancel)) } },
            )
        }

        photoSourceCursor?.let { cursor ->
            if (unlocked) PhotoSourceDialog(attachmentAccess.cameraAvailable, onDismiss = { photoSourceCursor = null },
                onGallery = { requestPhoto(false, cursor) }, onCamera = { requestPhoto(true, cursor) })
        }
        pendingPhoto?.let { (cursor, selection) ->
            if (unlocked) PhotoImportDialog(selection, cropFirst = false, onDismiss = { pendingPhoto = null },
                onConfirm = confirm@{ quality, _ ->
                    if (busy || attachmentBusy || openingAttachment || openingPhoto) return@confirm false
                    val photo = currentAccess.confirmPhoto(selection, quality, null, null)
                    currentCoroutineContext().ensureActive()
                    if (!currentUnlocked) return@confirm false
                    if (photo == null) false else {
                        attachments = attachments + photo
                        val insertion = insertNoteImageReference(contentField.text, photo.id, cursor)
                        contentField = contentField.copy(text = insertion.text, selection = TextRange(insertion.cursor))
                        pendingPhoto = null; true
                    }
                })
        }
        if (photoOpenFailed && unlocked) AlertDialog(onDismissRequest = { photoOpenFailed = false }, shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            text = { Text(stringResource(Res.string.photo_preview_failed)) },
            confirmButton = { TextButton(onClick = { photoOpenFailed = false }) { Text(stringResource(Res.string.cancel)) } })
        selectedImageId?.let { imageId ->
            imageBitmaps[imageId]?.let { bitmap ->
                NoteImageDialog(bitmap, onDismiss = { selectedImageId = null })
            }
        }
    }
}

internal fun canSaveNote(title: String, content: String, attachments: List<VaultAttachment>, allowAttachmentOnly: Boolean = true): Boolean =
    title.isNotBlank() || content.isNotBlank() || attachments.any { allowAttachmentOnly || it.mimeType.startsWith("image/") }
