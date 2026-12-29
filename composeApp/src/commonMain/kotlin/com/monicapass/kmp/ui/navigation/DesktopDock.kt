package com.monicapass.kmp.ui.navigation

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopItemContextMenu
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopMenuAction
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalAppResumed
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.*

private const val HiddenDivider = "dock-hidden-divider"

/**
 * Compact, borderless M3 Expressive desktop sidebar inspired by 1Password and Chrome vertical tabs.
 * Auto-compacts to a slim icon rail on narrower desktop windows and supports manual collapse,
 * drag-and-drop reordering, visibility toggling, and pinned Settings.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopDock(
    state: VaultAppState,
    onSelect: (VaultDestination) -> Unit,
    current: VaultDestination = state.currentDestination,
    onLeaveEditor: () -> Unit = {},
    canExpand: Boolean = true,
    collapsed: Boolean = false,
    onToggleCollapsed: (() -> Unit)? = null,
    onToolbox: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val interactions = remember { MutableInteractionSource() }
    val focus = remember { FocusRequester() }
    val resumed = LocalAppResumed.current
    val currentResumed by rememberUpdatedState(resumed)
    val editLabel = stringResource(Res.string.dock_edit)
    val doneLabel = stringResource(Res.string.dock_done)
    val hideLabel = stringResource(Res.string.dock_hide)
    val addLabel = stringResource(Res.string.dock_add)
    val upLabel = stringResource(Res.string.bottom_nav_move_up)
    val downLabel = stringResource(Res.string.bottom_nav_move_down)
    val failureLabel = stringResource(Res.string.save_failed)
    var editing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var invalidated by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var localCollapsed by rememberSaveable { mutableStateOf(collapsed) }
    val effectiveCollapsed = if (onToggleCollapsed != null) collapsed else localCollapsed
    val toggleCollapse = onToggleCollapsed ?: { localCollapsed = !localCollapsed }
    var databaseMode by remember(state.desktopSessionVersion, state.isUnlocked, current, editing, resumed) {
        mutableStateOf(DatabasePanelMode.Closed)
    }
    val databaseExpanded = databaseMode != DatabasePanelMode.Closed

    val motion = desktopMotionEnabled() && !state.reduceAnimations
    val expandedWidth = 208.dp + 104.dp * (LocalDensity.current.fontScale - 1f).coerceIn(0f, 0.5f)
    // Borrow the full width while picking a database without changing the user's rail preference.
    val targetExpanded = databaseExpanded || (canExpand && !effectiveCollapsed)
    val targetWidth = when {
        databaseMode == DatabasePanelMode.Sorting -> expandedWidth + 88.dp
        targetExpanded -> expandedWidth
        else -> DESKTOP_SIDEBAR_COMPACT_WIDTH
    }
    // A viewport breakpoint must update the split layout in the very first frame.
    val sidebarWidth by key(canExpand) {
        animateDpAsState(
            targetValue = targetWidth,
            animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
            label = "DesktopSidebarWidth",
        )
    }
    val showExpandedContent = sidebarWidth >= 132.dp

    fun savedSlots(): List<String> {
        val order = (state.navigationDestinationOrder + state.visibleDestinations).distinct().filterNot { it == VaultDestination.SETTINGS }
        return order.filter { it in state.visibleDestinations }.map { it.name } + HiddenDivider +
            order.filterNot { it in state.visibleDestinations }.map { it.name }
    }
    var slots by remember { mutableStateOf(savedSlots()) }
    var dragBase by remember { mutableStateOf(emptyList<String>()) }
    var dragSession by remember { mutableLongStateOf(-1L) }
    fun restore() { slots = savedSlots() }
    fun startEdit() { restore(); editing = true; failed = false }
    fun finish() { invalidated = true; dragging = false; restore(); editing = false }
    fun persist(next: List<String>) {
        if (saving || !state.isUnlocked || !currentResumed || next.indexOf(HiddenDivider) < 1) { restore(); return }
        val order = next.filterNot { it == HiddenDivider }.map(VaultDestination::valueOf)
        val visible = next.takeWhile { it != HiddenDivider }.map(VaultDestination::valueOf)
        // The clicked item can disappear before a fast save produces a frame.
        if (editing) focus.requestFocus()
        saving = true
        failed = false
        scope.launch {
            try { failed = !state.applyNavigationSettings(order, visible, keepCurrentDestination = true) }
            finally { restore(); saving = false }
        }
    }
    fun setVisible(destination: VaultDestination, show: Boolean) {
        if (dragging || saving) return
        val next = savedSlots().toMutableList()
        next.remove(destination.name)
        next.add(if (show) next.indexOf(HiddenDivider) else next.indexOf(HiddenDivider) + 1, destination.name)
        persist(next)
    }
    LaunchedEffect(editing) { if (editing) focus.requestFocus() }
    LaunchedEffect(state.desktopSessionVersion, resumed, state.navigationDestinationOrder, state.visibleDestinations) {
        if (!resumed || !state.isUnlocked || (dragging && (dragSession != state.desktopSessionVersion || dragBase != savedSlots()))) {
            invalidated = true
            dragging = false
            restore()
            if (!resumed || !state.isUnlocked) editing = false
        } else if (!dragging && !saving) restore()
    }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Cancel -> { invalidated = true; dragging = false; restore() }
                is DragInteraction.Stop -> {
                    dragging = false
                    if (!invalidated && currentResumed && state.isUnlocked && dragSession == state.desktopSessionVersion &&
                        dragBase == savedSlots() && slots != dragBase) persist(slots)
                    else restore()
                }
                else -> Unit
            }
        }
    }
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        if (!saving && !invalidated && from.key != HiddenDivider) {
            val fromIndex = slots.indexOf(from.key)
            val toIndex = slots.indexOf(to.key)
            if (fromIndex >= 0 && toIndex >= 0) {
                val next = slots.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
                if (next.indexOf(HiddenDivider) > 0) slots = next
            }
        }
    }
    val editAction = DesktopMenuAction(if (editing) doneLabel else editLabel, MonicaIcons.Action.edit,
        enabled = !saving, action = { if (editing) finish() else startEdit() })
    val visibleOrder = state.visibleDestinations.filterNot { it == VaultDestination.SETTINGS }
    val colors = MaterialTheme.colorScheme

    DesktopItemContextMenu(listOf(editAction)) {
        Surface(color = colors.surfaceContainer) {
            Column(
                modifier = Modifier
                    .width(sidebarWidth)
                    .fillMaxHeight()
                    .clipToBounds()
                    .testTag("desktop_dock")
                    .focusRequester(focus)
                    .onPreviewKeyEvent {
                        if (editing && it.type == KeyEventType.KeyDown && it.key == Key.Escape && !saving) { finish(); true } else false
                    }
                    .focusable(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DesktopSidebarHeader(
                    expanded = showExpandedContent,
                    editing = editing,
                    saving = saving,
                    canToggleCollapse = canExpand,
                    editLabel = editLabel,
                    doneLabel = doneLabel,
                    onStartEdit = ::startEdit,
                    onFinishEdit = ::finish,
                    onToggleCollapse = {
                        if (!databaseExpanded || !effectiveCollapsed) toggleCollapse()
                        databaseMode = DatabasePanelMode.Closed
                    },
                )
                if (!editing) {
                    DesktopDatabaseSwitcher(
                        state, current, compact = !showExpandedContent,
                        mode = databaseMode, onModeChange = { databaseMode = it },
                        onLeaveEditor = onLeaveEditor,
                    )
                }
                if (saving) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("dock_saving"),
                    )
                }
                if (failed) {
                    Text(
                        text = failureLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("dock_save_error"),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.error,
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = list,
                        modifier = Modifier.fillMaxSize().selectableGroup().testTag("dock_list"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        userScrollEnabled = !reorder.isAnyItemDragging,
                    ) {
                        items(if (editing) slots else visibleOrder.map { it.name }, key = { it }) { token ->
                            ReorderableItem(reorder, key = token, enabled = editing && !saving) { isDragging ->
                                if (token == HiddenDivider) {
                                    DesktopSidebarHiddenDivider(
                                        expanded = showExpandedContent,
                                        isEmpty = slots.last() == HiddenDivider,
                                        modifier = Modifier.testTag("dock_hidden_divider"),
                                    )
                                } else {
                                    val destination = VaultDestination.valueOf(token)
                                    val item = localDestinationItems(listOf(destination)).single()
                                    val shown = if (editing) slots.indexOf(token) < slots.indexOf(HiddenDivider) else true
                                    val canHide = shown && slots.indexOf(HiddenDivider) > 1
                                    val index = slots.indexOf(token)
                                    val shortcutIndex = visibleOrder.indexOf(destination)
                                    val shortcut = if (shown && shortcutIndex >= 0) {
                                        DesktopCommand.destinations.getOrNull(shortcutIndex)?.shortcut
                                    } else null
                                    val visibilityAction = DesktopMenuAction(
                                        if (shown) hideLabel else addLabel,
                                        if (shown) MonicaIcons.Action.clear else MonicaIcons.Action.add,
                                        enabled = !saving && !dragging && (!shown || canHide),
                                        action = { setVisible(destination, !shown) },
                                    )
                                    val moveActions = if (!editing) emptyList() else listOf(-1 to upLabel, 1 to downLabel).map { (delta, label) ->
                                        DesktopMenuAction(
                                            label,
                                            enabled = !saving && !dragging && index + delta in slots.indices &&
                                                !(shown && !canHide && slots.getOrNull(index + delta) == HiddenDivider),
                                            action = {
                                                persist(slots.toMutableList().apply { add(index + delta, removeAt(index)) })
                                            },
                                        )
                                    }
                                    DesktopItemContextMenu(listOf(editAction, visibilityAction) + moveActions) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("dock_item_$token")
                                                .then(
                                                    if (editing) Modifier.draggableHandle(
                                                        enabled = !saving,
                                                        interactionSource = interactions,
                                                        onDragStarted = {
                                                            dragBase = savedSlots(); dragSession = state.desktopSessionVersion
                                                            invalidated = false; dragging = true; failed = false
                                                        },
                                                    ) else Modifier,
                                                )
                                                .semantics {
                                                    if (editing) customActions = (listOf(visibilityAction) + moveActions)
                                                        .filter { it.available }
                                                        .map { CustomAccessibilityAction(it.label) { it.action(); true } }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            DesktopSidebarItem(
                                                item = item,
                                                current = current,
                                                shown = shown,
                                                expanded = showExpandedContent,
                                                editing = editing,
                                                isDragging = isDragging,
                                                shortcut = shortcut,
                                                modifier = Modifier.testTag(if (isDragging) "dock_drag_active" else "dock_icon_$token"),
                                                enabled = !saving,
                                                onClick = { if (!editing) onSelect(destination) },
                                            )
                                            if (editing && shown) {
                                                SidebarEditActionButton(
                                                    icon = MonicaIcons.Action.clear,
                                                    contentDescription = stringResource(Res.string.dock_hide_item, stringResource(item.fullLabel)),
                                                    enabled = !saving && !dragging && canHide,
                                                    onClick = { setVisible(destination, false) },
                                                    modifier = Modifier
                                                        .align(if (showExpandedContent) Alignment.CenterEnd else Alignment.TopEnd)
                                                        .padding(end = if (showExpandedContent) 6.dp else 0.dp)
                                                        .testTag("dock_hide_$token"),
                                                )
                                            } else if (editing && !shown && showExpandedContent) {
                                                SidebarEditActionButton(
                                                    icon = MonicaIcons.Action.add,
                                                    contentDescription = addLabel,
                                                    enabled = !saving && !dragging,
                                                    onClick = { setVisible(destination, true) },
                                                    modifier = Modifier
                                                        .align(Alignment.CenterEnd)
                                                        .padding(end = 6.dp)
                                                        .testTag("dock_add_$token"),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    DesktopListScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    color = colors.outlineVariant.copy(alpha = 0.22f),
                )
                Column(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (onToolbox != null) {
                        DesktopSidebarButton(
                            fullLabel = stringResource(Res.string.plugin_toolbox),
                            icon = Icons.Default.Extension,
                            expanded = showExpandedContent,
                            modifier = Modifier.testTag("dock_toolbox"),
                            enabled = !saving && !editing,
                            onClick = onToolbox,
                        )
                    }
                    DesktopSidebarItem(
                        item = localDestinationItems(listOf(VaultDestination.SETTINGS)).single(),
                        current = current,
                        shown = true,
                        expanded = showExpandedContent,
                        editing = false,
                        isDragging = false,
                        shortcut = DesktopCommand.SETTINGS.shortcut,
                        modifier = Modifier.testTag("dock_settings"),
                        enabled = !saving,
                        onClick = { finish(); onSelect(VaultDestination.SETTINGS) },
                    )
                }
            }
        }
    }
}
