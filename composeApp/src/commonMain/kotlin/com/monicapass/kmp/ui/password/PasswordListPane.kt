package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.heightIn
import com.monicapass.kmp.providers.ProviderSearchKind
import com.monicapass.kmp.ui.icons.EntryIconContent
import com.monicapass.kmp.ui.icons.resolveEntryIcon
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.presentation.PasswordSourceFilter
import com.monicapass.kmp.presentation.activeAuthenticatorPasswordId
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.DatabaseQuickFilterChip
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.components.FilterMenuButton
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.requestOpenProviderSource
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.secondary.rememberAuthenticatorClock

internal class PasswordListActions {
    val typeFilter = mutableStateOf<String?>(null)
    var showDisplayOptions by mutableStateOf(false)
    var openCollection by mutableStateOf<PasswordListCollection?>(null)
}

@Composable
internal fun PasswordMoreButton(
    state: VaultAppState,
    actions: PasswordListActions,
    onOpenCommonAccounts: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val sidebar = hasDatabaseSidebar
    var actionsMenuExpanded by remember { mutableStateOf(false) }
    val nearby = remember { com.monicapass.kmp.nearby.nearbySync() }
    var rtcOpen by remember(state.desktopSessionVersion) { mutableStateOf(false) }
    var nearbyOpen by remember(state.desktopSessionVersion) { mutableStateOf(false) }
    if (nearbyOpen && nearby == null && state.isUnlocked) {
        androidx.compose.material3.AlertDialog(onDismissRequest = { nearbyOpen = false },
            text = { Text(stringResource(Res.string.rtc_unavailable)) },
            confirmButton = { TextButton({ nearbyOpen = false }) { Text(stringResource(Res.string.close)) } })
    }
    if (nearbyOpen && nearby != null && state.isUnlocked) {
        if (state.steamForeground) NearbyDialog(state, nearby, rtcOpen) { nearbyOpen = false }
        else LaunchedEffect(Unit) { nearbyOpen = false }
    }
    var tokenReview by remember { mutableStateOf(false) }
    if (tokenReview && state.isUnlocked) AndroidTokenDialog(state) { tokenReview = false }
    Box {
        DesktopTooltip(stringResource(Res.string.more_options)) {
            IconButton(onClick = { actionsMenuExpanded = true }, modifier = Modifier.testTag("password-more-open")) {
                Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.more_options))
            }
        }
        MonicaDropdownMenu(
            expanded = actionsMenuExpanded,
            onDismissRequest = { actionsMenuExpanded = false }) {
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.display_options_menu_title)) },
                onClick = { actions.showDisplayOptions = true; actionsMenuExpanded = false },
                leadingIcon = { Icon(MonicaIcons.Action.filter, null) })
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.common_account_templates_title)) },
                onClick = { actionsMenuExpanded = false; onOpenCommonAccounts() },
                leadingIcon = { Icon(MonicaIcons.Field.account, null) })
            if (nearby != null) MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.nearby_menu_sync)) },
                onClick = { actionsMenuExpanded = false; rtcOpen = false; nearbyOpen = true },
                leadingIcon = { Icon(MonicaIcons.Action.sync, null) })
            if (nearby != null || isDesktopUi) MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.rtc_title)) },
                onClick = { actionsMenuExpanded = false; rtcOpen = true; nearbyOpen = true },
                leadingIcon = { Icon(MonicaIcons.Action.sync, null) })
            if (isDesktopUi) MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.import_data) + " · " + stringResource(Res.string.mdbx_token_collection)) },
                onClick = { actionsMenuExpanded = false; tokenReview = true },
                leadingIcon = { Icon(MonicaIcons.Navigation.passwords, null) })
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.timeline_title)) },
                onClick = { actions.openCollection = PasswordListCollection.TIMELINE; actionsMenuExpanded = false },
                leadingIcon = { Icon(MonicaIcons.Action.history, null) })
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.trash_bin)) },
                onClick = { actions.openCollection = PasswordListCollection.TRASH; actionsMenuExpanded = false },
                leadingIcon = { Icon(MonicaIcons.Action.delete, null) })
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.archive_page_title)) },
                onClick = { actions.openCollection = PasswordListCollection.ARCHIVE; actionsMenuExpanded = false },
                leadingIcon = { Icon(MonicaIcons.Action.archive, null) })
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.local_clear_filters)) },
                onClick = {
                    state.clearFilters(keepDatabase = sidebar)
                    actions.typeFilter.value = null
                    actionsMenuExpanded = false
                },
                leadingIcon = { Icon(MonicaIcons.Action.clear, null) })
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.nav_settings)) },
                onClick = {
                    onOpenSettings()
                    actionsMenuExpanded = false
                },
                leadingIcon = { Icon(MonicaIcons.Navigation.settings, null) })
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.local_lock_vault)) },
                onClick = {
                    state.lock()
                    actionsMenuExpanded = false
                },
                leadingIcon = { Icon(MonicaIcons.Navigation.passwords, null) })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordListPane(
    state: VaultAppState,
    onEntrySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    actions: PasswordListActions,
    moreButton: @Composable () -> Unit,
    onEditEntry: (String) -> Unit = onEntrySelected,
    immediateMouseSelection: Boolean = false,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    var menuWidth by remember { mutableStateOf(320.dp) }
    var searchExpanded by rememberSaveable { mutableStateOf(state.searchQuery.isNotBlank()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionAnchor by remember { mutableStateOf<String?>(null) }
    val nativeDetail = state.currentNativeRecord
    var activeRow by rememberSaveable(nativeDetail?.sourceKey, nativeDetail?.itemId) { mutableStateOf<String?>(null) }
    val listFocus = remember { FocusRequester() }
    val listScope = rememberCoroutineScope()
    com.monicapass.kmp.ui.platform.PlatformBackHandler(enabled = selectedIds.isNotEmpty()) { selectedIds = emptySet() }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var contextDeleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var contextMoveIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedStackKeys by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val listState = rememberLazyListState()
    val visibleEntries = state.visibleEntries
    val entries = state.entries
    var aggregateTypeFilter by actions.typeFilter
    val showPasswordEntries = aggregateTypeFilter == null
    val visibleProjectIds = remember(visibleEntries, entries, showPasswordEntries) {
        if (showPasswordEntries) expandPasswordProjectSelection(visibleEntries.mapTo(linkedSetOf(), VaultEntry::id), entries)
        else emptySet()
    }
    val clickSequence = remember { DesktopImmediateClickSequence() }
    val activeSelectedIds = selectedIds.intersect(visibleProjectIds)
    LaunchedEffect(visibleProjectIds) { selectedIds = selectedIds.intersect(visibleProjectIds) }
    val customization = state.uiCustomizationPreferences
    val nowSeconds = if (customization.passwordCardShowAuthenticator) rememberAuthenticatorClock().value / 1_000L else 0L

    val boundAuthenticators = remember(state.secureItems, customization.passwordCardShowAuthenticator) {
        if (customization.passwordCardShowAuthenticator) passwordCardAuthenticators(state.secureItems) else emptyMap()
    }
    LaunchedEffect(
        customization.passwordPageAggregateEnabled,
        customization.passwordPageVisibleContentTypes,
        customization.passwordListQuickFiltersEnabled,
        customization.passwordListQuickFilterItems,
        state.selectedPasswordSource,
    ) {
        aggregateTypeFilter = retainedAggregateTypeFilter(
            current = aggregateTypeFilter,
            customization = customization,
            sourceFilter = state.selectedPasswordSource,
        )
    }
    var indexRetry by remember { mutableStateOf(0) }
    val nativeIndex = rememberNativePasswordIndex(state, indexRetry)

    val sidebar = hasDatabaseSidebar
    Column(modifier.fillMaxSize().testTag("password_list_pane").onSizeChanged { size ->
        menuWidth = with(density) { (size.width.toDp() - 24.dp).coerceIn(200.dp, 420.dp) }
    }) {
        val filterButton: @Composable () -> Unit = {
            Box {
                val count = state.selectedTags.size + state.passwordFilterOptions.quick.size + state.passwordCredentialTypes.size +
                    listOf(!sidebar && (state.selectedPasswordSourceKey != null || state.selectedPasswordSource != PasswordSourceFilter.ALL),
                        state.passwordFolderFilter != null || state.selectedCategory != null).count { isDesktopUi && it }
                FilterMenuButton(count, "password_filter_open") { categoryMenuExpanded = true }
                // Closed menus keep their dialog state without tracking every divider movement.
                PasswordFilterMenu(state, nativeIndex, categoryMenuExpanded, if (categoryMenuExpanded) menuWidth else 320.dp) {
                    categoryMenuExpanded = false
                }
            }
        }
        if (!isDesktopUi) ExpressiveTopBar(
            title = passwordListTitle(state),
            modifier = Modifier.testTag("password-toolbar"),
            searchQuery = state.searchQuery,
            onSearchQueryChange = { state.searchQuery = it },
            searchExpanded = searchExpanded,
            onSearchExpandedChange = { searchExpanded = it },
        ) {
            filterButton()
            IconButton(onClick = { searchExpanded = true }) {
                Icon(MonicaIcons.Action.search, contentDescription = stringResource(Res.string.search))
            }
            moreButton()
        }

        if (!isDesktopUi && activeSelectedIds.isEmpty()) NativeSourceTiles(state.providers)
        if (activeSelectedIds.isNotEmpty()) PasswordSelectionBar(state, activeSelectedIds, visibleProjectIds) { selectedIds = it.intersect(visibleProjectIds) }
        if (isDesktopUi || customization.passwordListQuickFiltersEnabled) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (customization.passwordListQuickFiltersEnabled) {
                    PasswordQuickFilters(state, customization, Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (isDesktopUi) filterButton()
            }
        }
        if (customization.passwordListCategoryQuickFiltersEnabled) {
            PasswordCategoryQuickFilters(state, nativeIndex)
        }
        Spacer(Modifier.height(8.dp))

        val entryGroups = remember(
            visibleEntries,
            customization.passwordGroupMode,
            customization.passwordWebsiteStackMatchMode,
        ) {
            groupPasswordEntries(
                visibleEntries.distinctBy { it.passwordProjectKey() },
                customization.passwordGroupMode,
                customization.passwordWebsiteStackMatchMode,
            )
        }
        val supplementalItems = remember(
            state.secureItems,
            state.passkeys,
            state.categoryRecords,
            state.searchQuery,
            state.favoriteOnly,
            state.notesOnly,
            state.authenticatorOnly,
            state.attachmentsOnly,
            state.selectedCategory,
            state.selectedPasswordSource,
            state.selectedTags,
            customization.passwordPageAggregateEnabled,
            customization.passwordPageVisibleContentTypes,
            aggregateTypeFilter,
        ) {
            buildPasswordSupplementalItems(state, customization, aggregateTypeFilter)
        }
        val stackMode = customization.stackCardMode
        val selectionUnits = remember(showPasswordEntries, entryGroups, stackMode, expandedStackKeys) {
            if (!showPasswordEntries) emptyMap() else entryGroups.flatMap { group ->
                val expanded = stackMode == UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED || group.key in expandedStackKeys
                if (!expanded && group.entries.size > 1) {
                    val cover = group.entries.first().id
                    val members = if (group.key.startsWith("manual:")) group.entries.map { it.id } else listOf(cover)
                    listOf(cover to members)
                } else group.entries.map { it.id to listOf(it.id) }
            }.toMap()
        }
        val orderedRowIds = remember(selectionUnits) { selectionUnits.keys.toList() }
        LaunchedEffect(Unit) { if (isDesktopUi && !state.isAddDialogOpen && activeRow in orderedRowIds) listFocus.requestFocus() }
        // Capturing lambdas carry the current selection through skippable card compositions.
        // Local function references compare equal even when their captured selection changes.
        val modifySelection: (String, Boolean, Boolean) -> Unit = { id, control, shift ->
            val covers = selectionUnits.filterValues { members -> members.all { it in activeSelectedIds } }.keys
            val next = desktopRangeSelection(orderedRowIds, covers, selectionAnchor, id, control, shift)
            selectedIds = expandPasswordProjectSelection(next.ids.flatMap { selectionUnits[it].orEmpty() }.toSet(), state.entries).intersect(visibleProjectIds)
            selectionAnchor = next.anchor
            activeRow = id
            runCatching { listFocus.requestFocus() }
        }
        val editLabel = stringResource(Res.string.edit)
        val openLabel = stringResource(Res.string.desktop_open_details)
        val deleteLabel = stringResource(Res.string.delete)
        val favoriteLabel = stringResource(Res.string.favorite)
        val moveLabel = stringResource(Res.string.move_to_category)
        val selectLabel = stringResource(Res.string.desktop_select_item)
        val selectedProjectCount = remember(activeSelectedIds, entries) {
            if (activeSelectedIds.isEmpty()) 0 else passwordProjectSelectionCount(activeSelectedIds, entries)
        }
        val contextActions: (VaultEntry) -> List<DesktopMenuAction> = { entry ->
            // A single row always targets one project. Expand its credentials only on action.
            val selected = entry.id in activeSelectedIds
            fun targetIds() = if (selected) activeSelectedIds else expandPasswordProjectSelection(setOf(entry.id), entries)
            listOf(
                DesktopMenuAction(openLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.OPEN,
                    singleItemOnly = true, icon = MonicaIcons.Field.document) { onEntrySelected(entry.id) },
                DesktopMenuAction(editLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.EDIT,
                    singleItemOnly = true, icon = MonicaIcons.Action.edit) { onEditEntry(entry.id) },
                DesktopMenuAction(selectLabel, group = DesktopMenuGroup.SELECTION, shortcut = DesktopMenuShortcut.SELECT,
                    icon = MonicaIcons.Action.checklist) { modifySelection(entry.id, true, false) },
                DesktopMenuAction(favoriteLabel, group = DesktopMenuGroup.ORGANIZE,
                    icon = MonicaIcons.Action.favorite) { state.toggleEntriesFavorite(targetIds()) },
                DesktopMenuAction(moveLabel, group = DesktopMenuGroup.ORGANIZE,
                    icon = MonicaIcons.Action.folder) { contextMoveIds = targetIds() },
                DesktopMenuAction(deleteLabel, icon = MonicaIcons.Action.delete, destructive = true) { contextDeleteIds = targetIds() },
            ).withDesktopSelectionScope(if (selected) selectedProjectCount else 1)
        }
        val nativeRows = nativePasswordRows(state, nativeIndex).takeIf { showPasswordEntries }.orEmpty()
        val totalItemCount = nativeRows.size + (if (showPasswordEntries) entryGroups.sumOf { it.entries.size } else 0) + supplementalItems.size
        val hasActiveFilters = state.selectedTags.isNotEmpty() || state.passwordFilterOptions.quick.isNotEmpty() || state.passwordCredentialTypes.isNotEmpty() ||
            !sidebar && (state.selectedPasswordSourceKey != null || state.selectedPasswordSource != PasswordSourceFilter.ALL) ||
            state.passwordFolderFilter != null || state.selectedCategory != null || aggregateTypeFilter != null
        val desktop = isDesktopUi
        val colors = MaterialTheme.colorScheme
        if (totalItemCount == 0) {
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val includeNative = showPasswordEntries && state.selectedPasswordSourceKey != "local" &&
                        state.selectedPasswordSource != com.monicapass.kmp.presentation.PasswordSourceFilter.LOCAL
                    val failed = includeNative && nativeIndex.hasFailureFor(state)
                    if (desktop) {
                        Surface(
                            modifier = Modifier.size(64.dp),
                            shape = MaterialShapes.Cookie9Sided.toShape(),
                            color = if (failed) colors.errorContainer else colors.surfaceContainerHigh,
                            contentColor = if (failed) colors.onErrorContainer else colors.onSurfaceVariant,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (failed) MonicaIcons.Field.warning else MonicaIcons.Action.search,
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    } else {
                        Icon(
                            MonicaIcons.Action.search,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = stringResource(when {
                            includeNative && nativeIndex.loading -> Res.string.loading
                            failed -> Res.string.kmp_filter_source_changed
                            else -> Res.string.no_results
                        }),
                        style = if (desktop) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant,
                    )
                    if (failed) {
                        if (desktop) {
                            FilledTonalButton(onClick = { indexRetry++ }, shapes = ButtonDefaults.shapes()) {
                                Icon(MonicaIcons.Action.refresh, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.local_retry))
                            }
                        } else {
                            TextButton(onClick = { indexRetry++ }) {
                                Text(stringResource(Res.string.local_retry))
                            }
                        }
                    } else if (desktop && hasActiveFilters) {
                        FilledTonalButton(
                            onClick = {
                                state.clearFilters(keepDatabase = sidebar)
                                aggregateTypeFilter = null
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Icon(MonicaIcons.Action.clear, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.local_clear_filters))
                        }
                    }
                }
            }
        } else {
            // Stacks sort ahead of single credentials and have individual outer shells.
            val firstSingle = remember(entryGroups) { entryGroups.indexOfFirst { it.entries.size == 1 } }
            val localDetailId = activeRow?.takeIf { it in selectionUnits } ?: state.selectedEntryId?.takeIf { nativeDetail == null }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 18.dp, end = if (desktop) 26.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(if (state.searchQuery.isNotBlank()) MonicaIcons.Action.search else MonicaIcons.Action.bulletList,
                    null, Modifier.size(16.dp), tint = colors.primary)
                Text(stringResource(Res.string.local_item_count, totalItemCount), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hasActiveFilters) {
                    TextButton(modifier = Modifier.widthIn(max = 168.dp), onClick = {
                        state.clearFilters(keepDatabase = sidebar)
                        aggregateTypeFilter = null
                    }, shapes = ButtonDefaults.shapes(), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(MonicaIcons.Action.clear, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(Res.string.local_clear_filters), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            DesktopItemContextMenu(state.entries.firstOrNull { it.id == localDetailId }?.let(contextActions).orEmpty(), keyboardOnly = true) {
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("password_list").focusRequester(listFocus)
                    .desktopListKeyboardNavigation(orderedRowIds, activeRow,
                        pageSize = listState::keyboardPageSize,
                        onActiveChange = { id ->
                            activeRow = id
                            listScope.launch {
                                val index = entryGroups.indexOfFirst { group -> group.entries.any { it.id == id } }
                                if (index >= 0) listState.revealKeyboardItem(index + nativeRows.size, state.reduceAnimations)
                            }
                        },
                        onOpen = onEntrySelected, onEdit = { id ->
                            state.entries.firstOrNull { it.id == id }?.let { entry ->
                                contextActions(entry).firstOrNull { it.shortcut == DesktopMenuShortcut.EDIT && it.available }?.action?.invoke()
                            }
                        },
                        onSelectAll = { selectedIds = visibleProjectIds },
                        onToggleSelection = { modifySelection(it, true, false) },
                        onRangeSelection = { anchor, id -> if (selectionAnchor == null) selectionAnchor = anchor; modifySelection(id, false, true) }),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = if (desktop) 26.dp else 16.dp, top = if (desktop) 4.dp else 8.dp, bottom = if (desktop) 24.dp else 104.dp),
                verticalArrangement = Arrangement.spacedBy(if (desktop) 4.dp else 8.dp),
            ) {
                items(nativeRows.size, key = { i -> val row = nativeRows[i]; listOf(row.source.kind.name,row.source.id,row.summary.id).joinToString(prefix = "native:", separator = "") { "${it.length}:$it" } }) { i ->
                    val row = nativeRows[i]
                    val openNative = {
                        if (desktop) state.desktopWorkspace.requestLeave {
                            activeRow = null
                            selectionAnchor = null
                            state.isAddDialogOpen = false
                            state.desktopWorkspace.resetEditors()
                            state.openNativePassword(row.source, row.summary.id)
                        } else state.providers.openNativeLogin(row.source, row.summary.id, fromPasswordList = true)
                    }
                    val selected = localDetailId == null && nativeDetail?.sourceKey == row.source.sourceKey &&
                        nativeDetail.itemId == row.summary.id
                    NativePasswordCard(row, selected, customization, openNative, i, nativeRows.size, state.reduceAnimations)
                }
                if (showPasswordEntries) itemsIndexed(entryGroups, key = { _, group -> group.key }) { index, group ->
                    val expanded = customization.stackCardMode ==
                        UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED || group.key in expandedStackKeys
                    // End any tap waiting for a double-click when the user opens or leaves the editor.
                    androidx.compose.runtime.key(state.isAddDialogOpen, immediateMouseSelection) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalDesktopImmediateClickSequence provides clickSequence.takeIf { immediateMouseSelection && !state.isAddDialogOpen },
                        ) {
                            PasswordStackCard(
                                entries = group.entries, expanded = expanded,
                                rowIndex = index - firstSingle, rowCount = entryGroups.size - firstSingle,
                                alwaysExpanded = customization.stackCardMode == UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED,
                                onToggleExpand = { expandedStackKeys = if (expanded) expandedStackKeys - group.key else expandedStackKeys + group.key },
                                selectedIds = activeSelectedIds, detailId = localDetailId,
                                onSelectGroup = if (group.key.startsWith("manual:")) ({
                                    selectedIds = togglePasswordGroupSelection(activeSelectedIds, group.entries, state.entries)
                                }) else null,
                                onSelect = { id ->
                                    selectionAnchor = id; activeRow = id; runCatching { listFocus.requestFocus() }
                                    if (activeSelectedIds.isNotEmpty()) selectedIds = togglePasswordProjectSelection(activeSelectedIds, id, state.entries)
                                    else onEntrySelected(id)
                                },
                                onLongClick = { id -> selectedIds = togglePasswordProjectSelection(activeSelectedIds, id, state.entries) },
                                onFavorite = { id -> state.toggleEntriesFavorite(expandPasswordProjectSelection(setOf(id), state.entries)) },
                                onCover = state::setEntryGroupCover, customization = customization,
                                nowSeconds = nowSeconds + state.totpTimeOffsetSeconds, reduceAnimations = state.reduceAnimations,
                                boundAuthenticators = boundAuthenticators,
                                modifier = if (state.reduceAnimations) Modifier else Modifier.animateItem(),
                                onEdit = onEditEntry,
                                onModifiedSelect = modifySelection,
                                contextActions = contextActions,
                            )
                        }
                    }
                }

                itemsIndexed(supplementalItems, key = { _, item -> item.stableId }) { index, item ->
                    PasswordSupplementalCard(
                        item = item,
                        onClick = { item.open(state) },
                        rowIndex = index,
                        rowCount = supplementalItems.size,
                        reduceAnimations = state.reduceAnimations,
                        customization = customization,
                        nowSeconds = nowSeconds + state.totpTimeOffsetSeconds,
                    )
                }
            }
            DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            }
        }
    }
    if (actions.showDisplayOptions) PasswordDisplayOptionsSheet(customization, state::updateUiCustomizationPreferences) { actions.showDisplayOptions = false }
    actions.openCollection?.let { collection -> PasswordCollectionSheet(collection, state, onEntrySelected) { actions.openCollection = null } }
    if (contextDeleteIds.isNotEmpty()) PasswordDestructiveDialog(
        stringResource(Res.string.vault_batch_delete_title, passwordProjectSelectionCount(contextDeleteIds, state.entries)),
        stringResource(Res.string.vault_batch_delete_message), stringResource(Res.string.delete),
        { contextDeleteIds = emptySet() }, {
            state.deleteEntries(contextDeleteIds.intersect(visibleProjectIds))
            contextDeleteIds = emptySet(); selectedIds = emptySet()
        },
    )
    if (contextMoveIds.isNotEmpty()) androidx.compose.material3.AlertDialog(
        onDismissRequest = { contextMoveIds = emptySet() },
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.move_to_category)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CategoryChoiceItem(stringResource(Res.string.category_none)) {
                state.moveEntriesToCategory(contextMoveIds.intersect(visibleProjectIds), null); contextMoveIds = emptySet()
            }
            state.categoryRecords.sortedBy { it.sortOrder }.forEach { category ->
                CategoryChoiceItem(category.name) {
                    state.moveEntriesToCategory(contextMoveIds.intersect(visibleProjectIds), category.id); contextMoveIds = emptySet()
                }
            }
        } }, confirmButton = {}, dismissButton = { TextButton(onClick = { contextMoveIds = emptySet() }) { Text(stringResource(Res.string.cancel)) } },
    )

}

@Composable
private fun PasswordQuickFilters(
    state: VaultAppState,
    customization: UiCustomizationPreferences,
    modifier: Modifier,
) {
    val scroll = rememberScrollState()
    val hasSources = state.providers.sourceTiles().isNotEmpty() || state.selectedPasswordSourceKey != null ||
        state.selectedPasswordSource != PasswordSourceFilter.ALL
    val surface = MaterialTheme.colorScheme.surface
    val edgeFade = if (!isDesktopUi) Modifier else Modifier.drawWithContent {
        drawContent()
        val rtl = layoutDirection == LayoutDirection.Rtl
        val edge = minOf(48.dp.toPx(), size.width / 2)
        if (edge > 0 && (if (rtl) scroll.canScrollForward else scroll.canScrollBackward)) {
            drawRect(Brush.horizontalGradient(listOf(surface, surface.copy(alpha = 0f)), endX = edge))
        }
        if (edge > 0 && (if (rtl) scroll.canScrollBackward else scroll.canScrollForward)) {
            drawRect(Brush.horizontalGradient(listOf(surface.copy(alpha = 0f), surface), startX = size.width - edge))
        }
    }
    Row(
        modifier = modifier.testTag("password_quick_shortcuts").then(edgeFade)
            .desktopHorizontalWheel(scroll).horizontalScroll(scroll).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isDesktopUi && !hasDatabaseSidebar && hasSources) {
            val selectedKey = state.selectedPasswordSourceKey ?: when (state.selectedPasswordSource) {
                PasswordSourceFilter.LOCAL -> "local"
                else -> null
            }
            val fallbackLabel = when (state.selectedPasswordSource) {
                PasswordSourceFilter.KEEPASS -> "KeePass"
                PasswordSourceFilter.BITWARDEN -> "Bitwarden"
                PasswordSourceFilter.MDBX -> "MDBX"
                else -> null
            }
            DatabaseQuickFilterChip(
                state = state,
                selectedSourceKey = selectedKey,
                isAllSelected = state.selectedPasswordSourceKey == null && state.selectedPasswordSource == PasswordSourceFilter.ALL,
                fallbackLabel = fallbackLabel,
                chipTag = "shortcut_database_filter",
                menuTagPrefix = "shortcut_source",
                onSelectAll = { state.selectPasswordDatabase(null) },
                onSelectLocal = { state.selectPasswordDatabase("local", PasswordSourceFilter.LOCAL) },
                onSelectTile = { tile ->
                    val kind = PasswordSourceFilter.valueOf(tile.kind.name)
                    if (tile.open) state.selectPasswordDatabase(tile.key, kind)
                    else requestOpenProviderSource(state, tile) { state.selectPasswordDatabase(tile.key, kind) }
                },
            )
        }
        (customization.passwordFilterQuickOrder + customization.passwordListQuickFilterItems).distinct()
            .filter { it in customization.passwordListQuickFilterItems && it in com.monicapass.kmp.presentation.PasswordFilterOptions.QUICK_FILTERS }.forEach { item ->
            PasswordQuickFilterChip(state, item, "shortcut_quick_")
        }
    }
}

@Composable
private fun AggregateFilterChip(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
    )
}

@Composable
internal fun PasswordCategoryQuickFilters(state: VaultAppState, index: NativePasswordIndex) {
    val local = state.categoryRecords.filter { it.bitwardenVaultId == null && it.bitwardenFolderId == null && it.mdbxDatabaseId == null }
    val localVisible = state.selectedPasswordSourceKey in setOf(null, "local") &&
        state.selectedPasswordSource in setOf(PasswordSourceFilter.ALL, PasswordSourceFilter.LOCAL)
    val native = index.folders.filter { state.selectedPasswordSourceKey == null || it.source.sourceKey == state.selectedPasswordSourceKey }
    if ((!localVisible || local.isEmpty()) && native.isEmpty()) return
    val scroll = rememberScrollState()
    Row(Modifier.fillMaxWidth().testTag("password_category_shortcuts").desktopHorizontalWheel(scroll).horizontalScroll(scroll).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExpressiveFilterChip(animated = !state.reduceAnimations,
            selected = state.passwordFolderFilter == null && state.selectedCategory == null,
            onClick = { state.selectPasswordFolder(null) }, label = { Text(stringResource(Res.string.kmp_ui_all_categories)) },
            leadingIcon = { Icon(MonicaIcons.Action.folder, null, Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize)) }, modifier = Modifier.testTag("shortcut_category_all"))
        if (localVisible) local.sortedWith(compareBy<VaultCategory> { it.sortOrder }.thenBy { it.name }).forEach { category ->
            val selected = state.passwordFolderFilter?.let { it.sourceKey == "local" && it.id == category.id } == true
            ExpressiveFilterChip(animated = !state.reduceAnimations, selected = selected,
                onClick = { state.selectPasswordFolder(if (selected) null else com.monicapass.kmp.presentation.PasswordFolderFilter(
                    "local", category.id, category.name, local.filter { it.id == category.id || it.name.startsWith(category.name + "/") }.mapTo(hashSetOf()) { it.id })) },
                label = { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp)) },
                leadingIcon = { Icon(MonicaIcons.Action.folder, null, Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize)) }, modifier = Modifier.testTag("shortcut_category_${category.id}"))
        }
        native.forEach { folder ->
            val selected = state.passwordFolderFilter?.let { it.sourceKey == folder.source.sourceKey && it.id == folder.folder.id } == true
            ExpressiveFilterChip(animated = !state.reduceAnimations, selected = selected, onClick = {
                if (folder.source.current()) state.selectPasswordFolder(if (selected) null else com.monicapass.kmp.presentation.PasswordFolderFilter(
                    folder.source.sourceKey, folder.folder.id, folder.path, folder.descendants))
            }, label = { Text(if (state.selectedPasswordSourceKey == null) "${folder.source.name} · ${folder.path}" else folder.path,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp)) },
                leadingIcon = { Icon(MonicaIcons.Action.folder, null, Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize)) }, modifier = Modifier.testTag("shortcut_native_folder_${folder.folder.id}"))
        }
    }
}

internal data class PasswordEntryGroup(val key: String, val entries: List<VaultEntry>)

private sealed interface PasswordSupplementalItem {
    val stableId: String
    val title: String
    val subtitle: String
    val isFavorite: Boolean
    val updatedAtEpochMillis: Long

    data class Secure(val value: VaultSecureItem) : PasswordSupplementalItem {
        override val stableId = "secure:${value.id}"
        override val title = value.title
        override val subtitle = when (value.itemType) {
            VaultSecureItemType.AUTHENTICATOR -> listOf(value.authenticator?.issuer, value.authenticator?.accountName)
            VaultSecureItemType.NOTE -> listOf(value.note?.tags?.joinToString(" · "), value.note?.content)
            VaultSecureItemType.BANK_CARD -> listOf(value.bankCard?.bankName, value.bankCard?.cardholderName)
            VaultSecureItemType.DOCUMENT -> listOf(value.document?.fullName, value.document?.let {
                com.monicapass.kmp.domain.maskDocumentNumberForPreview(it.documentNumber, it.documentType)
            })
            VaultSecureItemType.BILLING_ADDRESS -> listOf(value.billingAddress?.fullName, value.billingAddress?.city)
            VaultSecureItemType.PAYMENT_ACCOUNT -> listOf(value.paymentAccount?.provider, value.paymentAccount?.accountName)
        }.filterNotNull().filter(String::isNotBlank).joinToString(" · ")
        override val isFavorite = value.isFavorite
        override val updatedAtEpochMillis = value.updatedAtEpochMillis
    }

    data class Passkey(val value: VaultPasskey) : PasswordSupplementalItem {
        override val stableId = "passkey:${value.id}"
        override val title = value.displayTitle()
        override val subtitle = listOf(value.rpName.ifBlank { value.rpId }, value.userName)
            .filter(String::isNotBlank).joinToString(" · ")
        override val isFavorite = value.isFavorite
        override val updatedAtEpochMillis = value.lastUsedAtEpochMillis
    }
}

private fun buildPasswordSupplementalItems(
    state: VaultAppState,
    customization: UiCustomizationPreferences,
    aggregateTypeFilter: String?,
): List<PasswordSupplementalItem> {
    if (state.selectedTags.isNotEmpty() || !customization.passwordPageAggregateEnabled || state.selectedPasswordSource != PasswordSourceFilter.ALL) {
        return emptyList()
    }
    val enabledTypes = customization.passwordPageVisibleContentTypes.toSet()
    val selectedCategoryId = state.selectedCategory
        ?.takeUnless { it == "未分类" }
        ?.let { selectedName -> state.categoryRecords.firstOrNull { it.name == selectedName }?.id }
    fun matchesCategory(categoryId: String?): Boolean = when (state.selectedCategory) {
        null -> true
        "未分类" -> categoryId == null
        else -> categoryId == selectedCategoryId
    }
    fun secureContentType(type: VaultSecureItemType): String = when (type) {
        VaultSecureItemType.AUTHENTICATOR -> UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR
        VaultSecureItemType.NOTE -> UiCustomizationPreferences.PASSWORD_CONTENT_NOTE
        else -> UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET
    }

    val secureItems = state.visibleSecureItems()
        .asSequence()
        .filter(VaultSecureItem::isStandalonePasswordSupplemental)
        .filter { secureContentType(it.itemType) in enabledTypes }
        .filter { aggregateTypeFilter == null || secureContentType(it.itemType) == aggregateTypeFilter }
        .filter { matchesCategory(it.categoryId) }
        .filter { !state.favoriteOnly || it.isFavorite }
        .filter { !state.authenticatorOnly || it.itemType == VaultSecureItemType.AUTHENTICATOR }
        .filter { !state.notesOnly || it.itemType == VaultSecureItemType.NOTE }
        .filter {
            !state.attachmentsOnly || it.attachments.any { attachment -> !attachment.isDeleted } ||
                it.imageReferences.isNotEmpty()
        }
        .map { PasswordSupplementalItem.Secure(it) }

    val passkeyItems = if (
        UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY in enabledTypes &&
        (aggregateTypeFilter == null || aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY) &&
        !state.authenticatorOnly && !state.notesOnly && !state.attachmentsOnly
    ) {
        state.visiblePasskeys.asSequence()
            .filter(VaultPasskey::isStandalonePasswordSupplemental)
            .filter { matchesCategory(it.categoryId) }
            .filter { !state.favoriteOnly || it.isFavorite }
            .map { PasswordSupplementalItem.Passkey(it) }
    } else {
        emptySequence()
    }
    return (secureItems + passkeyItems)
        .sortedWith(
            compareByDescending<PasswordSupplementalItem> { it.isFavorite }
                .thenByDescending(PasswordSupplementalItem::updatedAtEpochMillis)
                .thenBy { it.title.lowercase() },
        )
        .toList()
}

@Composable
private fun NativePasswordCard(
    row: NativePasswordRow,
    selected: Boolean,
    customization: UiCustomizationPreferences,
    onClick: () -> Unit,
    rowIndex: Int,
    rowCount: Int,
    reduceAnimations: Boolean,
) {
    val summary = row.summary
    val website = remember(summary.previewUrl) {
        com.monicapass.kmp.providers.passwordWebsitePreview(summary.previewUrl)
    }
    val matched = remember(website, summary.previewTitle) {
        resolveEntryIcon(VaultEntry.ICON_TYPE_NONE, null, website, summary.previewTitle).matched
    }
    val sourceIcon = when (row.source.kind) {
        ProviderSearchKind.KEEPASS -> MonicaIcons.Field.key
        ProviderSearchKind.BITWARDEN -> MonicaIcons.Settings.shield
        ProviderSearchKind.MDBX -> MonicaIcons.Settings.storage
        ProviderSearchKind.LOCAL -> MonicaIcons.Field.source
    }
    PasswordResultRow(
        title = summary.previewTitle,
        trailing = { ResultActions(summary.facts.favorite) },
        rowIndex = rowIndex,
        rowCount = rowCount,
        reduceAnimations = reduceAnimations,
        selected = selected,
        onClick = onClick,
        showIcon = shouldShowPasswordPageCardIcon(customization, matched),
        icon = {
            EntryIconContent(VaultEntry.ICON_TYPE_NONE, null, website, summary.previewTitle,
                defaultIcon = MonicaIcons.Field.key, size = 22.dp,
                initialWhenUnmatched = customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL)
        },
    ) {
        val fields = customization.passwordCardDisplayFields.mapNotNull { field ->
            when (field) {
                UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> MonicaIcons.Field.account to summary.previewUsername
                UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> MonicaIcons.Field.website to website
                else -> null
            }?.takeIf { it.second.isNotBlank() }
        }
        fields.forEachIndexed { index, (icon, value) ->
            PasswordCardField(icon, maskCardNumbersInPasswordPreview(value), prominent = index == 0)
        }
        DesktopTooltip(row.source.name) {
            DesktopMetaPill(row.source.name, Modifier.widthIn(max = 152.dp), icon = sourceIcon)
        }
    }
}

@Composable
private fun ResultActions(favorite: Boolean) {
    if (favorite) {
        Icon(MonicaIcons.Action.favorite, stringResource(Res.string.kmp_ui_favorited),
            Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    }
    Icon(MonicaIcons.Navigation.forward, stringResource(Res.string.providers_open),
        Modifier.padding(horizontal = 8.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PasswordSupplementalCard(
    item: PasswordSupplementalItem,
    onClick: () -> Unit,
    customization: UiCustomizationPreferences,
    nowSeconds: Long,
    rowIndex: Int,
    rowCount: Int,
    reduceAnimations: Boolean,
) {
    val authenticatorData = item.authenticatorData()
    val authenticatorCode = if (customization.passwordCardShowAuthenticator && authenticatorData != null) {
        generateVaultOtp(authenticatorData, nowSeconds).takeIf(String::isNotEmpty)
    } else {
        null
    }
    val displayValues = visiblePasswordCardFields(
        customization = customization,
        hasAuthenticator = authenticatorCode != null,
    ).mapNotNull { field -> item.passwordCardFieldValue(field)?.let { field to it } }
    val hasSourceIcon = item.hasSourceIcon()
    val showIcon = shouldShowPasswordPageCardIcon(customization, hasSourceIcon)
    PasswordResultRow(
        title = item.title,
        selected = false,
        trailing = { ResultActions(item.isFavorite) },
        rowIndex = rowIndex,
        rowCount = rowCount,
        reduceAnimations = reduceAnimations,
        onClick = onClick,
        showIcon = showIcon,
        icon = {
            if (!hasSourceIcon && customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL) {
                Text(item.iconInitial(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            } else {
                Icon(item.typeIcon(), null, Modifier.size(22.dp))
            }
        },
    ) {
        displayValues.forEachIndexed { index, (field, value) ->
            val icon = if (field == UiCustomizationPreferences.PASSWORD_FIELD_USERNAME) MonicaIcons.Field.account else MonicaIcons.Field.website
            PasswordCardField(icon, maskCardNumbersInPasswordPreview(value), prominent = index == 0)
        }
        if (authenticatorCode != null) PasswordOtpPill(authenticatorCode, authenticatorData, nowSeconds)
    }
}

private fun PasswordSupplementalItem.passwordCardFieldValue(field: String): String? = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> when (this) {
        is PasswordSupplementalItem.Passkey -> value.userDisplayName.ifBlank { value.userName }
        is PasswordSupplementalItem.Secure -> when (value.itemType) {
            VaultSecureItemType.NOTE -> ""
            else -> subtitle
        }
    }
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> when (this) {
        is PasswordSupplementalItem.Passkey -> value.rpId
        is PasswordSupplementalItem.Secure -> value.authenticator?.issuer.orEmpty()
            .takeIf { value.itemType == VaultSecureItemType.AUTHENTICATOR }
            .orEmpty()
    }
    else -> ""
}.takeIf(String::isNotBlank)

private fun PasswordSupplementalItem.authenticatorData(): VaultAuthenticatorData? =
    (this as? PasswordSupplementalItem.Secure)?.value?.authenticator

private fun PasswordSupplementalItem.hasSourceIcon(): Boolean = when (this) {
    is PasswordSupplementalItem.Passkey -> !value.iconUrl.isNullOrBlank()
    is PasswordSupplementalItem.Secure -> value.authenticator?.let { data ->
        data.customIconType != VaultEntry.ICON_TYPE_NONE && !data.customIconValue.isNullOrBlank()
    } == true
}

private fun PasswordSupplementalItem.typeIcon() = when (this) {
    is PasswordSupplementalItem.Passkey -> MonicaIcons.Navigation.passkey
    is PasswordSupplementalItem.Secure -> when (value.itemType) {
        VaultSecureItemType.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
        VaultSecureItemType.NOTE -> MonicaIcons.Navigation.notes
        else -> MonicaIcons.Navigation.wallet
    }
}

private fun PasswordSupplementalItem.iconInitial(): String = sequenceOf(
    when (this) {
        is PasswordSupplementalItem.Passkey -> value.rpId
        is PasswordSupplementalItem.Secure -> value.authenticator?.issuer
    },
    title,
).mapNotNull { source -> source?.trim()?.firstOrNull { !it.isWhitespace() } }
    .firstOrNull()
    ?.uppercaseChar()
    ?.toString()
    ?: "#"

private fun PasswordSupplementalItem.open(state: VaultAppState) {
    when (this) {
        is PasswordSupplementalItem.Passkey -> {
            state.selectDestination(VaultDestination.PASSKEY)
            state.openPasskeyDetail(value.id)
        }
        is PasswordSupplementalItem.Secure -> {
            val destination = when (value.itemType) {
                VaultSecureItemType.AUTHENTICATOR -> VaultDestination.AUTHENTICATOR
                VaultSecureItemType.NOTE -> VaultDestination.NOTES
                else -> VaultDestination.WALLET
            }
            state.selectDestination(destination)
            if (value.itemType == VaultSecureItemType.AUTHENTICATOR) {
                state.openSecondaryEditor(value.id)
            } else {
                state.openSecondaryDetail(value.id)
            }
        }
    }
}

internal fun groupPasswordEntries(
    entries: List<VaultEntry>,
    groupMode: String,
    websiteMatchMode: String,
): List<PasswordEntryGroup> {
    // groupBy retains the first occurrence of each key and the row order within a group.
    val groups = entries.groupBy { passwordGroupKey(it, groupMode, websiteMatchMode) }
    val stacks = ArrayList<PasswordEntryGroup>()
    val singles = ArrayList<PasswordEntryGroup>()
    for ((key, members) in groups) {
        if (members.size == 1) {
            singles.add(PasswordEntryGroup(key, members))
        } else {
            stacks.add(PasswordEntryGroup(key, members.sortedByDescending { it.isGroupCover }))
        }
    }
    return stacks + singles
}

internal fun passwordGroupKey(entry: VaultEntry, groupMode: String, websiteMatchMode: String) =
    com.monicapass.kmp.presentation.passwordGroupKey(entry, groupMode, websiteMatchMode)
internal fun passwordGroupWebsite(value: String, matchMode: String) =
    com.monicapass.kmp.presentation.passwordGroupWebsite(value, matchMode)

// Never guess which code to display when more than one authenticator points to the same account.
internal fun passwordCardAuthenticators(items: List<VaultSecureItem>): Map<String, VaultAuthenticatorData> {
    val byPassword = mutableMapOf<String, VaultAuthenticatorData>()
    val ambiguous = mutableSetOf<String>()
    for (item in items) {
        val id = item.activeAuthenticatorPasswordId() ?: continue
        if (id in ambiguous) continue
        if (byPassword.remove(id) != null) ambiguous.add(id)
        else byPassword[id] = checkNotNull(item.authenticator)
    }
    return byPassword
}

internal fun VaultEntry.cardAuthenticator(bound: VaultAuthenticatorData?): VaultAuthenticatorData? =
    if (authenticatorKey.isNotBlank()) parsePasswordCardAuthenticator(authenticatorKey.trim()) else bound

internal fun VaultEntry.authenticatorCardCode(nowSeconds: Long, bound: VaultAuthenticatorData? = null): String? =
    cardAuthenticator(bound)?.cardCode(nowSeconds)

internal fun VaultAuthenticatorData.cardCode(nowSeconds: Long): String? =
    runCatching { generateVaultOtp(this, nowSeconds).takeIf(String::isNotEmpty) }.getOrNull()

internal fun retainedAggregateTypeFilter(
    current: String?,
    customization: UiCustomizationPreferences,
    sourceFilter: PasswordSourceFilter,
): String? {
    if (current == null || !customization.passwordPageAggregateEnabled ||
        sourceFilter != PasswordSourceFilter.ALL || !customization.passwordListQuickFiltersEnabled ||
        current !in customization.passwordPageVisibleContentTypes
    ) {
        return null
    }
    val requiredQuickFilter = when (current) {
        UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET ->
            UiCustomizationPreferences.QUICK_FILTER_CARD_WALLET
        UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> UiCustomizationPreferences.QUICK_FILTER_PASSKEY
        UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> UiCustomizationPreferences.QUICK_FILTER_NOTE
        else -> return null
    }
    return current.takeIf { requiredQuickFilter in customization.passwordListQuickFilterItems }
}

internal fun VaultSecureItem.isStandalonePasswordSupplemental(): Boolean =
    itemType != VaultSecureItemType.AUTHENTICATOR || authenticator?.boundPasswordId.isNullOrBlank()

internal fun VaultPasskey.isStandalonePasswordSupplemental(): Boolean = boundPasswordId.isNullOrBlank()

@Composable
internal fun passwordListTitle(state: VaultAppState): String = state.passwordFolderFilter?.name ?: state.selectedCategory
    ?: state.providers.sourceTiles().firstOrNull { it.key == state.selectedPasswordSourceKey }?.name ?: when (state.selectedPasswordSource) {
    PasswordSourceFilter.ALL -> stringResource(if (isDesktopUi) Res.string.nav_passwords else Res.string.filter_all)
    PasswordSourceFilter.LOCAL -> "Monica"
    PasswordSourceFilter.KEEPASS -> "KeePass"
    PasswordSourceFilter.BITWARDEN -> "Bitwarden"
    PasswordSourceFilter.MDBX -> "MDBX"
}
