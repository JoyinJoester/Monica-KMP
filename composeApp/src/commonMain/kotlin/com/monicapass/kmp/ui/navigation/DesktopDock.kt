package com.monicapass.kmp.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.DesktopItemContextMenu
import com.monicapass.kmp.ui.desktop.DesktopMenuAction
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopFeedback
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalAppResumed
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.*

private const val HiddenDivider = "dock-hidden-divider"
internal val DESKTOP_DOCK_COLLAPSED_WIDTH = 80.dp
internal val DESKTOP_DOCK_EXPANDED_WIDTH = 208.dp

/** The divider is a reorder target, never a drag source. Settings stays outside the list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopDock(
    state: VaultAppState,
    onSelect: (VaultDestination) -> Unit,
    current: VaultDestination = state.currentDestination,
    railExpanded: Boolean = false,
    onToggleRailExpanded: (() -> Unit)? = null,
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
    fun savedSlots(): List<String> {
        val order = (state.navigationDestinationOrder + state.visibleDestinations).distinct().filterNot { it == VaultDestination.SETTINGS }
        return order.filter { it in state.visibleDestinations }.map { it.name } + HiddenDivider +
            order.filterNot { it in state.visibleDestinations }.map { it.name }
    }
    var slots by remember { mutableStateOf(savedSlots()) }
    var dragBase by remember { mutableStateOf(emptyList<String>()) }
    var dragSession by remember { mutableLongStateOf(-1L) }
    fun restore() { slots = savedSlots() }
    fun finish() { invalidated = true; dragging = false; restore(); editing = false }
    fun persist(next: List<String>) {
        if (saving || !state.isUnlocked || !currentResumed || next.indexOf(HiddenDivider) < 1) { restore(); return }
        val order = next.filterNot { it == HiddenDivider }.map(VaultDestination::valueOf)
        val visible = next.takeWhile { it != HiddenDivider }.map(VaultDestination::valueOf)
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
    // Saving can remove the focused item. Return keyboard control to the Dock afterwards.
    LaunchedEffect(editing, saving) { if (editing && !saving) focus.requestFocus() }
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
        enabled = !saving, action = { if (editing) finish() else { restore(); editing = true; failed = false } })
    val effectiveExpanded = railExpanded && !editing
    val motion = desktopMotionEnabled()
    val canAnimateWidth = motion && onToggleRailExpanded != null && !editing
    val targetWidth = if (effectiveExpanded) DESKTOP_DOCK_EXPANDED_WIDTH else DESKTOP_DOCK_COLLAPSED_WIDTH
    val animatedWidth = remember { Animatable(targetWidth, androidx.compose.ui.unit.Dp.VectorConverter) }
    val widthMotionSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()
    LaunchedEffect(targetWidth, canAnimateWidth) {
        if (canAnimateWidth) {
            animatedWidth.animateTo(targetWidth, widthMotionSpec)
        } else {
            animatedWidth.snapTo(targetWidth)
        }
    }
    val railWidth = if (canAnimateWidth) animatedWidth.value else targetWidth
    val colors = MaterialTheme.colorScheme

    DesktopItemContextMenu(listOf(editAction)) {
        Surface(color = colors.surfaceContainer) {
            Column(
                modifier = Modifier.width(railWidth).fillMaxHeight().testTag("desktop_dock")
                    .focusRequester(focus).onPreviewKeyEvent {
                        if (editing && it.type == KeyEventType.KeyDown && it.key == Key.Escape && !saving) { finish(); true } else false
                    }.focusable(),
                horizontalAlignment = if (effectiveExpanded) Alignment.Start else Alignment.CenterHorizontally,
            ) {
                if (editing) {
                    TextButton(
                        onClick = ::finish,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("dock_done"),
                        contentPadding = PaddingValues(4.dp),
                    ) {
                        Text(doneLabel, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                    }
                } else if (onToggleRailExpanded != null) {
                    val toggleLabel = stringResource(if (effectiveExpanded) Res.string.collapse else Res.string.nav_v2_vault_short)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (effectiveExpanded) 16.dp else 0.dp,
                                end = if (effectiveExpanded) 12.dp else 0.dp,
                                top = 12.dp,
                                bottom = 6.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (effectiveExpanded) Arrangement.spacedBy(10.dp) else Arrangement.Center,
                    ) {
                        DesktopTooltip(toggleLabel, beside = !effectiveExpanded) {
                            Surface(
                                onClick = onToggleRailExpanded,
                                enabled = !saving,
                                modifier = Modifier.size(40.dp).testTag("dock_expand_toggle"),
                                shape = MaterialShapes.Cookie9Sided.toShape(),
                                color = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (effectiveExpanded) MonicaIcons.Action.menuOpen else MonicaIcons.Field.security,
                                        contentDescription = toggleLabel,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                        if (effectiveExpanded) {
                            Text(
                                text = stringResource(Res.string.app_name),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("dock_saving"))
                if (failed) Text(failureLabel, Modifier.padding(4.dp).testTag("dock_save_error"),
                    style = MaterialTheme.typography.labelSmall, color = colors.error)
                LazyColumn(
                    state = list,
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("dock_list"),
                    horizontalAlignment = if (effectiveExpanded) Alignment.Start else Alignment.CenterHorizontally,
                    contentPadding = PaddingValues(
                        start = if (effectiveExpanded) 10.dp else 4.dp,
                        end = if (effectiveExpanded) 10.dp else 4.dp,
                        top = 6.dp,
                        bottom = 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    userScrollEnabled = !reorder.isAnyItemDragging,
                ) {
                    items(if (editing) slots else state.visibleDestinations.filterNot { it == VaultDestination.SETTINGS }.map { it.name }, key = { it }) { token ->
                        ReorderableItem(reorder, key = token, enabled = editing && !saving) { isDragging ->
                            if (token == HiddenDivider) {
                                Column(
                                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp).testTag("dock_hidden_divider"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    HorizontalDivider(color = colors.outlineVariant)
                                    Text(stringResource(Res.string.dock_hidden), Modifier.padding(top = 8.dp),
                                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                    if (slots.last() == HiddenDivider) Text(stringResource(Res.string.dock_hidden_empty),
                                        style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                                }
                            } else {
                                val destination = VaultDestination.valueOf(token)
                                val item = localDestinationItems(listOf(destination)).single()
                                val shown = if (editing) slots.indexOf(token) < slots.indexOf(HiddenDivider) else true
                                val canHide = shown && slots.indexOf(HiddenDivider) > 1
                                val index = slots.indexOf(token)
                                val visibilityAction = DesktopMenuAction(if (shown) hideLabel else addLabel,
                                    if (shown) MonicaIcons.Action.clear else MonicaIcons.Action.add,
                                    enabled = !saving && !dragging && (!shown || canHide), action = { setVisible(destination, !shown) })
                                val moveActions = if (!editing) emptyList() else listOf(-1 to upLabel, 1 to downLabel).map { (delta, label) ->
                                    DesktopMenuAction(label, enabled = !saving && !dragging && index + delta in slots.indices &&
                                        !(shown && !canHide && slots.getOrNull(index + delta) == HiddenDivider), action = {
                                        persist(slots.toMutableList().apply { add(index + delta, removeAt(index)) })
                                    })
                                }
                                DesktopItemContextMenu(listOf(editAction, visibilityAction) + moveActions) {
                                    Box(
                                        modifier = (if (effectiveExpanded) Modifier.fillMaxWidth() else Modifier.width(76.dp))
                                            .testTag("dock_item_$token")
                                            .then(if (editing) Modifier.draggableHandle(enabled = !saving,
                                                interactionSource = interactions, onDragStarted = {
                                                    dragBase = savedSlots(); dragSession = state.desktopSessionVersion
                                                    invalidated = false; dragging = true; failed = false
                                                }) else Modifier)
                                            .semantics { if (editing) customActions = (listOf(visibilityAction) + moveActions).filter { it.available }.map {
                                                CustomAccessibilityAction(it.label) { it.action(); true }
                                            } },
                                        contentAlignment = if (effectiveExpanded) Alignment.CenterStart else Alignment.Center,
                                    ) {
                                        DockDestination(
                                            item = item,
                                            current = current,
                                            shown = shown,
                                            expanded = effectiveExpanded,
                                            modifier = Modifier.testTag(if (isDragging) "dock_drag_active" else "dock_icon_$token"),
                                            enabled = !saving,
                                            onClick = { if (!editing) onSelect(destination) },
                                        )
                                        if (editing && shown) CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 24.dp) {
                                            IconButton(onClick = { setVisible(destination, false) }, enabled = !saving && !dragging && canHide,
                                                modifier = Modifier.align(Alignment.TopEnd).size(24.dp).testTag("dock_hide_$token")) {
                                                Icon(MonicaIcons.Action.clear, stringResource(Res.string.dock_hide_item, stringResource(item.fullLabel)),
                                                    Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = colors.outlineVariant.copy(alpha = 0.30f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (effectiveExpanded) 10.dp else 4.dp,
                            vertical = 8.dp,
                        ),
                    contentAlignment = if (effectiveExpanded) Alignment.CenterStart else Alignment.Center,
                ) {
                    DockDestination(
                        item = localDestinationItems(listOf(VaultDestination.SETTINGS)).single(),
                        current = current,
                        shown = true,
                        expanded = effectiveExpanded,
                        modifier = Modifier.testTag("dock_settings"),
                        enabled = !saving,
                        onClick = { finish(); onSelect(VaultDestination.SETTINGS) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DockDestination(
    item: DestinationItem,
    current: VaultDestination,
    shown: Boolean,
    expanded: Boolean,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val fullLabel = stringResource(item.fullLabel)
    val shortLabel = stringResource(item.shortLabel)
    val selected = shown && LocalNavigationPolicy.dockDestination(current) == item.destination
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    val interactions = remember { MutableInteractionSource() }
    val hover by interactions.collectIsHoveredAsState()
    val press by interactions.collectIsPressedAsState()
    val iconScale = desktopFeedback(
        if (!enabled) 1f else if (press) .92f else if (hover) 1.07f else 1f,
    )
    val itemContent: @Composable () -> Unit = {
        WideNavigationRailItem(
            railExpanded = expanded,
            modifier = modifier
                .then(if (expanded) Modifier.wrapContentWidth(Alignment.Start) else Modifier.width(76.dp).heightIn(min = 60.dp * fontScale))
                .alpha(if (shown) 1f else .55f),
            selected = selected,
            enabled = enabled,
            interactionSource = interactions,
            onClick = onClick,
            icon = {
                Icon(
                    imageVector = item.icon,
                    contentDescription = fullLabel,
                    modifier = Modifier.size(22.dp).graphicsLayer { scaleX = iconScale.value; scaleY = scaleX },
                )
            },
            label = {
                Text(
                    text = if (expanded) fullLabel else shortLabel,
                    modifier = if (expanded) Modifier else Modifier.requiredWidth(76.dp).wrapContentHeight(unbounded = true),
                    textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
                    style = if (expanded) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
    }
    if (expanded) itemContent() else DesktopTooltip(fullLabel, beside = true, content = itemContent)
}
