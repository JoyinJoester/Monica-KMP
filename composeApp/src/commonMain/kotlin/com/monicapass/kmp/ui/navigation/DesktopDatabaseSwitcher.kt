package com.monicapass.kmp.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.monicapass.kmp.presentation.PasswordSourceFilter
import com.monicapass.kmp.presentation.ProviderWorkspaceState.SourceTile
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalAppResumed
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private const val MaxVisibleSources = 5
internal enum class DatabasePanelMode { Closed, Browse, Sorting }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopDatabaseSwitcher(
    state: VaultAppState,
    current: VaultDestination,
    compact: Boolean,
    mode: DatabasePanelMode,
    onModeChange: (DatabasePanelMode) -> Unit,
    onLeaveEditor: () -> Unit,
) {
    val expanded = mode != DatabasePanelMode.Closed
    val tiles = state.providers.sourceTiles()
    val key = when (current) {
        VaultDestination.PASSWORDS -> state.selectedPasswordSourceKey
            ?: "local".takeIf { state.selectedPasswordSource == PasswordSourceFilter.LOCAL }
        VaultDestination.NOTES, VaultDestination.WALLET, VaultDestination.AUTHENTICATOR,
        VaultDestination.PASSKEY, VaultDestination.STEAM -> state.secondarySourceKey(current)
        else -> state.unifiedVaultSource
    }
    val tile = tiles.firstOrNull { it.key == key }
    val icon = databaseIcon(key, tile?.open == false)
    val title = when {
        key == "local" -> stringResource(Res.string.category_selection_menu_local_database)
        tile != null -> tile.name
        key != null -> stringResource(Res.string.kmp_filter_source_changed)
        else -> stringResource(Res.string.password_picker_all_databases)
    }
    val label = stringResource(Res.string.database_source_label)
    val enabled = state.isUnlocked && !state.editorSaveBusy && !state.isBusy && !state.exchangeBusy &&
        !state.providers.busy && !state.providers.mdbx.busy && !state.settingsConnectionsBusy
    val colors = MaterialTheme.colorScheme
    val motion = desktopMotionEnabled() && !state.reduceAnimations
    val disclosure by animateFloatAsState(
        if (expanded) 1f else 0f,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "DatabaseDisclosure",
    )
    val progress = disclosure.coerceIn(0f, 1f)
    val panelColor = if (colors.surface.luminance() < .5f) colors.surfaceContainerHighest else colors.surfaceContainerLowest
    val medallion = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie7Sided) }
    val panelShape = RoundedCornerShape(16.dp + 4.dp * progress)
    val toggle = remember { FocusRequester() }
    val toggleLabel = stringResource(if (expanded) Res.string.collapse else Res.string.expand)
    fun dismiss() { onModeChange(DatabasePanelMode.Closed) }
    fun switchTo(source: String?, kind: PasswordSourceFilter) {
        onLeaveEditor()
        state.selectDesktopDatabase(source, kind)
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(panelShape)
            .background(lerp(colors.surfaceContainerHigh, panelColor, progress))
            .onKeyEvent {
                if (!expanded || it.key != Key.Escape || it.type != KeyEventType.KeyDown) return@onKeyEvent false
                toggle.requestFocus()
                if (mode == DatabasePanelMode.Sorting) onModeChange(DatabasePanelMode.Browse) else dismiss()
                true
            },
    ) {
        DesktopTooltip("$label · $title", beside = true) {
            Surface(
                onClick = { toggle.requestFocus(); if (expanded) dismiss() else onModeChange(DatabasePanelMode.Browse) },
                enabled = enabled || expanded,
                modifier = Modifier.fillMaxWidth().focusRequester(toggle).testTag("sidebar-database").semantics {
                    contentDescription = "$label · $title"
                    stateDescription = toggleLabel
                },
                color = Color.Transparent,
                shape = panelShape,
            ) {
                Row(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = if (compact) 0.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (compact) Arrangement.Center else Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(32.dp).drawWithCache {
                            val path = medallion.toPath(progress)
                            val side = size.minDimension
                            path.transform(Matrix().apply { scale(side, side) })
                            path.translate(size.center - path.getBounds().center)
                            onDrawBehind { drawPath(path, colors.primary) }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, Modifier.size(18.dp), tint = colors.onPrimary)
                    }
                    if (!compact) {
                        Text(title, Modifier.weight(1f).testTag("sidebar-database-name"), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Icon(
                            MonicaIcons.Action.expandMore, null,
                            Modifier.size(24.dp).background(
                                lerp(colors.surfaceContainerHighest, colors.secondaryContainer, progress),
                                RoundedCornerShape(8.dp + 4.dp * progress),
                            ).padding(3.dp).rotate(disclosure * 180f),
                            tint = lerp(colors.onSurfaceVariant, colors.onSecondaryContainer, progress),
                        )
                    }
                }
            }
        }
        // A new session must dispose the previous list immediately, even mid-transition.
        key(state.desktopSessionVersion, state.isUnlocked) {
            AnimatedVisibility(
                visible = expanded && state.isUnlocked,
                enter = if (motion) expandVertically(MaterialTheme.motionScheme.defaultEffectsSpec(), Alignment.Top) +
                    fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) else EnterTransition.None,
                exit = if (motion) shrinkVertically(MaterialTheme.motionScheme.fastEffectsSpec(), Alignment.Top) +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) else ExitTransition.None,
            ) {
                val select = databaseSelectionHandler(state, ::dismiss)
                // Keep the outgoing layout during the fold, without keeping a second interactive list.
                var lastOpenMode by remember { mutableStateOf(mode) }
                if (expanded) SideEffect { lastOpenMode = mode }
                DatabasePanel(
                    state, tiles, key, enabled = enabled && expanded,
                    sorting = (if (expanded) mode else lastOpenMode) == DatabasePanelMode.Sorting,
                    onSort = { onModeChange(if (it) DatabasePanelMode.Sorting else DatabasePanelMode.Browse) },
                    motion = motion,
                    onSelect = { source ->
                        select {
                            when (source) {
                                null -> switchTo(null, PasswordSourceFilter.ALL)
                                "local" -> switchTo("local", PasswordSourceFilter.LOCAL)
                                else -> {
                                    val target = tiles.first { it.key == source }
                                    val apply = { switchTo(source, PasswordSourceFilter.valueOf(target.kind.name)) }
                                    if (target.open) apply() else requestOpenProviderSource(state, target, onOpened = apply)
                                }
                            }
                        }
                    },
                    onManage = { dismiss(); requestOpenProviderManager(state) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DatabasePanel(
    state: VaultAppState,
    tiles: List<SourceTile>,
    selectedKey: String?,
    enabled: Boolean,
    sorting: Boolean,
    onSort: (Boolean) -> Unit,
    motion: Boolean,
    onSelect: (String?) -> Unit,
    onManage: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val all = stringResource(Res.string.password_picker_all_databases)
    val local = stringResource(Res.string.category_selection_menu_local_database)
    val choices = remember(tiles, query, sorting, all, local) {
        buildList {
            if (!sorting) {
                add(DatabaseChoice(null, all))
                add(DatabaseChoice("local", local))
            }
            tiles.forEach { add(DatabaseChoice(it.key, it.name, locked = !it.open)) }
        }.filter { filterTextMatches(it.title, query) }
    }
    val list = key(sorting) { rememberLazyListState() }
    val resize = if (motion) Modifier.animateContentSize(MaterialTheme.motionScheme.defaultEffectsSpec()) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("sidebar-database-menu").then(resize)) {
        // Leave room for at least one navigation row and the pinned Settings action on short windows.
        Column(Modifier.heightIn(max = (maxHeight - 124.dp).coerceAtLeast(132.dp)).padding(horizontal = 5.dp)) {
            if (tiles.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!sorting) {
                        DesktopToolbarSearch(
                            query, { query = it }, stringResource(Res.string.search), wide = false,
                            modifier = Modifier.weight(1f), searchTag = "sidebar-database-search", clearTag = "sidebar-database-clear",
                            registerShortcut = false, backEnabled = query.isNotEmpty(), enabled = enabled,
                        )
                    } else {
                        Text(stringResource(Res.string.desktop_drag_reorder), Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (tiles.size > 1 || sorting) {
                        FilledTonalIconButton(
                            onClick = { query = ""; onSort(!sorting) },
                            modifier = Modifier.size(DesktopToolbarControlSize).testTag("sidebar-database-sort"),
                            shape = DesktopToolbarControlShape, enabled = enabled,
                        ) {
                            Icon(if (sorting) MonicaIcons.Action.check else MonicaIcons.Action.edit,
                                stringResource(if (sorting) Res.string.dock_done else Res.string.ux_edit_layout), Modifier.size(20.dp))
                        }
                    }
                }
            }
            val rowHeight = with(LocalDensity.current) {
                maxOf(36.dp, MaterialTheme.typography.bodyMedium.lineHeight.toDp() + 12.dp) + if (sorting) 12.dp else 0.dp
            }
            val rowLimit = if (choices.isEmpty()) 2 else minOf(choices.size, MaxVisibleSources)
            BoxWithConstraints(Modifier.weight(1f, fill = false).heightIn(max = rowHeight * rowLimit)) {
                val visibleRows = (maxHeight / rowHeight).toInt().coerceIn(1, MaxVisibleSources)
                LaunchedEffect(query, sorting, visibleRows) {
                    val index = if (query.isBlank()) choices.indexOfFirst { it.key == selectedKey } else 0
                    // Schedule positioning with the new rows, without re-entering the current measure pass.
                    list.requestScrollToItem((index - visibleRows + 1).coerceAtLeast(0))
                }
                val row = Modifier.fillMaxWidth().height(rowHeight)
                    .padding(end = if (choices.size > visibleRows) 12.dp else 0.dp)
                if (sorting) {
                    SortableDatabaseList(state, tiles, list, row, enabled, motion)
                } else LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxWidth().selectableGroup().testTag("sidebar-database-scroll"),
                ) {
                    if (choices.isEmpty()) item { FilterEmptyResults() }
                    items(choices, key = { it.key ?: "all" }) { item ->
                        DatabaseRow(item, row, selectedKey == item.key, enabled) { onSelect(item.key) }
                    }
                }
                DesktopListScrollbar(list, Modifier.align(Alignment.CenterEnd).matchParentSize().wrapContentWidth(Alignment.End))
            }
            if (state.providers.available && !sorting) {
                DesktopTooltip(stringResource(Res.string.providers_title), beside = true) {
                    TextButton(
                        onClick = onManage, enabled = enabled,
                        modifier = Modifier.fillMaxWidth().height(36.dp).testTag("sidebar-source-manage"),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(MonicaIcons.Settings.tune, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.local_settings_manage), Modifier.weight(1f), maxLines = 1,
                            style = MaterialTheme.typography.labelLarge, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else Spacer(Modifier.height(5.dp))
        }
    }
}

@Composable
private fun SortableDatabaseList(
    state: VaultAppState,
    tiles: List<SourceTile>,
    list: LazyListState,
    row: Modifier,
    enabled: Boolean,
    motion: Boolean,
) {
    val session = state.desktopSessionVersion
    val resumed = LocalAppResumed.current
    val saved = remember(tiles) { tiles.map { it.key } }
    val sources = remember(tiles) { tiles.associateBy { it.key } }
    var order by remember(saved) { mutableStateOf(saved) }
    var dragged by remember(saved, enabled, resumed) { mutableStateOf<String?>(null) }
    val interactions = remember(saved, enabled, resumed) { MutableInteractionSource() }
    val canDrag = enabled && resumed && saved.size > 1
    val up = stringResource(Res.string.move_up)
    val down = stringResource(Res.string.move_down)
    fun move(source: String, destination: Int): Boolean {
        if (!canDrag || !state.isUnlocked || state.desktopSessionVersion != session || state.providers.busy ||
            destination !in saved.indices || saved[destination] == source) return false
        state.providers.reorderSourceTiles(saved, source, saved[destination])
        return true
    }
    // Only a completed drag commits. A cancelled gesture or a new source snapshot discards the preview.
    LaunchedEffect(interactions) {
        if (!state.providers.busy) order = saved
        interactions.interactions.collect { event ->
            when (event) {
                is DragInteraction.Cancel -> { dragged = null; order = saved }
                is DragInteraction.Stop -> {
                    val source = dragged
                    dragged = null
                    if (source == null || !move(source, order.indexOf(source))) order = saved
                }
                else -> Unit
            }
        }
    }
    val reorder = rememberReorderableLazyListState(list, scrollThreshold = 32.dp) { from, to ->
        if (canDrag && from.key == dragged) {
            val start = order.indexOf(from.key)
            val end = order.indexOf(to.key)
            if (start >= 0 && end >= 0) order = order.toMutableList().apply { add(end, removeAt(start)) }
        }
    }
    var viewport by remember { mutableStateOf(IntRect.Zero) }
    LazyColumn(
        state = list, userScrollEnabled = !reorder.isAnyItemDragging,
        modifier = Modifier.fillMaxWidth().testTag("sidebar-database-scroll")
            .onLayoutRectChanged(0, 0) { viewport = it.boundsInRoot },
    ) {
        itemsIndexed(order, key = { _, source -> source }) { index, source ->
            val tile = sources.getValue(source)
            ReorderableItem(reorder, key = source, enabled = canDrag,
                animateItemModifier = if (motion) Modifier.animateItem() else Modifier) { dragging ->
                val colors = MaterialTheme.colorScheme
                val shape = RoundedCornerShape(
                    topStart = if (dragging || index == 0) 16.dp else 5.dp,
                    topEnd = if (dragging || index == 0) 16.dp else 5.dp,
                    bottomStart = if (dragging || index == order.lastIndex) 16.dp else 5.dp,
                    bottomEnd = if (dragging || index == order.lastIndex) 16.dp else 5.dp,
                )
                // Keep the label in view without moving the handle away from the auto-scroll zone.
                var bounds by remember { mutableStateOf(IntRect.Zero) }
                Box(Modifier.onLayoutRectChanged(0, 0) { bounds = it.boundsInRoot }) {
                    val keepVisible = if (!dragging) Modifier else Modifier.graphicsLayer {
                        if (bounds.height > 0 && viewport.height >= bounds.height) {
                            val top = bounds.top.coerceIn(viewport.top, viewport.bottom - bounds.height)
                            translationY = (top - bounds.top).toFloat()
                        }
                    }
                    Row(
                        row.then(keepVisible).padding(vertical = 1.dp).clip(shape)
                            .background(if (dragging) colors.primaryContainer else colors.surfaceContainer)
                            .testTag("sidebar-reorder-$source")
                            .pointerHoverIcon(if (canDrag) PointerIcon.Hand else PointerIcon.Default)
                            .draggableHandle(enabled = canDrag, interactionSource = interactions, onDragStarted = { dragged = source })
                            .semantics(mergeDescendants = true) {
                                if (canDrag && dragged == null) customActions = buildList {
                                    if (index > 0) add(CustomAccessibilityAction(up) { move(source, index - 1) })
                                    if (index < order.lastIndex) add(CustomAccessibilityAction(down) { move(source, index + 1) })
                                }
                            }.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val tint = if (dragging) colors.onPrimaryContainer else colors.onSurfaceVariant
                        Icon(databaseIcon(source, !tile.open), null, Modifier.size(18.dp), tint = tint)
                        Text(tile.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            color = if (dragging) colors.onPrimaryContainer else colors.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.DragHandle, stringResource(Res.string.desktop_drag_reorder),
                            Modifier.size(22.dp), tint = tint)
                    }
                }
            }
        }
    }
}

private data class DatabaseChoice(val key: String?, val title: String, val locked: Boolean = false)

private fun databaseIcon(key: String?, locked: Boolean) = when {
    key == null -> MonicaIcons.Action.grid
    key == "local" -> MonicaIcons.Settings.storage
    locked -> MonicaIcons.Navigation.passwords
    else -> MonicaIcons.Action.folder
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DatabaseRow(item: DatabaseChoice, modifier: Modifier, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val unlock = if (item.locked) stringResource(Res.string.unlock) else null
    DesktopTooltip(if (unlock == null) item.title else "${item.title} · $unlock", beside = true) {
        Row(
            modifier.padding(vertical = 1.dp).clip(RoundedCornerShape(if (selected) 50 else 30))
                .background(if (selected) colors.primaryContainer else Color.Transparent)
                .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .testTag("sidebar-source-${item.key ?: "all"}").padding(start = 5.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val badge = if (item.locked) MaterialShapes.Circle else MaterialShapes.Cookie6Sided
            Icon(databaseIcon(item.key, item.locked), unlock,
                Modifier.size(24.dp).background(when {
                    selected -> Color.Transparent
                    item.locked -> colors.surfaceContainerHigh
                    else -> colors.secondaryContainer
                }, badge.toShape()).padding(4.dp),
                tint = when {
                    selected -> colors.onPrimaryContainer
                    item.locked -> colors.onSurfaceVariant
                    else -> colors.onSecondaryContainer
                })
            Text(item.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (selected) Icon(MonicaIcons.Action.check, null,
                Modifier.size(18.dp).background(colors.primary, RoundedCornerShape(50)).padding(2.dp), tint = colors.onPrimary)
        }
    }
}
