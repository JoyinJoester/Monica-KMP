package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopMarkdownEditor(draft: NoteEditorDraftState, imageBitmaps: Map<String, ImageBitmap>, modifier: Modifier,
    canSave: Boolean, busy: Boolean, dirty: Boolean, onSave: () -> Unit, onImage: () -> Unit, onFile: () -> Unit,
    onPreviewImage: (String) -> Unit, onRemoveImage: (VaultAttachment) -> Unit,
    attachmentAccess: WalletEditorAttachmentAccess, storageContent: @Composable () -> Unit, onDelete: (() -> Unit)?) {
    val pane = LocalDesktopNotePane.current
    var ownView by remember(draft) { mutableStateOf(DesktopNoteView.SOURCE) }
    val view = pane?.document?.view ?: ownView
    fun setView(value: DesktopNoteView) { if (pane != null) pane.document.view = value else ownView = value }
    val history = remember(draft) { DesktopNoteHistory() }
    var query by remember(draft) { mutableStateOf("") }
    var replacement by remember(draft) { mutableStateOf("") }
    var previewJump by remember(draft) { mutableStateOf("") }
    var horizontal by remember(draft) { mutableStateOf(true) }
    var ratio by remember(draft) { mutableFloatStateOf(.5f) }
    val sourceFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val findFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var pendingFocus by remember(draft) { mutableStateOf(false) }
    var sourceFocused by remember(draft) { mutableStateOf(false) }
    LaunchedEffect(view, pendingFocus) {
        if (pendingFocus && view != DesktopNoteView.READ) { sourceFocus.requestFocus(); pendingFocus = false }
    }
    fun update(value: TextFieldValue) { history.record(draft.contentField, value); draft.contentField = value }
    fun insert(action: DesktopMarkdownInsert) {
        if (busy || draft.contentField.composition != null) return
        setView(if (view == DesktopNoteView.COMPARE) view else DesktopNoteView.SOURCE)
        update(insertDesktopMarkdown(draft.contentField, action))
    }
    fun jump(offset: Int) {
        if (draft.contentField.composition != null) return
        if (view == DesktopNoteView.READ) setView(DesktopNoteView.SOURCE)
        draft.contentField = draft.contentField.copy(selection = TextRange(offset.coerceIn(0, draft.contentField.text.length)))
        pendingFocus = true
    }
    fun find(forward: Boolean) {
        val matches = desktopNoteMatches(draft.contentField.text, query)
        if (matches.isEmpty()) return
        val current = matches.indexOf(draft.contentField.selection)
        val destination = if (current >= 0) matches[(current + (if (forward) 1 else matches.size-1)) % matches.size]
            else matches.firstOrNull { it.start >= draft.contentField.selection.max } ?: matches.first()
        if (view == DesktopNoteView.READ) setView(DesktopNoteView.SOURCE)
        draft.contentField = draft.contentField.copy(selection = destination)
    }
    if (pane?.active != false) {
        RegisterDesktopCommand(DesktopCommand.SEARCH) {
            pane?.tools?.let { it.explicitlyOpened = true; it.selected = DesktopNoteTool.FIND }
        }
    }
    val tools: @Composable (DesktopNoteTool) -> Unit = { tool ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tool) {
                DesktopNoteTool.FORMAT -> {
                    Text(stringResource(Res.string.desktop_note_format_hint), style = MaterialTheme.typography.bodySmall)
                    // The enum orders headings, emphasis, code/link, lists and block structures.
                    DesktopMarkdownInsert.entries.chunked(3).forEach { group ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = desktopCardBorder(),
                        ) {
                            Column(Modifier.padding(5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                group.chunked(2).forEach { actions ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        actions.forEach { action ->
                                            FilledTonalButton(onClick = { insert(action) }, enabled = !busy && draft.contentField.composition == null,
                                                modifier = Modifier.weight(1f).heightIn(min = 34.dp).testTag("note_format_${action.name}"),
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    contentColor = MaterialTheme.colorScheme.onSurface)) {
                                                Text(desktopMarkdownInsertLabel(action), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { history.undo(draft.contentField)?.let { draft.contentField = it } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f), enabled = history.canUndo) { Text(stringResource(Res.string.desktop_note_undo)) }
                        FilledTonalButton(onClick = { history.redo(draft.contentField)?.let { draft.contentField = it } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f), enabled = history.canRedo) { Text(stringResource(Res.string.desktop_note_redo)) }
                    }
                }
                DesktopNoteTool.OUTLINE -> {
                    val headings = remember(draft.contentField.text) { desktopNoteOutline(draft.contentField.text) }
                    if (headings.isEmpty()) Text(stringResource(Res.string.desktop_note_outline_empty), style = MaterialTheme.typography.bodySmall)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        headings.forEachIndexed { index, heading ->
                            NoteOutlineEntry(heading.text, heading.level, index, headings.size, Modifier.testTag("note_outline_${heading.offset}")) {
                                if (view == DesktopNoteView.READ) previewJump = heading.text else jump(heading.offset)
                            }
                        }
                    }
                }
                DesktopNoteTool.FIND -> {
                    LaunchedEffect(Unit) { findFocus.requestFocus() }
                    NoteToolGroup {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("note_find_query").focusRequester(findFocus), singleLine = true,
                        shape = RoundedCornerShape(16.dp), label = { Text(stringResource(Res.string.desktop_note_find_text)) })
                    NoteStatusBadge(stringResource(Res.string.desktop_note_match_count, desktopNoteMatches(draft.contentField.text, query).size))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(onClick = { find(false) }, enabled = query.isNotEmpty(), modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text(stringResource(Res.string.desktop_note_previous)) }
                        FilledTonalButton(onClick = { find(true) }, enabled = query.isNotEmpty(), modifier = Modifier.weight(1f).testTag("note_find_next"), contentPadding = PaddingValues(4.dp)) { Text(stringResource(Res.string.desktop_note_next)) }
                    }
                    }
                    NoteToolGroup {
                    OutlinedTextField(replacement, { replacement = it }, Modifier.fillMaxWidth().testTag("note_replace_text"), singleLine = true,
                        shape = RoundedCornerShape(16.dp), label = { Text(stringResource(Res.string.desktop_note_replace_with)) })
                        FilledTonalButton(onClick = { update(replaceDesktopNoteMatches(draft.contentField, query, replacement, false)) }, enabled = query.isNotEmpty() && !busy,
                            modifier = Modifier.fillMaxWidth().testTag("note_replace_one")) { Text(stringResource(Res.string.desktop_note_replace)) }
                        Button(onClick = { update(replaceDesktopNoteMatches(draft.contentField, query, replacement, true)) }, enabled = query.isNotEmpty() && !busy,
                            modifier = Modifier.fillMaxWidth().testTag("note_replace_all")) { Text(stringResource(Res.string.desktop_note_replace_all)) }
                    }
                }
                DesktopNoteTool.ATTACHMENTS -> {
                    FilledTonalButton(onClick = onImage, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("note_add_image")) {
                        Icon(MonicaIcons.Action.image, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(Res.string.desktop_note_add_image))
                    }
                    FilledTonalButton(onClick = onFile, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("note_add_file")) {
                        Icon(MonicaIcons.Action.add, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(Res.string.desktop_note_add_file))
                    }
                    draft.attachments.forEach { attachment ->
                        NoteToolGroup {
                            Text(attachment.fileName, style = MaterialTheme.typography.bodySmall)
                            Row {
                                if (attachment.mimeType.startsWith("image/") && imageBitmaps.containsKey(attachment.id)) NoteToolIcon(MonicaIcons.Action.visibility,
                                    stringResource(Res.string.desktop_note_read)) { onPreviewImage(attachment.id) }
                                if (attachmentAccess.onExport != null && attachment.id in attachmentAccess.exportableIds) NoteToolIcon(MonicaIcons.Action.exportFile,
                                    stringResource(Res.string.desktop_note_export_attachment)) { attachmentAccess.onExport?.invoke(attachment.id) }
                                NoteToolIcon(MonicaIcons.Action.delete, stringResource(Res.string.desktop_note_remove_attachment), !busy) {
                                    if (attachment.mimeType.startsWith("image/")) onRemoveImage(attachment)
                                    else draft.attachments = draft.attachments.filterNot { it.id == attachment.id }
                                }
                            }
                        }
                    }
                }
                DesktopNoteTool.PROPERTIES -> {
                    NoteToolGroup {
                    storageContent()
                    }
                    NoteToolGroup {
                    OutlinedTextField(draft.tags, { draft.tags = it }, Modifier.fillMaxWidth().testTag("note_tags"),
                        shape = RoundedCornerShape(16.dp), label = { Text(stringResource(Res.string.desktop_note_tags)) }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(draft.isFavorite, { draft.isFavorite = it }); Text(stringResource(Res.string.desktop_note_favorite))
                    }
                    }
                    NoteCustomFieldEditor(draft.customFields) { draft.customFields = it }
                    onDelete?.let { action -> TextButton(onClick = action, enabled = !busy) { Text(stringResource(Res.string.desktop_note_delete), color = MaterialTheme.colorScheme.error) } }
                }
            }
        }
    }
    RegisterDesktopNoteTools(tools)
    // Embedded note hosts have no document workbench. Their desktop layout still uses a side panel.
    var embeddedTool by remember { mutableStateOf(DesktopNoteTool.FORMAT) }
    Column(modifier.fillMaxSize().testTag("desktop_note_editor").onPreviewKeyEvent { event ->
        if (pane?.active == false || !sourceFocused || event.type != KeyEventType.KeyDown || busy || event.isAltPressed || event.isMetaPressed || !event.isCtrlPressed || draft.contentField.composition != null) false
        else when {
            event.key == Key.B && !event.isShiftPressed -> { insert(DesktopMarkdownInsert.BOLD); true }
            event.key == Key.I && !event.isShiftPressed -> { insert(DesktopMarkdownInsert.ITALIC); true }
            event.key == Key.Z -> { (if (event.isShiftPressed) history.redo(draft.contentField) else history.undo(draft.contentField))?.let { draft.contentField = it }; true }
            event.key == Key.Y && !event.isShiftPressed -> { history.redo(draft.contentField)?.let { draft.contentField = it }; true }
            event.key == Key.E && !event.isShiftPressed -> { setView(if (view == DesktopNoteView.READ) DesktopNoteView.SOURCE else DesktopNoteView.READ); true }
            event.key == Key.MoveHome || event.key == Key.MoveEnd -> {
                val offset = if (event.key == Key.MoveHome) 0 else draft.contentField.text.length
                // Compose's default desktop mapping can stop at the visible page.
                // Windows Ctrl+Home/End moves across the document, retaining Shift's anchor.
                val anchor = if (event.isShiftPressed) draft.contentField.selection.start else offset
                draft.contentField = draft.contentField.copy(selection = TextRange(anchor, offset))
                true
            }
            else -> false
        }
    }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(draft.title, { draft.title = it }, Modifier.weight(1f).testTag("note_editor_title"), singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), decorationBox = { input ->
                    if (draft.title.isEmpty()) Text(stringResource(Res.string.migration_notes_title), style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    input()
                })
            if (view == DesktopNoteView.COMPARE) NoteToolIcon(MonicaIcons.Action.grid, stringResource(Res.string.desktop_note_compare_orientation),
                tag = "note_compare_orientation") { horizontal = !horizontal }
            Spacer(Modifier.width(12.dp))
            com.monicapass.kmp.ui.desktop.DesktopTooltip(stringResource(Res.string.desktop_note_save_shortcut)) {
                Button(
                    onClick = onSave,
                    enabled = canSave,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.heightIn(min = 40.dp).testTag("note_save_${pane?.document?.key ?: "embedded"}"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(MonicaIcons.Action.save, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (busy) Res.string.desktop_note_saving else Res.string.migration_notes_save))
                }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val currentDraft by rememberUpdatedState(draft)
                val currentUpdate by rememberUpdatedState<(TextFieldValue) -> Unit>(::update)
                val currentImages by rememberUpdatedState(imageBitmaps)
                val currentPreviewImage by rememberUpdatedState(onPreviewImage)
                val currentPreviewJump by rememberUpdatedState(previewJump)
                val source = remember(draft) { movableContentOf {
                    Surface(
                        Modifier.fillMaxSize(),
                        shape = DesktopExpressive.pane,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = desktopCardBorder(),
                    ) {
                    DesktopNoteSource(currentDraft.contentField, { currentUpdate(it) }, sourceFocus, { sourceFocused = it })
                    }
                } }
                val preview = remember(draft) { movableContentOf {
                    Surface(
                        Modifier.fillMaxSize(),
                        shape = DesktopExpressive.pane,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = desktopCardBorder(),
                    ) {
                    DesktopNoteRenderedPage(currentDraft.contentField.text, currentImages, { currentPreviewImage(it) }, currentPreviewJump,
                        onTaskToggle = { index, checked -> toggleNoteTaskLine(currentDraft.contentField.text, index, checked)?.let {
                            currentUpdate(currentDraft.contentField.copy(text = it))
                        } })
                    }
                } }
                when (view) {
                    DesktopNoteView.SOURCE -> source()
                    DesktopNoteView.READ -> preview()
                    DesktopNoteView.COMPARE -> DesktopNoteSplit(horizontal, ratio, { ratio = it }, "note_source_preview_split", source, preview)
                }
            }
            if (pane == null) {
                Column(Modifier.padding(start = 12.dp).width(232.dp).fillMaxHeight()) {
                    Row {
                        DesktopNoteTool.entries.forEach { tool -> NoteToolIcon(MonicaIcons.Action.more, desktopNoteToolLabel(tool), selected = embeddedTool == tool) { embeddedTool = tool } }
                    }
                    tools(embeddedTool)
                }
            }
        }
        val cursor = draft.contentField.selection.end.coerceIn(0, draft.contentField.text.length)
        val prefix = draft.contentField.text.take(cursor)
        NoteDocumentFooter(
            status = stringResource(if (busy) Res.string.desktop_note_saving else if (dirty) Res.string.desktop_note_unsaved else Res.string.desktop_note_saved),
            cursor = stringResource(Res.string.desktop_note_cursor, prefix.count { it == '\n' }+1, cursor-prefix.lastIndexOf('\n')),
            characters = stringResource(Res.string.desktop_note_characters, draft.contentField.text.length),
            statusModifier = Modifier.testTag("note_save_status"), emphasized = dirty || busy)
    }
}

@Composable
private fun DesktopNoteSource(field: TextFieldValue, onChange: (TextFieldValue) -> Unit, focus: androidx.compose.ui.focus.FocusRequester,
    onFocus: (Boolean) -> Unit) {
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scheme = MaterialTheme.colorScheme
    val lineStarts = remember(field.text) { desktopNoteLineStarts(field.text) }
    val lineStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, color = scheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val density = LocalDensity.current
    val widestNumber = measurer.measure(lineStarts.size.toString(), lineStyle)
    val gutterWidth = with(density) { maxOf(44.dp, widestNumber.size.width.toDp() + 20.dp) }
    val transformation = remember(scheme.primary, scheme.onSurfaceVariant) { VisualTransformation { original ->
        val result = AnnotatedString.Builder(original)
        Regex("(?m)^#{1,6} .+$|`[^`\\n]*`|\\*\\*[^*\\n]+\\*\\*|\\[[^\\]\\n]+]\\([^\\n)]+\\)").findAll(original.text).forEach {
            result.addStyle(SpanStyle(color = scheme.primary), it.range.first, it.range.last+1)
        }
        TransformedText(result.toAnnotatedString(), OffsetMapping.Identity)
    } }
    Box(Modifier.fillMaxSize().testTag("note_source_canvas")) {
        Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = gutterWidth, top = 16.dp, bottom = 40.dp, end = 20.dp)) {
            BasicTextField(field, onChange, Modifier.weight(1f).testTag("note_editor_source").focusRequester(focus).onFocusChanged { onFocus(it.isFocused) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 22.sp, color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary), visualTransformation = transformation, onTextLayout = { layout = it },
                decorationBox = { input ->
                    if (field.text.isEmpty()) Text(stringResource(Res.string.desktop_note_source_placeholder), color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp))
                    input()
                })
        }
        // A viewport-sized drawing avoids a layout/semantics node for every source line.
        // Use the editor's actual baselines so wrapped lines and font scaling stay aligned.
        Canvas(Modifier.width(gutterWidth).fillMaxHeight().testTag("note_source_gutter")) {
            val textLayout = layout ?: return@Canvas
            if (textLayout.layoutInput.text.text != field.text || textLayout.lineCount == 0) return@Canvas
            val originY = 16.dp.toPx() - scroll.value
            val first = textLayout.getLineForVerticalPosition(-originY)
            val last = textLayout.getLineForVerticalPosition(size.height - originY)
            clipRect {
                for (line in first..last) {
                    val logical = lineStarts.binarySearch(textLayout.getLineStart(line))
                    if (logical < 0) continue // Soft wrapping does not start a new source line.
                    val number = measurer.measure((logical + 1).toString(), lineStyle)
                    drawText(number, topLeft = Offset(size.width - 10.dp.toPx() - number.size.width,
                        originY + textLayout.getLineBaseline(line) - number.firstBaseline))
                }
            }
        }
        DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
internal fun DesktopNoteRenderedPage(source: String, images: Map<String, ImageBitmap>, onImage: (String) -> Unit, search: String = "",
    onTaskToggle: ((Int, Boolean) -> Unit)? = null, title: String? = null) {
    val scroll = rememberScrollState()
    // Scope plaintext to this mounted document. Source changes and leaving/locking cancel publication.
    var blocks by remember(source) { mutableStateOf<List<MarkdownBlock>>(emptyList()) }
    var visibleCount by remember(source) { mutableIntStateOf(0) }
    var prepared by remember(source) { mutableStateOf(false) }
    var showProgress by remember(source) { mutableStateOf(false) }
    val totalUnits = remember(blocks) { desktopMarkdownRenderUnits(blocks) }
    val frameBlocks = remember(blocks, visibleCount) { desktopMarkdownFrame(blocks, visibleCount) }
    val pending = !prepared || visibleCount < totalUnits
    LaunchedEffect(source, pending) {
        showProgress = false
        if (pending) { kotlinx.coroutines.delay(150); showProgress = true }
    }
    LaunchedEffect(source) {
        val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { parseMarkdown(source, desktopExtensions = true) }
        blocks = parsed
        prepared = true
        val units = desktopMarkdownRenderUnits(parsed)
        while (visibleCount < units) {
            withFrameNanos { }
            visibleCount = (visibleCount.toLong() + 32).coerceAtMost(units.toLong()).toInt()
        }
    }
    Box(Modifier.fillMaxSize().testTag("note_preview_canvas")) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                title?.let { Text(it, Modifier.testTag("note_detail_title"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold) }
                SelectionContainer {
                    MarkdownPreview(source, imageBitmaps = images, onInlineImageClick = onImage, onTaskItemToggle = onTaskToggle, searchQuery = search,
                        desktopExtensions = true, preparedBlocks = frameBlocks)
                }
                Spacer(Modifier.height(64.dp))
            }
        }
        DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        if (showProgress && pending) com.monicapass.kmp.ui.components.MonicaLoadingIndicator(
            Modifier.align(Alignment.TopEnd).padding(12.dp).size(20.dp).testTag("note_preview_preparing"),
        )
    }
}

@Composable private fun desktopMarkdownInsertLabel(action: DesktopMarkdownInsert): String = stringResource(when (action) {
    DesktopMarkdownInsert.HEADING_1 -> Res.string.desktop_note_h1; DesktopMarkdownInsert.HEADING_2 -> Res.string.desktop_note_h2; DesktopMarkdownInsert.HEADING_3 -> Res.string.desktop_note_h3
    DesktopMarkdownInsert.BOLD -> Res.string.desktop_note_bold; DesktopMarkdownInsert.ITALIC -> Res.string.desktop_note_italic; DesktopMarkdownInsert.STRIKE -> Res.string.desktop_note_strike
    DesktopMarkdownInsert.INLINE_CODE -> Res.string.desktop_note_inline_code; DesktopMarkdownInsert.CODE_BLOCK -> Res.string.desktop_note_code_block
    DesktopMarkdownInsert.LINK -> Res.string.desktop_note_link; DesktopMarkdownInsert.BULLET -> Res.string.desktop_note_bullet; DesktopMarkdownInsert.NUMBERED -> Res.string.desktop_note_numbered
    DesktopMarkdownInsert.TASK -> Res.string.desktop_note_task; DesktopMarkdownInsert.QUOTE -> Res.string.desktop_note_quote; DesktopMarkdownInsert.TABLE -> Res.string.desktop_note_table; DesktopMarkdownInsert.RULE -> Res.string.desktop_note_rule
})
