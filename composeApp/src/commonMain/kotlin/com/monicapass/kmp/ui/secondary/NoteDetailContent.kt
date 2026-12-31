package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog
import com.monicapass.kmp.ui.attachments.AttachmentCarousel
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Shared detail UI. Only the host can supply writes; embedded hosts leave action callbacks null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteDetailContent(
    item: VaultSecureItem,
    unlocked: Boolean,
    readAttachment: suspend (String) -> ByteArray?,
    onExportAttachment: ((String) -> Unit)?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    onTaskToggle: ((Int, Boolean) -> Unit)? = null,
    searchQuery: String = "",
    attachmentOwnerId: String = item.id,
    inlineImageAttachmentIds: Set<String>? = null,
    fileAttachments: List<VaultAttachment>? = null,
    attachmentIsCurrent: () -> Boolean = { unlocked },
    onSaveAttachment: (suspend (String) -> Unit)? = null,
    attachmentOwnerKey: Any = item,
    onSend: (() -> Unit)? = null,
) {
    if (!unlocked) return
    val note = item.note ?: return
    // Identical embedded snapshots in different parents must not share decoded images or reveals.
    key(attachmentOwnerKey, attachmentOwnerId, item.id) {
        val imageAttachments = item.attachments.filter { it.mimeType.startsWith("image/") &&
            (inlineImageAttachmentIds == null || it.id in inlineImageAttachmentIds) }
        val photoPreviews = rememberNoteImagePreviews(attachmentOwnerId, imageAttachments, unlocked, readAttachment)
        val imageBitmaps = photoPreviews.bitmaps
        val markdownSource = appendMissingNoteImageReferences(note.content, imageAttachments.map(VaultAttachment::id))
        var selectedImageId by remember { mutableStateOf<String?>(null) }
        val files = fileAttachments ?: item.attachments.filterNot { it.mimeType.startsWith("image/") }
        var selectedFile by remember(item, files) { mutableStateOf<VaultAttachment?>(null) }
        val shownFile = selectedFile?.takeIf { selected -> files.any { it == selected } && attachmentIsCurrent() }
        val selectedBitmap = selectedImageId?.let(imageBitmaps::get)
        val highlightQuery = searchQuery.trim()
        var showSearchHighlight by remember(highlightQuery) { mutableStateOf(highlightQuery.isNotBlank()) }
        val legacyImageCount = item.imageReferences.count { legacy -> imageAttachments.none { it.fileName == legacy || it.id == legacy } }

        LaunchedEffect(highlightQuery) {
            if (highlightQuery.isBlank()) return@LaunchedEffect
            delay(3000)
            showSearchHighlight = false
        }
        PlatformBackHandler(enabled = selectedBitmap == null && shownFile == null && LocalDesktopNotePane.current?.active != false) { onBack() }

        if (com.monicapass.kmp.ui.desktop.isDesktopUi && LocalDesktopNotePane.current != null) {
            DesktopNoteReadingContent(item, markdownSource, imageBitmaps, onImage = { selectedImageId = it }, onEdit = onEdit, onSend = onSend,
                onTaskToggle = onTaskToggle, files = files, onFile = { selectedFile = it }, onExport = onExportAttachment, modifier = modifier)
        } else {
        Scaffold(
            modifier = modifier.fillMaxSize().testTag("note_detail"),
            topBar = {
                TopAppBar(title = {}, navigationIcon = {
                    IconButton(onClick = { onBack() }) {
                        Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.migration_notes_back))
                    }
                }, actions = {
                    onSend?.let { send ->
                        IconButton(onClick = send, modifier = Modifier.testTag("note_create_send")) {
                            Icon(MonicaIcons.Navigation.send, stringResource(Res.string.send_create_title))
                        }
                    }
                })
            },
            bottomBar = {
                if (com.monicapass.kmp.ui.desktop.isDesktopUi) {
                    onEdit?.let { edit ->
                        val editAction = ActionStripItem(
                            icon = MonicaIcons.Action.edit,
                            contentDescription = stringResource(Res.string.migration_notes_edit),
                            onClick = edit,
                        )
                        com.monicapass.kmp.ui.components.DesktopDetailActionBar(
                            actions = listOf(editAction),
                            primaryAction = editAction,
                        )
                    }
                }
            },
            floatingActionButton = {
                if (!com.monicapass.kmp.ui.desktop.isDesktopUi) onEdit?.let { edit ->
                    ActionStrip(
                        actions = listOf(ActionStripItem(icon = MonicaIcons.Action.edit,
                            contentDescription = stringResource(Res.string.migration_notes_edit), onClick = edit)),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .testTag("note_detail_scroll").padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    highlightSearchText(
                        text = resolveNoteTitle(item.title, note.content, stringResource(Res.string.untitled)),
                        query = highlightQuery,
                        active = showSearchHighlight,
                        highlightBackground = MaterialTheme.colorScheme.tertiaryContainer,
                        highlightForeground = MaterialTheme.colorScheme.onTertiaryContainer,
                    ),
                    modifier = Modifier.testTag("note_detail_title"),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (markdownSource.isBlank()) {
                    Text(stringResource(Res.string.migration_notes_note_detail_empty_content),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    SelectionContainer {
                        MarkdownPreview(
                            content = markdownSource, imageBitmaps = imageBitmaps,
                            onInlineImageClick = { selectedImageId = it },
                            searchQuery = if (showSearchHighlight) highlightQuery else "",
                            onTaskItemToggle = onTaskToggle,
                        )
                    }
                }
                if (note.tags.isNotEmpty()) {
                    Text(note.tags.joinToString("  ") { "#$it" }, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                NoteCustomFieldDetails(note.customFields)
                if (photoPreviews.failed.isNotEmpty()) {
                    Text(stringResource(Res.string.photo_preview_failed), color = MaterialTheme.colorScheme.error)
                }
                AttachmentCarousel(files, attachmentOwnerKey, unlocked,
                    readThumbnail = { readAttachment(it.id) }, isCurrent = attachmentIsCurrent,
                    onOpen = { selectedFile = it })
                Text(stringResource(Res.string.migration_notes_note_detail_updated_at, formatEpochDate(item.updatedAtEpochMillis)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (legacyImageCount > 0) {
                    Text(item.imageReferences.joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(72.dp))
            }
        }
        }
        selectedBitmap?.let { bitmap -> NoteImageDialog(bitmap, onDismiss = { selectedImageId = null }) }
        shownFile?.let { file ->
            AttachmentPreviewDialog(file, attachmentOwnerId, unlocked, read = { readAttachment(file.id) },
                isCurrent = { attachmentIsCurrent() && files.any { it == file } },
                onSave = if (onSaveAttachment != null) ({ onSaveAttachment(file.id) })
                    else onExportAttachment?.let { export -> ({ export(file.id) }) },
                onDismiss = { selectedFile = null })
        }
    }
}
