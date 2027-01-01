package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.combinedClickable
import com.monicapass.kmp.ui.components.vaultRowFeedback
import com.monicapass.kmp.ui.components.vaultRowShape
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.gestures.SwipeActionCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.desktop.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle

/** Wall time is sampled afresh; HMAC is cached by generation window, never by displayed seconds. */
@Composable
internal fun rememberAuthenticatorClock(smooth: Boolean = false): State<Long> {
    val clock = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val resumed = LocalAppResumed.current
    LaunchedEffect(smooth, resumed) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            clock.longValue = now
            delay(if (smooth) 50L else (1_000L - now % 1_000L).coerceAtLeast(16L))
        }
    }
    return clock
}

@Composable
internal fun AuthenticatorItemsPane(
    state: VaultAppState,
    items: List<VaultSecureItem>,
    selectedIds: Set<String>,
    onSelect: (String) -> Unit,
    onDelete: (VaultSecureItem) -> Unit,
    modifier: Modifier = Modifier,
    steam: Boolean = false,
    selectionMode: Boolean = selectedIds.isNotEmpty(),
    pendingDeleteId: String? = null,
    interactionKey: Any? = null,
    reorderAllowed: Boolean = true,
    steamListState: LazyListState? = null,
    onOpenSteam: ((VaultSecureItem) -> Unit)? = null,
    onSetSelection: ((Set<String>) -> Unit)? = null,
    onMoveSelection: ((Set<String>) -> Unit)? = null,
    onDeleteSelection: (() -> Unit)? = null,
    onCopyCode: ((String) -> Unit)? = null,
) {
    val prefs = state.uiCustomizationPreferences
    val tile = !steam && (isDesktopUi || state.authenticatorLayoutMode == "TILE")
    val seconds = rememberAuthenticatorClock()
    val progress = rememberAuthenticatorClock(prefs.validatorSmoothProgress)
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    var activeRow by rememberSaveable { mutableStateOf<String?>(null) }
    var keyboardCursor by remember { mutableStateOf(false) }
    var selectionAnchor by remember { mutableStateOf<String?>(null) }
    val listFocus = remember { FocusRequester() }
    var localItems by remember { mutableStateOf(items) }
    var qrItemId by remember { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var invalidated by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var baseline by remember { mutableStateOf<List<VaultSecureItem>>(emptyList()) }
    var visibleBaseline by remember { mutableStateOf<List<VaultSecureItem>>(emptyList()) }
    var generation by remember { mutableLongStateOf(0L) }
    val dragInteractions = remember { MutableInteractionSource() }
    val resumed = LocalAppResumed.current
    val latestItems by rememberUpdatedState(items)
    val latestResumed by rememberUpdatedState(resumed)
    val directDesktopDrag = isDesktopUi && !steam
    val latestSelection by rememberUpdatedState(selectionMode || directDesktopDrag)
    val latestKey by rememberUpdatedState(Triple(interactionKey, tile, reorderAllowed))
    var baselineKey by remember { mutableStateOf<Any?>(null) }
    var baselineSearch by remember { mutableStateOf("") }
    val haptic = LocalHapticFeedback.current
    val reorderEnabled = (selectionMode || directDesktopDrag) && reorderAllowed && state.searchQuery.isBlank() && resumed && state.isUnlocked && !saving
    val latestReorderEnabled by rememberUpdatedState(reorderEnabled)
    fun restore() { localItems = latestItems }
    fun sourceUnchanged() = state.secureItems == baseline && latestItems == visibleBaseline &&
        state.authenticatorReorderGeneration == generation && latestKey == baselineKey && state.searchQuery == baselineSearch
    fun startDrag() {
        if (!latestReorderEnabled) return
        baseline = state.secureItems.toList()
        visibleBaseline = latestItems.toList()
        baselineKey = latestKey
        baselineSearch = state.searchQuery
        generation = state.authenticatorReorderGeneration
        localItems = visibleBaseline
        invalidated = false
        dragging = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    LaunchedEffect(items, state.secureItems, resumed, selectionMode, interactionKey, tile, state.searchQuery, reorderAllowed) {
        if (dragging && (!resumed || (!selectionMode && !directDesktopDrag) || !reorderAllowed || !sourceUnchanged())) {
            invalidated = true
            // Removing/rebinding a tile can dispose its gesture before Cancel is delivered.
            // End the preview now so subsequent filter results can repopulate the grid.
            dragging = false
            restore()
        } else if (!dragging && !saving) restore()
    }
    LaunchedEffect(dragInteractions) {
        dragInteractions.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Cancel -> if (dragging) {
                    invalidated = true; dragging = false; restore()
                }
                is DragInteraction.Stop -> if (dragging) {
                    dragging = false
                    val order = localItems.map { it.id }
                    if (invalidated || !latestResumed || !latestSelection || !sourceUnchanged() ||
                        order == visibleBaseline.map { it.id }) restore()
                    else {
                        saving = true
                        try {
                            if (if (steam) state.applyLocalSteamSortOrders(order, baseline, generation)
                                else state.applyAuthenticatorSortOrders(order, baseline, generation)) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        } finally { saving = false; restore() }
                    }
                }
                else -> Unit
            }
        }
    }
    fun move(from: Any, to: Any) {
        if (!dragging || invalidated || saving || !sourceUnchanged()) return
        val fromIndex = localItems.indexOfFirst { it.id == from }
        val toIndex = localItems.indexOfFirst { it.id == to }
        if (fromIndex >= 0 && toIndex >= 0) localItems = localItems.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
    }
    val defaultListState = rememberLazyListState()
    val listState = steamListState ?: defaultListState
    val gridState = rememberLazyGridState()
    val listReorder = rememberReorderableLazyListState(listState) { from, to ->
        move(from.key, to.key)
    }
    val gridReorder = rememberReorderableLazyGridState(gridState) { from, to ->
        move(from.key, to.key)
    }
    val orderedIds = localItems.map { it.id }
    fun modifySelection(id: String, control: Boolean, shift: Boolean) {
        if (onSetSelection == null) { onSelect(id); return }
        val next = desktopRangeSelection(orderedIds, selectedIds, selectionAnchor, id, control, shift)
        onSetSelection(next.ids); selectionAnchor = next.anchor; activeRow = id
        runCatching { listFocus.requestFocus() }
    }
    fun columns() = if (tile) gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column + 1 }?.coerceAtLeast(1) ?: 1 else 1
    val keyboardModifier = Modifier.focusRequester(listFocus).desktopListKeyboardNavigation(orderedIds, activeRow,
        columns = ::columns,
        pageSize = {
            if (tile) {
                val rows = gridState.layoutInfo.visibleItemsInfo.map { it.row }.distinct().size
                (rows - 1).coerceAtLeast(1) * columns()
            } else listState.keyboardPageSize()
        },
        onActiveChange = { id -> activeRow = id; keyboardCursor = true; scope.launch {
            val index = orderedIds.indexOf(id)
            if (tile) gridState.revealKeyboardItem(index, state.reduceAnimations)
            else listState.revealKeyboardItem(index, state.reduceAnimations)
        } },
        onOpen = { id -> items.firstOrNull { it.id == id }?.let { item -> onOpenSteam?.invoke(item) ?: state.openSecondaryDetail(id) } },
        onEdit = if (steam) null else ({ id -> if (!saving && resumed && state.isUnlocked) state.desktopWorkspace.requestLeave {
            state.desktopWorkspace.resetEditors(); state.openSecondaryEditor(id)
        } }),
        onSelectAll = onSetSelection?.let { select -> { select(orderedIds.toSet()) } },
        onToggleSelection = { modifySelection(it, true, false) },
        onRangeSelection = { anchor, id -> if (selectionAnchor == null) selectionAnchor = anchor; modifySelection(id, false, true) })
    val isDragging = if (tile) gridReorder.isAnyItemDragging else listReorder.isAnyItemDragging
    val visibleSelection = selectedIds.intersect(orderedIds.toSet())
    val allFavorite = items.none { it.id in visibleSelection && !it.isFavorite }
    val focusedRow = activeRow.takeIf { !directDesktopDrag || keyboardCursor }
    val card: @Composable (VaultSecureItem, Modifier, Shape) -> Unit = { item, itemModifier, shape ->
        val interactive = !saving && resumed && state.isUnlocked
        val ids = if (item.id in visibleSelection) visibleSelection else setOf(item.id)
        AuthenticatorMigratedCodeCard(
            item = item, nowMillis = seconds.value + state.totpTimeOffsetSeconds * 1_000L,
            progressMillis = progress, preferences = prefs, timeOffsetSeconds = state.totpTimeOffsetSeconds, compact = tile,
            selectionMode = selectionMode, selected = item.id in selectedIds,
            onSelect = { if (interactive && !isDragging) onSelect(item.id) },
            onOpen = if (steam) ({ onOpenSteam?.invoke(item) ?: state.openSecondaryDetail(item.id) }) else null,
            onCopy = onCopyCode ?: { code -> if (code.isNotEmpty()) scope.launch { clipboard.copySensitive(code) }; Unit },
            onEdit = if (steam) null else ({ state.openSecondaryEditor(item.id) }),
            onDetail = { if (steam) onOpenSteam?.invoke(item) ?: state.openSecondaryDetail(item.id) else state.openSecondaryDetail(item.id) },
            onFavorite = if (steam && !isDesktopUi) null else ({ state.toggleSecureItemsFavorite(ids) }),
            contextCount = ids.size,
            contextFavorite = if (ids.size > 1) allFavorite else item.isFavorite,
            onMove = onMoveSelection?.let { move -> { move(ids) } },
            onNext = { state.incrementHotpCounter(item.id) },
            onQr = if (steam) null else ({ qrItemId = item.id }),
            onDelete = if (steam) null else ({ onDelete(item) }),
            onContextDelete = if (ids.size > 1) onDeleteSelection else ({ onDelete(item) }),
            modifier = itemModifier.testTag("authenticator_card_${item.id}"),
            shape = shape,
            enabled = interactive,
            onModifiedClick = if (onSetSelection != null) ({ control, shift -> if (interactive) modifySelection(item.id, control, shift) }) else null,
            onActivated = { activeRow = item.id; keyboardCursor = false; selectionAnchor = item.id; runCatching { listFocus.requestFocus() } },
            focused = focusedRow == item.id,
        )
    }
    items.firstOrNull { it.id == qrItemId }?.let { qrItem ->
        AuthenticatorQrDialog(qrItem, onDismiss = { qrItemId = null }, onSave = { state.exportAuthenticatorQr(qrItem.id) })
    }
    Column(modifier) {
    if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("authenticator_reorder_saving"))
    if (tile) {
        Box(Modifier.weight(1f).fillMaxWidth().then(keyboardModifier)) {
        val gap = 8.dp
        val tileShape = authenticatorCardShape(compact = true, active = false)
        val columns = if (isDesktopUi) GridCells.Adaptive(184.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) else GridCells.Fixed(2)
        LazyVerticalGrid(columns = columns, state = gridState, modifier = Modifier.fillMaxSize().testTag("authenticator_grid"),
            userScrollEnabled = !isDragging,
            contentPadding = PaddingValues(12.dp, if (isDesktopUi) 8.dp else 12.dp, if (isDesktopUi) 28.dp else 12.dp, 104.dp),
            verticalArrangement = Arrangement.spacedBy(gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
            items(localItems, key = { it.id }) { item ->
                ReorderableItem(gridReorder, key = item.id, enabled = reorderEnabled) { dragging ->
                    Box(Modifier.testTag("authenticator_row_${item.id}")
                        .authenticatorDragLayer(tileShape, dragging, state.reduceAnimations)) {
                        val dragModifier = if (directDesktopDrag) Modifier.draggableHandle(
                            enabled = reorderEnabled, interactionSource = dragInteractions, onDragStarted = { startDrag() })
                        else Modifier.longPressDraggableHandle(enabled = reorderEnabled, interactionSource = dragInteractions,
                            onDragStarted = { startDrag() })
                        card(item, dragModifier, tileShape)
                    }
                }
            }
        }
        DesktopGridScrollbar(gridState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    } else {
        Box(Modifier.weight(1f).fillMaxWidth().then(keyboardModifier)) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("authenticator_list"), contentPadding = if (steam) PaddingValues(16.dp, 16.dp, if (isDesktopUi) 28.dp else 16.dp, if (selectionMode) 112.dp else 80.dp) else PaddingValues(12.dp, 12.dp, if (isDesktopUi) 28.dp else 12.dp, 104.dp),
            userScrollEnabled = !isDragging,
            verticalArrangement = Arrangement.spacedBy(if (steam) 12.dp else 8.dp)) {
            items(localItems, key = { it.id }) { item ->
                ReorderableItem(listReorder, key = item.id, enabled = reorderEnabled) { dragging ->
                    val rowShape = authenticatorCardShape(compact = false, active = item.id in selectedIds || focusedRow == item.id)
                    Box(Modifier.testTag("authenticator_row_${item.id}")
                        .authenticatorDragLayer(rowShape, dragging, state.reduceAnimations)) {
                        SwipeActionCard(item.id, onSelect = { onSelect(item.id) }, onDelete = { onDelete(item) },
                            enabled = !isDragging && !saving && resumed && state.isUnlocked,
                            allowDelete = !selectionMode && !steam, deletionPending = pendingDeleteId == item.id,
                            reduceAnimations = state.reduceAnimations, shape = rowShape) {
                            card(item, Modifier.longPressDraggableHandle(enabled = reorderEnabled, interactionSource = dragInteractions,
                                onDragStarted = { startDrag() }), rowShape)
                        }
                        if (isDesktopUi && reorderEnabled) Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 40.dp)) {
                            DesktopTooltip(stringResource(Res.string.desktop_drag_reorder)) {
                                Icon(Icons.Default.DragHandle, stringResource(Res.string.desktop_drag_reorder), Modifier.size(24.dp).draggableHandle(enabled = reorderEnabled,
                                    interactionSource = dragInteractions, onDragStarted = { startDrag() }))
                            }
                        }
                    }
                }
            }
        }
        DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    }
}

@Composable
private fun authenticatorCardShape(compact: Boolean, active: Boolean): Shape = when {
    !isDesktopUi -> RoundedCornerShape(16.dp)
    compact -> RoundedCornerShape(18.dp)
    else -> vaultRowShape(active)
}

@Composable
private fun Modifier.authenticatorDragLayer(cardShape: Shape, dragging: Boolean, reduceAnimations: Boolean): Modifier {
    val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp,
        animationSpec = if (reduceAnimations) snap() else spring(), label = "authenticator_drag_elevation")
    return graphicsLayer {
        shape = cardShape
        clip = true
        shadowElevation = elevation.toPx()
    }
}

@Composable
internal fun AuthenticatorMigratedCodeCard(
    item: VaultSecureItem, nowMillis: Long, progressMillis: State<Long>, preferences: UiCustomizationPreferences,
    timeOffsetSeconds: Int = 0, compact: Boolean = false, selectionMode: Boolean = false, selected: Boolean = false,
    onSelect: () -> Unit = {}, onOpen: (() -> Unit)? = null, onCopy: (String) -> Unit,
    onEdit: (() -> Unit)? = null, onDetail: (() -> Unit)? = null, onFavorite: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null, onQr: (() -> Unit)? = null, onDelete: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showActions: Boolean = true,
    onModifiedClick: ((Boolean, Boolean) -> Unit)? = null,
    onActivated: () -> Unit = {},
    focused: Boolean = false,
    contextCount: Int = 1,
    contextFavorite: Boolean = item.isFavorite,
    onMove: (() -> Unit)? = null,
    onContextDelete: (() -> Unit)? = onDelete,
    shape: Shape = authenticatorCardShape(compact, selected || focused),
) {
    val data = item.authenticator ?: return
    val desktopTile = compact && isDesktopUi
    val seconds = nowMillis / 1_000L
    val window = if (data.otpType == VaultOtpType.HOTP) data.counter else seconds / vaultOtpPeriodSeconds(data)
    val code = remember(data, window) { generateVaultOtp(data, seconds) }
    val next = remember(data, window) { if (data.otpType == VaultOtpType.HOTP) "" else generateVaultOtp(data, seconds + vaultOtpPeriodSeconds(data)) }
    val remaining = vaultOtpRemainingSeconds(data, seconds)
    var revealed by remember(item.id, preferences.authenticatorCardHideCodeByDefault) { mutableStateOf(!preferences.authenticatorCardHideCodeByDefault) }
    var menu by remember(item.id) { mutableStateOf(false) }
    fun copy() {
        val freshSeconds = System.currentTimeMillis() / 1_000L + timeOffsetSeconds
        val fresh = vaultOtpCodeForCopy(data, freshSeconds, preferences.copyNextCodeWhenExpiring)
        if (fresh.isNotEmpty()) onCopy(fresh)
    }
    val contextActions = if (!enabled) emptyList() else buildList {
        add(DesktopMenuAction(stringResource(Res.string.copy), singleItemOnly = true, shortcut = DesktopMenuShortcut.COPY, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.copy) { copy() })
        if (onDetail != null) add(DesktopMenuAction(stringResource(Res.string.migration_auth_content_details), singleItemOnly = true, action = onDetail, shortcut = DesktopMenuShortcut.OPEN, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Field.document))
        if (onEdit != null) add(DesktopMenuAction(stringResource(Res.string.edit), singleItemOnly = true, action = onEdit, shortcut = DesktopMenuShortcut.EDIT, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit))
        if (onQr != null && supportsOtpAuthExport(data)) add(DesktopMenuAction(stringResource(Res.string.show_qr_code), singleItemOnly = true, action = onQr, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.scan))
        add(DesktopMenuAction(stringResource(Res.string.desktop_select_item), action = onSelect, shortcut = DesktopMenuShortcut.SELECT, group = DesktopMenuGroup.SELECTION, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.checklist))
        if (onFavorite != null) add(DesktopMenuAction(stringResource(if (contextFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites), action = onFavorite, group = DesktopMenuGroup.ORGANIZE, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.favorite))
        if (onMove != null) add(DesktopMenuAction(stringResource(Res.string.move_to_category), MonicaIcons.Action.folder,
            group = DesktopMenuGroup.ORGANIZE, action = onMove))
        if (onContextDelete != null) add(DesktopMenuAction(stringResource(Res.string.delete), action = onContextDelete, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, destructive = true))
    }.withDesktopSelectionScope(contextCount)
    val colors = MaterialTheme.colorScheme
    val cardInteractions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val cardHovered by cardInteractions.collectIsHoveredAsState()
    val desktopActive = selected || (!desktopTile && isDesktopUi && focused)
    DesktopItemContextMenu(contextActions) {
    Surface(
        modifier = modifier.fillMaxWidth().vaultRowFeedback(cardInteractions, enabled).desktopItemClickable(desktopInteractionSource = cardInteractions,
            enabled = enabled,
            onClick = { onActivated(); when { selectionMode -> onSelect(); onOpen != null -> onOpen(); isDesktopUi -> copy(); preferences.authenticatorCardHideCodeByDefault -> revealed = !revealed; else -> copy() } },
            onDoubleClick = if (!selectionMode && !isDesktopUi) onEdit else null,
            onModifiedClick = onModifiedClick,
            // In selection mode the long press belongs to the reorder handle. Even an empty
            // combinedClickable long-click callback consumes the gesture and cancels dragging.
            onLongClick = if (selectionMode || (isDesktopUi && onOpen == null)) null else ({
                if (onOpen != null || preferences.authenticatorCardHideCodeByDefault) copy() else onSelect()
            }),
        ),
        shape = shape,
        border = when {
            desktopTile && focused && !selected -> androidx.compose.foundation.BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.7f))
            else -> null
        },
        color = if (isDesktopUi) com.monicapass.kmp.ui.components.vaultRowColor(desktopActive, cardHovered) else when {
            selected -> colors.primaryContainer
            else -> colors.surfaceContainerLow
        },
    ) {
        Column(Modifier.then(if (desktopTile) Modifier.heightIn(min = 142.dp) else Modifier)
            .padding(if (compact) 12.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuthenticatorLeadingIcon(item, data, preferences, compact, active = selected || focused || cardHovered)
                Column(Modifier.weight(1f).heightIn(min = if (compact) 32.dp else 48.dp)) {
                    Text(item.title, style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    preferences.authenticatorCardDisplayFields.distinct().take(if (compact) 1 else 2).forEach { field ->
                        val text = when (field) { UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> data.issuer; else -> data.accountName }
                        if (!desktopTile || text.isNotBlank()) Text(text.ifBlank { " " }, style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (selectionMode) Checkbox(selected, { onSelect() }, enabled = enabled, modifier = Modifier.size(32.dp).testTag("authenticator_select_${item.id}")) else if (showActions) Box {
                    IconButton(onClick = { menu = true }, enabled = enabled, modifier = Modifier.size(if (compact) 32.dp else 40.dp).testTag("authenticator_item_actions_${item.id}")) {
                        Icon(if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.more, stringResource(Res.string.more_options))
                    }
                    MonicaDropdownMenu(menu, { menu = false }) {
                        if (onDetail != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_auth_content_details)) }, onClick = { menu = false; onDetail() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Field.document, null) })
                        if (onFavorite != null) MonicaDropdownMenuItem(text = { Text(stringResource(if (item.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites)) }, onClick = { menu = false; onFavorite() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.favorite, null) })
                        if (onEdit != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.edit)) }, onClick = { menu = false; onEdit() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit, null) })
                        if (onQr != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.show_qr_code)) }, enabled = supportsOtpAuthExport(data), onClick = { menu = false; onQr() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.visibility, null) })
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_auth_select)) }, onClick = { menu = false; onSelect() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.checklist, null) })
                        if (onDelete != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete() },
                            destructive = true,
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, null) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val displayCode = if (code.isEmpty()) otpUnavailableText(data) else if (revealed) formatAuthenticatorCode(code) else maskAuthenticatorCode(code)
                Text(displayCode,
                    modifier = Modifier.weight(1f), maxLines = if (code.isEmpty()) 3 else 1, softWrap = code.isEmpty(),
                    autoSize = if (desktopTile && code.isNotEmpty()) androidx.compose.foundation.text.TextAutoSize.StepBased(
                        minFontSize = 12.sp, maxFontSize = MaterialTheme.typography.headlineMedium.fontSize, stepSize = 1.sp,
                    ) else null,
                    style = when {
                        code.isEmpty() -> MaterialTheme.typography.bodyMedium
                        desktopTile && code.length <= 8 -> MaterialTheme.typography.headlineMedium
                        compact -> MaterialTheme.typography.headlineSmall
                        else -> MaterialTheme.typography.headlineLarge
                    },
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold,
                    color = when { data.otpType == VaultOtpType.STEAM -> MaterialTheme.colorScheme.tertiary; data.otpType != VaultOtpType.HOTP && remaining <= 5 -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.primary })
                if (!compact && next.isNotEmpty()) Column(Modifier.width(88.dp), horizontalAlignment = Alignment.End) {
                    Text(stringResource(Res.string.kmp_ui_next_code), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(if (revealed) formatAuthenticatorCode(next) else maskAuthenticatorCode(next), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 1)
                }
            }
            if (data.otpType == VaultOtpType.HOTP && onNext != null) {
                if (!compact) Text(stringResource(Res.string.counter_value, data.counter), style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(onClick = onNext, enabled = enabled && code.isNotEmpty() && data.counter < Long.MAX_VALUE, contentPadding = PaddingValues(8.dp)) { Text(stringResource(Res.string.generate_next), maxLines = 1) }
            } else if (code.isNotEmpty() && !(preferences.validatorUnifiedProgressBar == UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED && vaultOtpPeriodSeconds(data) in setOf(30, 60))) {
                AuthenticatorProgressRow(data, progressMillis, preferences, timeOffsetSeconds)
            }
            if (compact && next.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (revealed) formatAuthenticatorCode(next) else maskAuthenticatorCode(next),
                        style = if (desktopTile) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        color = if (desktopTile) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
                        fontFamily = FontFamily.Monospace, maxLines = 1)
                    if (desktopTile) Text(stringResource(Res.string.kmp_ui_next_code),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    }
}

/** Original InfoCard: an empty title consumes no line or extra heading spacing. */
@Composable
internal fun AuthenticatorEditorSection(title: String = "", content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title.isNotBlank()) Text(title, modifier = Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}
