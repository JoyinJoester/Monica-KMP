package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.selectionBadgeShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TextFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class DesktopNoteView { SOURCE, READ, COMPARE }
internal enum class DesktopNoteTool { FORMAT, OUTLINE, FIND, ATTACHMENTS, PROPERTIES }
internal class DesktopNoteDocument(val key: String, id: String?, editing: Boolean) {
    var id by mutableStateOf(id)
    var editing by mutableStateOf(editing)
    var view by mutableStateOf(if (editing) DesktopNoteView.SOURCE else DesktopNoteView.READ)
    var closeRequested by mutableStateOf(false)
}
internal class DesktopNoteToolHost {
    var selected by mutableStateOf<DesktopNoteTool?>(DesktopNoteTool.OUTLINE)
    var explicitlyOpened by mutableStateOf(false)
    var panel by mutableStateOf<(@Composable (DesktopNoteTool) -> Unit)?>(null)
}
internal data class DesktopNotePaneContext(val document: DesktopNoteDocument, val tools: DesktopNoteToolHost) {
    val active get() = true
}
internal val LocalDesktopNotePane = staticCompositionLocalOf<DesktopNotePaneContext?> { null }

@Composable
internal fun RegisterDesktopNoteTools(content: @Composable (DesktopNoteTool) -> Unit) {
    val pane = LocalDesktopNotePane.current ?: return
    val current by rememberUpdatedState(content)
    val stable: @Composable (DesktopNoteTool) -> Unit = remember(pane) { { tool ->
        key(pane.document.key) {
            CompositionLocalProvider(LocalDesktopNotePane provides pane,
                LocalDesktopEditorNamespace provides "note-document-${pane.document.key}") { current(tool) }
        }
    } }
    DisposableEffect(pane.tools, pane.document.key) {
        pane.tools.panel = stable
        onDispose { if (pane.tools.panel === stable) pane.tools.panel = null }
    }
}

/** A full-page workspace for one note; source and preview may share its document. */
@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
internal fun DesktopNoteWorkspace(state: VaultAppState, modifier: Modifier = Modifier) {
    val document = remember { DesktopNoteDocument("primary", state.secondaryEditorItemId ?: state.secondaryDetailItemId, state.isSecondaryEditorOpen) }
    val embedded = LocalDesktopDetailOnly.current
    val tools = remember { DesktopNoteToolHost().apply { if (embedded) selected = null } }
    val routeId = state.secondaryEditorItemId ?: state.secondaryDetailItemId
    val routeEditing = state.isSecondaryEditorOpen
    LaunchedEffect(routeId, routeEditing) {
        if (routeId != document.id) {
            document.id = routeId; document.editing = routeEditing
            document.view = if (routeEditing) DesktopNoteView.SOURCE else DesktopNoteView.READ
        } else if (routeEditing && !document.editing) {
            document.editing = true; document.view = DesktopNoteView.SOURCE
        }
    }
    LaunchedEffect(document.editing, document.id) {
        if (document.editing && (!state.isSecondaryEditorOpen || state.secondaryEditorItemId != document.id)) state.openSecondaryEditor(document.id)
    }
    fun requestClose() { if (!state.editorSaveBusy) document.closeRequested = true }
    fun closed() { state.closeSecondaryEditor(); state.closeSecondaryDetail() }
    PlatformBackHandler { requestClose() }
    RegisterDesktopCommand(DesktopCommand.BACK, !state.editorSaveBusy) { requestClose() }
    RegisterDesktopCommand(DesktopCommand.NEW, false) { }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 32.dp) {
    BoxWithConstraints(modifier.fillMaxSize().testTag("desktop_note_workspace")) {
        val wide = maxWidth >= 1000.dp
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
        val toolWidth = 264.dp * fontScale
        val sidePanelFits = maxWidth >= toolWidth + 480.dp
        val showToolbar = document.editing && tools.selected == DesktopNoteTool.FORMAT
        val toolbarInRow = showToolbar && maxWidth >= 560.dp
        val titleWidth = if (wide) 160.dp else 96.dp
        val showPanel = !showToolbar && tools.selected != null && (sidePanelFits || tools.explicitlyOpened)
        val colors = MaterialTheme.colorScheme
        Column(Modifier.fillMaxSize().background(colors.surfaceContainer).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!embedded) {
                    NoteToolIcon(MonicaIcons.Navigation.back, stringResource(Res.string.desktop_note_back), !state.editorSaveBusy, size = 36.dp) { requestClose() }
                }
                Text(
                    stringResource(Res.string.nav_notes),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    modifier = if (toolbarInRow) Modifier.widthIn(max = titleWidth) else Modifier.weight(1f),
                )
                if (toolbarInRow) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        tools.panel?.invoke(DesktopNoteTool.FORMAT)
                    }
                }
                val views = DesktopNoteView.entries
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    views.forEachIndexed { index, view ->
                        val selectedView = document.view == view
                        val label = desktopNoteViewLabel(view)
                        val icon = when (view) {
                            DesktopNoteView.SOURCE -> MonicaIcons.Action.code
                            DesktopNoteView.READ -> MonicaIcons.Action.visibility
                            DesktopNoteView.COMPARE -> MonicaIcons.Action.grid
                        }
                        val shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            views.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        }
                        DesktopTooltip(label) {
                            ToggleButton(
                                checked = selectedView,
                                onCheckedChange = {
                                    document.view = view
                                    if (view != DesktopNoteView.READ) document.editing = true
                                },
                                shapes = shapes,
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurfaceVariant,
                                    checkedContainerColor = colors.secondaryContainer,
                                    checkedContentColor = colors.onSecondaryContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = if (wide) 14.dp else 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 38.dp).testTag("note_${document.key}_${view.name}"),
                            ) {
                                Icon(icon, if (wide) null else label, Modifier.size(18.dp))
                                if (wide) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            if (showToolbar && !toolbarInRow) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    tools.panel?.invoke(DesktopNoteTool.FORMAT)
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    Modifier.weight(1f).fillMaxHeight(),
                    shape = DesktopExpressive.identity,
                    color = colors.surfaceContainerLow,
                ) {
                    DesktopNoteDocumentPane(document, tools, state, ::closed, { document.closeRequested = false })
                }
                if (showPanel && sidePanelFits) {
                    Surface(
                        Modifier.width(toolWidth).fillMaxHeight().testTag("note_tools_panel"),
                        shape = DesktopExpressive.identity,
                        color = colors.surfaceContainerLow,
                    ) {
                    Column {
                        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                desktopNoteToolLabel(checkNotNull(tools.selected)),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                modifier = Modifier.weight(1f).testTag("note_tools_title"),
                            )
                            NoteToolIcon(MonicaIcons.Action.clear, stringResource(Res.string.desktop_note_hide_tools)) { tools.selected = null }
                        }
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.22f))
                        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) { tools.panel?.invoke(checkNotNull(tools.selected)) }
                    }
                    }
                }
                Surface(
                    Modifier.width(52.dp).align(Alignment.CenterVertically),
                    shape = RoundedCornerShape(26.dp),
                    color = colors.surfaceContainerHigh,
                    shadowElevation = 2.dp,
                ) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DesktopNoteTool.entries.forEach { tool ->
                            NoteToolIcon(desktopNoteToolIcon(tool), desktopNoteToolLabel(tool), selected = (showPanel || showToolbar) && tools.selected == tool, tag = "note_tool_${tool.name}", size = 40.dp, sideTooltip = true) {
                                tools.selected = tool.takeUnless { (showPanel || showToolbar) && tools.selected == tool }
                                tools.explicitlyOpened = tools.selected != null
                            }
                        }
                    }
                }
            }
        }
        if (showPanel && !sidePanelFits) {
            com.monicapass.kmp.ui.AdaptiveModalPanel(onDismissRequest = { tools.selected = null }) {
                Column(Modifier.fillMaxWidth().heightIn(min = 240.dp).testTag("note_tools_panel")) {
                    Text(desktopNoteToolLabel(checkNotNull(tools.selected)),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp).testTag("note_tools_title"))
                    Box(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                        tools.panel?.invoke(checkNotNull(tools.selected))
                    }
                }
            }
        }
    }
    }

}

@Composable
private fun DesktopNoteDocumentPane(document: DesktopNoteDocument, tools: DesktopNoteToolHost, state: VaultAppState,
    onClosed: () -> Unit, onCloseRejected: () -> Unit) {
    val item = document.id?.let { id -> state.secureItems.firstOrNull { it.id == id && !it.isDeleted && it.itemType == VaultSecureItemType.NOTE } }
    val context = remember(document, tools) { DesktopNotePaneContext(document, tools) }
    CompositionLocalProvider(LocalDesktopNotePane provides context, LocalDesktopEditorNamespace provides "note-document-${document.key}") {
        Column(Modifier.fillMaxSize().testTag("note_pane_${document.key}")) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (document.editing) NoteEditor(item, document.id != null, state, state::createItemId,
                    onBack = onClosed, onSave = { }, onSaveAndStay = { }, saveInPlace = { updated, done ->
                        state.saveSecureItem(updated, closeEditorAfterSave = false, updateEditorRoute = false) { succeeded ->
                            if (succeeded) document.id = updated.id
                            done(succeeded)
                        }
                    }, closeRequested = document.closeRequested, onCloseRejected = onCloseRejected)
                else if (item != null) {
                    val access = remember(item, state) { state.createSecureItemAttachmentDetailAccess(item) }
                    DisposableEffect(access) { onDispose { access.close() } }
                    LaunchedEffect(document.closeRequested) { if (document.closeRequested) onClosed() }
                    NoteDetailContent(item, state.isUnlocked, access::read, { id -> state.exportSecureItemImage(item.id, id) }, onClosed,
                        onEdit = { document.editing = true; document.view = DesktopNoteView.SOURCE },
                        onSend = if (state.canStartNoteSend && !state.editorSaveBusy) ({ state.startNoteSend(item) }) else null,
                        onTaskToggle = { index, checked -> toggleNoteTaskLine(item.note!!.content, index, checked)?.let { updated ->
                            state.saveSecureItem(item.copy(note = item.note!!.copy(content = updated)), false, false)
                        } },
                        attachmentIsCurrent = { access.isCurrent }, onSaveAttachment = access::export, attachmentOwnerKey = access)
                } else {
                    Text(stringResource(Res.string.desktop_note_unavailable), Modifier.padding(24.dp))
                    LaunchedEffect(document.closeRequested) { if (document.closeRequested) onClosed() }
                }
            }
        }
    }
}

@Composable
internal fun DesktopNoteSplit(horizontal: Boolean, ratio: Float, onRatio: (Float) -> Unit, tag: String,
    first: @Composable () -> Unit, second: @Composable () -> Unit) {
    var paneSize by remember { mutableStateOf(IntSize.Zero) }
    val currentRatio by rememberUpdatedState(ratio)
    val currentOnRatio by rememberUpdatedState(onRatio)
    val divider = Modifier.testTag("${tag}_handle").desktopResizeCursor(horizontal).pointerInput(horizontal) {
        var dragRatio = 0f
        detectDragGestures(onDragStart = { dragRatio = currentRatio }) { change, amount ->
            change.consume()
            val available = if (horizontal) paneSize.width - size.width else paneSize.height - size.height
            if (available > 0) {
                val delta = if (horizontal) amount.x else amount.y
                dragRatio = (dragRatio + delta / available).coerceIn(.22f, .78f)
                currentOnRatio(dragRatio)
            }
        }
    }
    if (horizontal) Row(Modifier.fillMaxSize().testTag(tag).onSizeChanged { paneSize = it }) {
        Box(Modifier.weight(ratio).fillMaxHeight()) { first() }
        Box(divider.width(8.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(4.dp).height(40.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Box(Modifier.weight(1f-ratio).fillMaxHeight()) { second() }
    } else Column(Modifier.fillMaxSize().testTag(tag).onSizeChanged { paneSize = it }) {
        Box(Modifier.weight(ratio).fillMaxWidth()) { first() }
        Box(divider.height(8.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.height(4.dp).width(40.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Box(Modifier.weight(1f-ratio).fillMaxWidth()) { second() }
    }
}

@Composable internal fun desktopNoteViewLabel(view: DesktopNoteView): String = stringResource(when (view) {
    DesktopNoteView.SOURCE -> Res.string.desktop_note_source; DesktopNoteView.READ -> Res.string.desktop_note_read; DesktopNoteView.COMPARE -> Res.string.desktop_note_compare
})
internal fun desktopNoteToolIcon(tool: DesktopNoteTool) = when (tool) {
    DesktopNoteTool.FORMAT -> Icons.Default.TextFormat
    DesktopNoteTool.OUTLINE -> MonicaIcons.Action.list
    DesktopNoteTool.FIND -> MonicaIcons.Action.search
    DesktopNoteTool.ATTACHMENTS -> MonicaIcons.Action.image
    DesktopNoteTool.PROPERTIES -> MonicaIcons.Navigation.settings
}

@Composable internal fun desktopNoteToolLabel(tool: DesktopNoteTool): String = stringResource(when (tool) {
    DesktopNoteTool.FORMAT -> Res.string.desktop_note_format; DesktopNoteTool.OUTLINE -> Res.string.desktop_note_outline
    DesktopNoteTool.FIND -> Res.string.desktop_note_find; DesktopNoteTool.ATTACHMENTS -> Res.string.desktop_note_attachments; DesktopNoteTool.PROPERTIES -> Res.string.desktop_note_properties
})
@Composable internal fun NoteToolIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true,
    selected: Boolean = false, tag: String = "", size: androidx.compose.ui.unit.Dp = 32.dp, showLabel: Boolean = false,
    sideTooltip: Boolean = false, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    DesktopTooltip(label, beside = sideTooltip) {
        Surface((if (showLabel) Modifier.heightIn(min = size) else Modifier.size(size)).then(if (tag.isEmpty()) Modifier else Modifier.testTag(tag))
            .clickable(enabled = enabled, interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick),
            shape = if (sideTooltip && !showLabel) selectionBadgeShape(selected) else RoundedCornerShape(if (selected) 16.dp else size / 2),
            color = if (selected && sideTooltip) MaterialTheme.colorScheme.primary
                else if (selected) MaterialTheme.colorScheme.secondaryContainer else if (enabled && (hovered || focused))
                MaterialTheme.colorScheme.surfaceContainerHighest else androidx.compose.ui.graphics.Color.Transparent) {
            Row(Modifier.then(if (showLabel) Modifier.padding(horizontal = 12.dp) else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(icon, if (showLabel) null else label, Modifier.size(18.dp), tint = if (!enabled) MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
                    else if (selected && sideTooltip) MaterialTheme.colorScheme.onPrimary
                    else if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                if (showLabel) Text(label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
