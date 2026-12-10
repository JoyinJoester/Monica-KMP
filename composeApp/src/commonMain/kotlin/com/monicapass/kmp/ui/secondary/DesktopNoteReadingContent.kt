package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopNoteReadingContent(item: VaultSecureItem, source: String, images: Map<String, ImageBitmap>,
    onImage: (String) -> Unit, onEdit: (() -> Unit)?, onTaskToggle: ((Int, Boolean) -> Unit)?,
    files: List<VaultAttachment>, onFile: (VaultAttachment) -> Unit, onExport: ((String) -> Unit)?, modifier: Modifier) {
    val pane = LocalDesktopNotePane.current
    var search by remember(item.id) { mutableStateOf("") }
    if (pane?.active != false) {
        RegisterDesktopCommand(DesktopCommand.SEARCH) {
            pane?.tools?.let { it.explicitlyOpened = true; it.selected = DesktopNoteTool.FIND }
        }
        RegisterDesktopCommand(DesktopCommand.SAVE, false) { }
        if (onEdit != null) RegisterDesktopCommand(DesktopCommand.EDIT, true, onEdit)
    }
    RegisterDesktopNoteTools { tool ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tool) {
                DesktopNoteTool.OUTLINE -> {
                    val headings = remember(source) { desktopNoteOutline(source) }
                    if (headings.isEmpty()) Text(stringResource(Res.string.desktop_note_outline_empty), style = MaterialTheme.typography.bodySmall)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        headings.forEachIndexed { index, heading -> NoteOutlineEntry(heading.text, heading.level, index, headings.size) { search = heading.text } }
                    }
                }
                DesktopNoteTool.FIND -> {
                    NoteToolGroup {
                    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().testTag("note_read_find"), singleLine = true,
                        shape = RoundedCornerShape(16.dp), label = { Text(stringResource(Res.string.desktop_note_find_text)) })
                    NoteStatusBadge(stringResource(Res.string.desktop_note_match_count, desktopNoteMatches(source, search).size))
                    onEdit?.let { FilledTonalButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.desktop_note_edit_to_replace)) } }
                    }
                }
                DesktopNoteTool.FORMAT -> {
                    NoteToolGroup {
                    Text(stringResource(Res.string.desktop_note_read_mode_hint), style = MaterialTheme.typography.bodySmall)
                    onEdit?.let { FilledTonalButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.desktop_note_start_editing)) } }
                    }
                }
                DesktopNoteTool.ATTACHMENTS -> {
                    item.attachments.filter { it.mimeType.startsWith("image/") }.forEach { image ->
                        FilledTonalButton(onClick = { onImage(image.id) }, enabled = images.containsKey(image.id), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Icon(MonicaIcons.Action.image, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(image.fileName, Modifier.weight(1f))
                        }
                    }
                    NoteFileAttachments(files, onExport, onOpen = onFile)
                    if (item.attachments.isEmpty()) Text(stringResource(Res.string.desktop_note_no_attachments), style = MaterialTheme.typography.bodySmall)
                    onEdit?.let { FilledTonalButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.desktop_note_start_editing)) } }
                }
                DesktopNoteTool.PROPERTIES -> {
                    if (!item.note?.tags.isNullOrEmpty()) NoteToolGroup {
                        Text(stringResource(Res.string.desktop_note_tags), style = MaterialTheme.typography.labelMedium)
                        Text(item.note?.tags.orEmpty().joinToString("  ") { "#$it" }, style = MaterialTheme.typography.bodyMedium)
                    }
                    NoteCustomFieldDetails(item.note?.customFields.orEmpty())
                    NoteToolGroup { Text(stringResource(Res.string.migration_notes_note_detail_updated_at, formatEpochDate(item.updatedAtEpochMillis)), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
    Column(modifier.fillMaxSize().testTag("note_detail")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.desktop_note_read), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            onEdit?.let { edit ->
                FilledTonalButton(
                    onClick = edit,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("note_start_editing"),
                ) {
                    Icon(MonicaIcons.Action.edit, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(Res.string.desktop_note_start_editing))
                }
            }
        }
        Surface(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).testTag("note_detail_scroll"),
            shape = DesktopExpressive.pane,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = desktopCardBorder(),
        ) {
            DesktopNoteRenderedPage(source, images, onImage, search, onTaskToggle, resolveNoteTitle(item.title, item.note?.content.orEmpty()))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            NoteStatusBadge(stringResource(Res.string.desktop_note_read))
            Spacer(Modifier.weight(1f))
            Text(stringResource(Res.string.desktop_note_characters, source.length), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
