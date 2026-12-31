package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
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
    onImage: (String) -> Unit, onEdit: (() -> Unit)?, onSend: (() -> Unit)?, onTaskToggle: ((Int, Boolean) -> Unit)?,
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
        Surface(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).testTag("note_detail_scroll"),
            shape = DesktopExpressive.pane,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            DesktopNoteRenderedPage(source, images, onImage, search, onTaskToggle) {
                NoteReadingHeader(item)
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.desktop_note_characters, source.length), Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            onSend?.let { send ->
                IconButton(onClick = send, modifier = Modifier.testTag("note_create_send")) {
                    Icon(MonicaIcons.Navigation.send, stringResource(Res.string.send_create_title))
                }
            }
            onEdit?.let { edit ->
                FilledTonalButton(onClick = edit, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("note_start_editing")) {
                    Icon(MonicaIcons.Action.edit, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.desktop_note_start_editing))
                }
            }
        }
    }
}

@Composable
private fun NoteReadingHeader(item: VaultSecureItem) {
    val colors = MaterialTheme.colorScheme
    val updated = formatEpochDate(item.updatedAtEpochMillis)
    val tags = item.note?.tags.orEmpty()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(resolveNoteTitle(item.title, item.note?.content.orEmpty(), stringResource(Res.string.untitled)),
            Modifier.testTag("note_detail_title").semantics { heading() },
            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (updated.isNotBlank() || tags.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (updated.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(MonicaIcons.Action.history, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    Text(stringResource(Res.string.migration_notes_note_detail_updated_at, updated),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (tags.isNotEmpty()) Text(tags.joinToString("  ") { "#$it" }, color = colors.primary,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
    }
}
