package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import androidx.compose.foundation.lazy.rememberLazyListState
import com.monicapass.kmp.ui.desktop.desktopHorizontalWheelScroll
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NoteStorageSection(
    item: VaultSecureItem?,
    categoryId: String?,
    categories: List<VaultCategory>,
    onCategoryChange: (String?) -> Unit,
) {
    val isLocal = item == null || (item.bitwardenVaultId == null && item.keepassDatabaseId == null && item.mdbxDatabaseId == null)
    var expanded by remember(item?.id) { mutableStateOf(false) }
    val categoryLabel = categories.firstOrNull { it.id == categoryId }?.name
        ?: stringResource(Res.string.migration_notes_filter_uncategorized)
    if (LocalDesktopNotePane.current != null) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.migration_notes_storage_location), style = MaterialTheme.typography.labelMedium)
            Box {
                OutlinedButton(onClick = { expanded = true }, enabled = isLocal, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                    Icon(MonicaIcons.Action.folder, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text(categoryLabel, Modifier.weight(1f), maxLines = 2); Icon(MonicaIcons.Action.expandMore, null, Modifier.size(16.dp))
                }
                MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.CHOICE) {
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_notes_filter_uncategorized)) },
                        selected = categoryId == null, onClick = { onCategoryChange(null); expanded = false })
                    categories.forEach { category -> MonicaDropdownMenuItem(text = { Text(category.name) }, selected = categoryId == category.id,
                        onClick = { onCategoryChange(category.id); expanded = false }) }
                }
            }
        }
        return
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondary) {
                    Icon(MonicaIcons.Navigation.authenticator, null, Modifier.size(40.dp).padding(10.dp), tint = MaterialTheme.colorScheme.onSecondary)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.migration_notes_storage_location), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text("Monica · $categoryLabel", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = .78f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Default.UnfoldMore, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                style = MonicaMenuStyle.CHOICE) {
                MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_notes_filter_uncategorized)) }, onClick = { onCategoryChange(null); expanded = false },
                    selected = categoryId == null,
                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) })
                categories.forEach { category -> MonicaDropdownMenuItem(text = { Text(category.name) }, onClick = { onCategoryChange(category.id); expanded = false },
                    selected = categoryId == category.id,
                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) }) }
            }
        }
    }
}

@Composable
internal fun NoteEditorFields(
    modifier: Modifier = Modifier,
    title: String,
    onTitleChange: (String) -> Unit,
    content: TextFieldValue,
    onContentChange: (TextFieldValue) -> Unit,
    previewMode: Boolean,
    onPreviewModeChange: (Boolean) -> Unit,
    imageBitmaps: Map<String, ImageBitmap>,
    onPreviewImage: (String) -> Unit,
    onTaskToggle: (Int, Boolean) -> Unit,
    showModeSwitcher: Boolean,
    showTags: Boolean,
    tags: String = "",
    onTagsChange: (String) -> Unit = {},
    fillRemaining: Boolean = false,
    compactEditorViewportHeight: Dp = 420.dp,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showModeSwitcher) {
            EditorModeCapsule(previewMode = previewMode, onPreviewModeChange = onPreviewModeChange)
        }
        OutlinedTextField(
            value = title,
            onValueChange = onTitleChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    stringResource(Res.string.migration_notes_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            },
            textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            singleLine = true,
            colors = noteEditorFieldColors,
        )
        Box(
            modifier = if (fillRemaining) {
                Modifier.fillMaxWidth().weight(1f)
            } else {
                Modifier.fillMaxWidth().heightIn(min = 220.dp, max = compactEditorViewportHeight)
            },
        ) {
            if (previewMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(if (fillRemaining) 0.dp else 12.dp),
                    color = if (fillRemaining) Color.Transparent else MaterialTheme.colorScheme.surface,
                ) {
                    Column(Modifier.fillMaxSize().padding(if (fillRemaining) 0.dp else 12.dp).verticalScroll(rememberScrollState())) {
                        if (content.text.isBlank()) {
                            Text(stringResource(Res.string.migration_notes_note_detail_empty_content), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            MarkdownPreview(
                                content = content.text,
                                imageBitmaps = imageBitmaps,
                                onInlineImageClick = onPreviewImage,
                                onTaskItemToggle = onTaskToggle,
                            )
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = content,
                    onValueChange = onContentChange,
                    modifier = if (fillRemaining) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(Res.string.migration_notes_note_placeholder)) },
                    minLines = if (fillRemaining) 1 else 8,
                    maxLines = Int.MAX_VALUE,
                    colors = noteEditorFieldColors,
                )
            }
        }
        if (showTags) {
            OutlinedTextField(
                value = tags,
                onValueChange = onTagsChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(Res.string.migration_notes_note_tags_placeholder)) },
                singleLine = true,
                colors = noteEditorFieldColors,
            )
        }
    }
}

private val noteEditorFieldColors
    @Composable
    get() = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color.Transparent,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        errorBorderColor = Color.Transparent,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        disabledContainerColor = Color.Transparent,
        errorContainerColor = Color.Transparent,
    )

@Composable
private fun EditorModeCapsule(previewMode: Boolean, onPreviewModeChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !previewMode, onClick = { onPreviewModeChange(false) },
            border = FilterChipDefaults.filterChipBorder(enabled = true, selected = !previewMode, borderColor = MaterialTheme.colorScheme.outlineVariant),
            label = { Text(stringResource(Res.string.migration_notes_note_mode_edit)) })
        FilterChip(selected = previewMode, onClick = { onPreviewModeChange(true) },
            border = FilterChipDefaults.filterChipBorder(enabled = true, selected = previewMode, borderColor = MaterialTheme.colorScheme.outlineVariant),
            label = { Text(stringResource(Res.string.migration_notes_note_mode_preview)) })
    }
}

@Composable
internal fun NoteFloatingToolbar(modifier: Modifier, content: @Composable () -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.Center) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp, shadowElevation = 8.dp) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { content() }
        }
    }
}

@Composable
internal fun MarkdownQuickToolbar(onAction: (MarkdownEditorAction) -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        val toolbarState = rememberLazyListState()
        LazyRow(
            state = toolbarState,
            modifier = Modifier.fillMaxWidth().desktopHorizontalWheelScroll(toolbarState).padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val actions = listOf(
                MarkdownEditorAction.LIST to MonicaIcons.Action.bulletList,
                MarkdownEditorAction.CHECKBOX to MonicaIcons.Action.checklist,
                MarkdownEditorAction.HEADING to MonicaIcons.Action.heading,
                MarkdownEditorAction.BOLD to MonicaIcons.Action.bold,
                MarkdownEditorAction.ITALIC to MonicaIcons.Action.italic,
                MarkdownEditorAction.UNDERLINE to MonicaIcons.Action.underline,
                MarkdownEditorAction.STRIKE to MonicaIcons.Action.strike,
                MarkdownEditorAction.QUOTE to MonicaIcons.Action.quote,
                MarkdownEditorAction.CODE_BLOCK to MonicaIcons.Action.code,
                MarkdownEditorAction.IMAGE to MonicaIcons.Action.image,
            )
            items(actions) { (action, icon) ->
                DesktopTooltip(action.name) {
                    IconButton(onClick = { onAction(action) }, modifier = Modifier.desktopPointerHand()) {
                        Icon(icon, contentDescription = action.name, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun NoteImagesSection(
    exportableIds: Set<String>,
    attachments: List<VaultAttachment>,
    imageBitmaps: Map<String, ImageBitmap>,
    failedImageIds: Set<String>,
    onAdd: () -> Unit,
    onPreview: (String) -> Unit,
    onExport: ((String) -> Unit)?,
    onRemove: (VaultAttachment) -> Unit,
) {
    SecondaryEditorSection(
        title = stringResource(Res.string.migration_notes_section_photos),
        subtitle = stringResource(Res.string.migration_notes_note_images_embedded_hint),
    ) {
        run {
            if (attachments.isNotEmpty()) {
                val imageRow = rememberLazyListState()
                LazyRow(state = imageRow, modifier = Modifier.desktopHorizontalWheelScroll(imageRow), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(attachments, key = VaultAttachment::id) { attachment ->
                        Box(
                            modifier = Modifier.size(100.dp).clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            val bitmap = imageBitmaps[attachment.id]
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = attachment.fileName,
                                    modifier = Modifier.fillMaxSize().clickable { onPreview(attachment.id) },
                                    contentScale = ContentScale.Crop,
                                )
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(MonicaIcons.Action.image, contentDescription = null)
                                    Text(stringResource(if (attachment.id in failedImageIds) Res.string.photo_preview_failed else Res.string.migration_notes_loading), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Row(
                                modifier = Modifier.align(Alignment.TopEnd).background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                            ) {
                                if (onExport != null && attachment.id in exportableIds) IconButton(onClick = { onExport(attachment.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(MonicaIcons.Action.exportFile, contentDescription = stringResource(Res.string.migration_notes_export_data_button), modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                }
                                IconButton(onClick = { onRemove(attachment) }, modifier = Modifier.size(30.dp)) {
                                    Icon(MonicaIcons.Action.delete, contentDescription = stringResource(Res.string.migration_notes_delete), modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(MonicaIcons.Action.add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.migration_notes_note_add_image))
            }
        }
    }
}
