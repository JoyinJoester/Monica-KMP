package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import com.monicapass.kmp.ui.desktop.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import com.monicapass.kmp.ui.platform.LocalAppResumed

private enum class LocalNoteFilter { ALL, STARRED, UNCATEGORIZED, CATEGORY }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MigratedNoteList(state: VaultAppState, modifier: Modifier = Modifier) {
    var filter by rememberSaveable { mutableStateOf(LocalNoteFilter.ALL) }
    var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionAnchor by remember { mutableStateOf<String?>(null) }
    var activeRow by rememberSaveable { mutableStateOf<String?>(null) }
    var keyboardScrollRequest by remember { mutableIntStateOf(0) }
    val listFocus = remember { FocusRequester() }
    val listScope = rememberCoroutineScope()
    var filterOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(state.searchQuery.isNotBlank()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var moveOpen by remember { mutableStateOf(false) }
    val allNotes = orderNoteItems(
        state.secureItems.filter { !it.isDeleted && it.itemType == VaultSecureItemType.NOTE },
        state.noteTileOrder,
        VaultSecureItem::id,
    )
    val searchMatches = state.visibleSecureItems(VaultSecureItemType.NOTE).map { it.id }.toSet()
    val visible = allNotes.filter { item ->
        item.id in searchMatches && when (filter) {
            LocalNoteFilter.ALL -> true
            LocalNoteFilter.STARRED -> item.isFavorite
            LocalNoteFilter.UNCATEGORIZED -> item.categoryId == null
            LocalNoteFilter.CATEGORY -> item.categoryId == categoryId
        } && (tag == null || tag in item.note?.tags.orEmpty())
    }
    val tags = allNotes.flatMap { it.note?.tags.orEmpty() }.filter(String::isNotBlank).distinct().sorted()
    val visibleIds = visible.map { it.id }
    LaunchedEffect(Unit) {
        if (isDesktopUi && activeRow in visibleIds) {
            // Scaffold attaches its subcomposed focus target during layout.
            withFrameNanos { }
            listFocus.requestFocus()
        }
    }
    fun modifySelection(id: String, control: Boolean, shift: Boolean) {
        val next = desktopRangeSelection(visibleIds, selected, selectionAnchor, id, control, shift)
        selected = next.ids; selectionAnchor = next.anchor; activeRow = id
        runCatching { listFocus.requestFocus() }
    }
    fun openItem(id: String) {
        activeRow = id; selectionAnchor = id
        if (selected.isEmpty()) state.openSecondaryDetail(id) else {
            listFocus.requestFocus(); selected = selected.toggleNote(id)
        }
    }
    val openLabel = stringResource(Res.string.desktop_open_details)
    val editLabel = stringResource(Res.string.edit)
    val favoriteLabel = stringResource(Res.string.favorite)
    val selectLabel = stringResource(Res.string.desktop_select_item)
    val moveLabel = stringResource(Res.string.migration_notes_move_to_category)
    val deleteLabel = stringResource(Res.string.migration_notes_delete)
    fun contextActions(item: VaultSecureItem): List<DesktopMenuAction> {
        val ids = if (item.id in selected) selected.intersect(visibleIds.toSet()) else setOf(item.id)
        return listOf(DesktopMenuAction(openLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.OPEN, singleItemOnly = true, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Field.document) { state.openSecondaryDetail(item.id) },
            DesktopMenuAction(editLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.EDIT, singleItemOnly = true, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit) { state.openSecondaryEditor(item.id) },
            DesktopMenuAction(selectLabel, group = DesktopMenuGroup.SELECTION, shortcut = DesktopMenuShortcut.SELECT, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.checklist) { modifySelection(item.id, true, false) },
            DesktopMenuAction(favoriteLabel, group = DesktopMenuGroup.ORGANIZE, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.favorite) { state.toggleSecureItemsFavorite(ids) },
            DesktopMenuAction(moveLabel, group = DesktopMenuGroup.ORGANIZE, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder) { selected = ids; moveOpen = true },
            DesktopMenuAction(deleteLabel, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, destructive = true) { selected = ids; confirmDelete = true }).withDesktopSelectionScope(ids.size)
    }
    val title = when (filter) {
        LocalNoteFilter.ALL -> stringResource(Res.string.migration_notes_filter_all)
        LocalNoteFilter.STARRED -> stringResource(Res.string.migration_notes_filter_starred)
        LocalNoteFilter.UNCATEGORIZED -> stringResource(Res.string.migration_notes_filter_uncategorized)
        LocalNoteFilter.CATEGORY -> state.categoryRecords.firstOrNull { it.id == categoryId }?.name
            ?: stringResource(Res.string.migration_notes_unknown_category)
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(selected.isNotEmpty()) { selected = emptySet() }
    LaunchedEffect(visible.map { it.id }) { selected = selected.intersect(visible.map { it.id }.toSet()) }
    DesktopItemContextMenu(visible.firstOrNull { it.id == activeRow }?.let(::contextActions).orEmpty(), keyboardOnly = true) {
    Scaffold(
        modifier = modifier,
        topBar = {
            ExpressiveTopBar(
                title = title,
                searchQuery = state.searchQuery,
                onSearchQueryChange = { state.searchQuery = it },
                searchExpanded = searchOpen,
                onSearchExpandedChange = { searchOpen = it; if (!it) state.searchQuery = "" },
                searchHint = stringResource(Res.string.migration_notes_search),
                actions = {
                    Box {
                        IconButton(onClick = { filterOpen = true }) {
                            Icon(MonicaIcons.Action.folder, stringResource(Res.string.migration_notes_category))
                        }
                        MonicaDropdownMenu(expanded = filterOpen, onDismissRequest = { filterOpen = false },
                            style = MonicaMenuStyle.CHOICE) {
                            listOf(
                                LocalNoteFilter.ALL to stringResource(Res.string.migration_notes_filter_all),
                                LocalNoteFilter.STARRED to stringResource(Res.string.migration_notes_filter_starred),
                                LocalNoteFilter.UNCATEGORIZED to stringResource(Res.string.migration_notes_filter_uncategorized),
                            ).forEach { (value, label) ->
                                MonicaDropdownMenuItem(text = { Text(label) }, onClick = { filter = value; categoryId = null; filterOpen = false },
                                    trailingIcon = { if (filter == value) Icon(MonicaIcons.Action.check, null) },
                                    selected = filter == value && categoryId == null)
                            }
                            state.categoryRecords.sortedBy { it.sortOrder }.forEach { category ->
                                MonicaDropdownMenuItem(text = { Text(category.name) }, onClick = { filter = LocalNoteFilter.CATEGORY; categoryId = category.id; filterOpen = false },
                                    trailingIcon = { if (filter == LocalNoteFilter.CATEGORY && category.id == categoryId) Icon(MonicaIcons.Action.check, null) },
                                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) },
                                    selected = categoryId == category.id)
                            }
                            if (tags.isNotEmpty()) {
                                HorizontalDivider()
                                MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_notes_note_all_tags)) }, onClick = { tag = null; filterOpen = false },
                                    selected = tag == null)
                                tags.forEach { value ->
                                    MonicaDropdownMenuItem(text = { Text("#$value") }, onClick = { tag = value; filterOpen = false },
                                        trailingIcon = { if (value == tag) Icon(MonicaIcons.Action.check, null) },
                                        selected = tag == value)
                                }
                            }
                        }
                    }
                    IconButton(onClick = { searchOpen = true }) { Icon(MonicaIcons.Action.search, stringResource(Res.string.migration_notes_search)) }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.migration_notes_more_options)) }
                        MonicaDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            MonicaDropdownMenuItem(
                                text = { Text(stringResource(if (state.noteGridMode) Res.string.migration_notes_authenticator_layout_standard else Res.string.migration_notes_authenticator_layout_tile)) },
                                leadingIcon = { Icon(if (state.noteGridMode) MonicaIcons.Action.list else MonicaIcons.Action.grid, null) },
                                onClick = { state.updateNoteGridMode(!state.noteGridMode); menuOpen = false })
                            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_notes_nav_settings)) },
                                leadingIcon = { Icon(MonicaIcons.Navigation.settings, null) },
                                onClick = { menuOpen = false; state.selectDestination(VaultDestination.SETTINGS) })
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (selected.isEmpty()) FloatingActionButton(onClick = { state.openSecondaryEditor(null) }) {
                Icon(MonicaIcons.Action.add, stringResource(Res.string.migration_notes_add_note_title))
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).testTag("note-list-keyboard").focusRequester(listFocus)
            .desktopListKeyboardNavigation(visibleIds, activeRow,
                onActiveChange = { id -> activeRow = id; keyboardScrollRequest++; if (!state.noteGridMode) listScope.launch { val index = visibleIds.indexOf(id); if (index >= 0) listState.animateScrollToItem(index) } },
                onOpen = state::openSecondaryDetail, onEdit = { id ->
                    val allowed = visible.firstOrNull { it.id == id }?.let { item -> contextActions(item).any { it.shortcut == DesktopMenuShortcut.EDIT && it.available } } == true
                    if (allowed && !state.editorSaveBusy) state.desktopWorkspace.requestLeave {
                    state.desktopWorkspace.resetEditors(); state.openSecondaryEditor(id)
                } }, onSelectAll = { selected = visibleIds.toSet() },
                onToggleSelection = { modifySelection(it, true, false) },
                onRangeSelection = { anchor, id -> if (selectionAnchor == null) selectionAnchor = anchor; modifySelection(id, false, true) })) {
            if (visible.isEmpty()) {
                SecondaryEmptyState(stringResource(Res.string.migration_notes_no_notes_title))
            } else if (state.noteGridMode) {
                MigratedNoteGrid(state, visible, allNotes, selected,
                    onClick = ::openItem, onLongClick = { selected = selected + it }, onOrder = state::reorderNotes,
                    onEdit = state::openSecondaryEditor, onModifiedClick = ::modifySelection,
                    contextActions = ::contextActions, activeId = activeRow, keyboardScrollRequest = keyboardScrollRequest)
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 12.dp, if (isDesktopUi) 28.dp else 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visible, key = { it.id }) { item ->
                        MigratedNoteCard(item, item.id in selected, tile = false,
                            onClick = { openItem(item.id) }, onLongClick = { selected = selected + item.id },
                            onDoubleClick = if (selected.isEmpty()) ({ state.openSecondaryEditor(item.id) }) else null,
                            onModifiedClick = { control, shift -> modifySelection(item.id, control, shift) },
                            contextActions = contextActions(item), focused = activeRow == item.id)
                    }
                }
                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            if (selected.isNotEmpty()) NoteSelectionBar(
                selected.size,
                onAll = { selected = if (selected.size == visible.size) emptySet() else visible.map { it.id }.toSet() },
                onMove = { moveOpen = true }, onDelete = { confirmDelete = true }, onClose = { selected = emptySet() },
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            )
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(Res.string.migration_notes_delete)) },
        text = { Text(stringResource(Res.string.migration_notes_notes_delete_selected_confirm, selected.size)) },
        confirmButton = { TextButton(onClick = { state.requestSecureItemsDeletion(selected); confirmDelete = false; selected = emptySet() }) { Text(stringResource(Res.string.migration_notes_delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.migration_notes_cancel)) } })
    if (moveOpen) AlertDialog(onDismissRequest = { moveOpen = false }, title = { Text(stringResource(Res.string.migration_notes_move_to_category)) },
        text = { Column {
            TextButton(onClick = { state.moveSecureItemsToCategory(selected, null); selected = emptySet(); moveOpen = false }) { Text(stringResource(Res.string.migration_notes_filter_uncategorized)) }
            state.categoryRecords.forEach { category -> TextButton(onClick = { state.moveSecureItemsToCategory(selected, category.id); selected = emptySet(); moveOpen = false }) { Text(category.name) } }
        } }, confirmButton = { TextButton(onClick = { moveOpen = false }) { Text(stringResource(Res.string.migration_notes_cancel)) } })
    }
}

private fun Set<String>.toggleNote(id: String) = if (id in this) this - id else this + id

@Composable
private fun MigratedNoteGrid(
    state: VaultAppState, items: List<VaultSecureItem>, allItems: List<VaultSecureItem>, selected: Set<String>,
    onClick: (String) -> Unit, onLongClick: (String) -> Unit, onOrder: (List<String>) -> Unit,
    onEdit: (String) -> Unit, onModifiedClick: (String, Boolean, Boolean) -> Unit,
    contextActions: (VaultSecureItem) -> List<DesktopMenuAction>, activeId: String?, keyboardScrollRequest: Int,
) {
    val grid = rememberLazyGridState()
    var localItems by remember { mutableStateOf(items) }
    var dragBase by remember { mutableStateOf<List<VaultSecureItem>?>(null) }
    var visibleBase by remember { mutableStateOf<List<VaultSecureItem>>(emptyList()) }
    var orderBase by remember { mutableStateOf<List<String>>(emptyList()) }
    var sessionVersion by remember { mutableLongStateOf(0) }
    var invalidated by remember { mutableStateOf(false) }
    var pendingOrder by remember { mutableStateOf<List<String>?>(null) }
    val interactions = remember { MutableInteractionSource() }
    val resumed = LocalAppResumed.current
    val latestItems by rememberUpdatedState(items)
    val latestAllItems by rememberUpdatedState(allItems)
    val latestSelection by rememberUpdatedState(selected.isNotEmpty())
    val latestResumed by rememberUpdatedState(resumed)
    val latestOnOrder by rememberUpdatedState(onOrder)
    val reorderEnabled = selected.isNotEmpty() && resumed && state.isUnlocked
    fun sourceUnchanged() = state.isUnlocked && latestResumed && latestSelection &&
        state.desktopSessionVersion == sessionVersion && state.noteTileOrder == orderBase &&
        latestAllItems == dragBase && latestItems == visibleBase
    fun startDrag() {
        if (!state.isUnlocked || !latestResumed || !latestSelection || dragBase != null) return
        dragBase = latestAllItems.toList()
        visibleBase = latestItems.toList()
        orderBase = state.noteTileOrder.toList()
        sessionVersion = state.desktopSessionVersion
        localItems = visibleBase
        invalidated = false
    }
    val reorder = rememberReorderableLazyGridState(grid) { from, to ->
        val source = localItems.indexOfFirst { it.id == from.key }
        val target = localItems.indexOfFirst { it.id == to.key }
        if (dragBase != null && !invalidated && sourceUnchanged() && source >= 0 && target >= 0 && source != target) {
            localItems = localItems.toMutableList().apply { add(target, removeAt(source)) }
        }
    }
    LaunchedEffect(keyboardScrollRequest) { if (isDesktopUi && keyboardScrollRequest > 0) { val index = localItems.indexOfFirst { it.id == activeId }; if (index >= 0) grid.animateScrollToItem(index) } }
    LaunchedEffect(items, allItems, selected, resumed, state.isUnlocked, state.desktopSessionVersion, state.noteTileOrder, dragBase, pendingOrder) {
        if (dragBase != null) {
            if (!sourceUnchanged()) { invalidated = true; localItems = latestItems }
        } else {
            localItems = orderNoteItems(items, pendingOrder ?: items.map { it.id }, VaultSecureItem::id)
            if (pendingOrder == allItems.map { it.id }) pendingOrder = null
        }
    }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Cancel -> {
                    dragBase = null; pendingOrder = null; invalidated = true; localItems = latestItems
                }
                is DragInteraction.Stop -> dragBase?.let { before ->
                    val after = mergeVisibleNoteOrder(before.map { it.id }, localItems.map { it.id })
                    if (!invalidated && sourceUnchanged() && after != before.map { it.id }) {
                        pendingOrder = after
                        latestOnOrder(after)
                    } else { pendingOrder = null; localItems = latestItems }
                    dragBase = null
                }
                else -> Unit
            }
        }
    }
    Box(Modifier.fillMaxSize().testTag(if (dragBase != null) "note_drag_session_active" else "note_drag_session_idle")) {
    LazyVerticalGrid(columns = if (isDesktopUi) GridCells.Adaptive(260.dp) else GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().testTag(if (reorder.isAnyItemDragging) "note_grid_drag_active" else "note_grid_drag_idle"),
        state = grid, contentPadding = PaddingValues(12.dp, 12.dp, if (isDesktopUi) 28.dp else 12.dp, 96.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(localItems, key = { it.id }) { item ->
            ReorderableItem(reorder, key = item.id, enabled = reorderEnabled) {
                Box {
                MigratedNoteCard(item, item.id in selected, tile = true,
                    onClick = { onClick(item.id) }, onLongClick = if (selected.isEmpty()) ({ onLongClick(item.id) }) else null,
                    modifier = if (selected.isNotEmpty()) Modifier.longPressDraggableHandle(enabled = reorderEnabled,
                        interactionSource = interactions, onDragStarted = { startDrag() }) else Modifier,
                    onDoubleClick = if (selected.isEmpty()) ({ onEdit(item.id) }) else null,
                    onModifiedClick = { control, shift -> onModifiedClick(item.id, control, shift) },
                    contextActions = contextActions(item), focused = activeId == item.id)
                if (selected.isNotEmpty() && isDesktopUi) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    DesktopTooltip(stringResource(Res.string.desktop_drag_reorder)) {
                        Icon(Icons.Default.DragHandle, stringResource(Res.string.desktop_drag_reorder), Modifier.size(24.dp).draggableHandle(enabled = reorderEnabled,
                            interactionSource = interactions, onDragStarted = { startDrag() }))
                    }
                }
                }
            }
        }
    }
    DesktopGridScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MigratedNoteCard(item: VaultSecureItem, selected: Boolean, tile: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier,
    onDoubleClick: (() -> Unit)? = null, onModifiedClick: ((Boolean, Boolean) -> Unit)? = null,
    contextActions: List<DesktopMenuAction> = emptyList(), focused: Boolean = false) {
    val note = item.note ?: return
    val hasImage = item.imageReferences.isNotEmpty() || item.attachments.any { it.mimeType.startsWith("image/") }
    val secondary = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .72f) else MaterialTheme.colorScheme.onSurfaceVariant
    val activation = LocalDesktopNoteActivation.current
    DesktopItemContextMenu(contextActions) {
    Card(modifier.fillMaxWidth().then(if (tile) Modifier.height(220.dp) else Modifier)
        .desktopItemClickable(onClick = { if (onDoubleClick != null) activation?.arm(item.id); onClick() }, onLongClick = onLongClick,
        onDoubleClick = if (activation == null) onDoubleClick else null, onModifiedClick = onModifiedClick),
        shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = if (selected || (isDesktopUi && focused)) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)) {
        Column(Modifier.then(if (tile) Modifier.fillMaxSize() else Modifier.fillMaxWidth()).padding(if (tile) 12.dp else 16.dp)) {
            Row(Modifier.fillMaxWidth().then(if (tile) Modifier.height(42.dp) else Modifier), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(if (tile) 34.dp else 36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (selected) .22f else .12f)), contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Navigation.notes, null, modifier = Modifier.size(if (tile) 19.dp else 20.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(if (tile) 9.dp else 12.dp))
                Text(resolveNoteTitle(item.title, note.content), Modifier.weight(1f), style = if (tile) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = if (tile) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (hasImage) { Spacer(Modifier.width(6.dp)); Icon(MonicaIcons.Action.image, stringResource(Res.string.migration_notes_note_has_image), Modifier.size(17.dp), tint = secondary) }
            }
            Spacer(Modifier.height(if (tile) 8.dp else 12.dp))
            Text(notePlainPreview(note.content).ifBlank { stringResource(Res.string.migration_notes_note_detail_empty_content) },
                modifier = if (tile) Modifier.weight(1f) else Modifier, style = if (tile) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                maxLines = if (tile) 4 else 3, overflow = TextOverflow.Ellipsis, color = secondary)
            if (note.tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.height(22.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    note.tags.take(2).forEach { tag ->
                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text("#$tag", Modifier.padding(horizontal = 6.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(if (tile) 7.dp else 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(formatEpochDate(item.updatedAtEpochMillis), style = MaterialTheme.typography.labelSmall, color = secondary.copy(alpha = .82f), maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (hasImage) Icon(MonicaIcons.Action.image, stringResource(Res.string.migration_notes_note_has_image), Modifier.size(14.dp), tint = secondary)
                    Icon(MonicaIcons.Field.security, stringResource(Res.string.migration_notes_encrypted_storage), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = .65f))
                }
            }
        }
    }
    }
}

@Composable
private fun NoteSelectionBar(count: Int, onAll: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(28.dp), tonalElevation = 3.dp, shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Text(count.toString(), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.size(4.dp))
            listOf(Triple(MonicaIcons.Action.checklist, Res.string.migration_notes_select_all, onAll),
                Triple(MonicaIcons.Action.folder, Res.string.migration_notes_move_to_category, onMove),
                Triple(MonicaIcons.Action.delete, Res.string.migration_notes_delete, onDelete),
                Triple(MonicaIcons.Action.clear, Res.string.migration_notes_close, onClose)).forEach { (icon, label, action) ->
                IconButton(onClick = action, modifier = Modifier.size(40.dp)) { Icon(icon, stringResource(label), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
