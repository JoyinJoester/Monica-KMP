package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.QrImportPreview
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.parseQrImport
import com.monicapass.kmp.presentation.PasswordSourceFilter
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ExpressiveEmptyState
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.monicapass.kmp.ui.desktop.*

@Composable
fun PasswordListPane(
    state: VaultAppState,
    onEntrySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenCommonAccounts: () -> Unit = { state.selectDestination(VaultDestination.SETTINGS) },
    onEditEntry: (String) -> Unit = onEntrySelected,
) {
    var searchExpanded by rememberSaveable { mutableStateOf(state.searchQuery.isNotBlank()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionAnchor by remember { mutableStateOf<String?>(null) }
    var activeRow by rememberSaveable { mutableStateOf<String?>(null) }
    val listFocus = remember { FocusRequester() }
    val listScope = rememberCoroutineScope()
    var showDisplayOptions by remember { mutableStateOf(false) }
    var openCollection by remember { mutableStateOf<PasswordListCollection?>(null) }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(enabled = selectedIds.isNotEmpty()) { selectedIds = emptySet() }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var actionsMenuExpanded by remember { mutableStateOf(false) }
    var contextDeleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var contextMoveIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedStackKeys by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var aggregateTypeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val visibleProjectIds = if (aggregateTypeFilter == null) {
        expandPasswordProjectSelection(state.visibleEntries.mapTo(linkedSetOf(), VaultEntry::id), state.entries)
    } else emptySet()
    val activeSelectedIds = selectedIds.intersect(visibleProjectIds)
    LaunchedEffect(visibleProjectIds) { selectedIds = selectedIds.intersect(visibleProjectIds) }
    var nowSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    val customization = state.uiCustomizationPreferences

    LaunchedEffect(customization.passwordCardShowAuthenticator) {
        if (!customization.passwordCardShowAuthenticator) return@LaunchedEffect
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1_000
            delay(1_000)
        }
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
    LaunchedEffect(
        customization.passwordListQuickFiltersEnabled,
        customization.passwordListQuickFilterItems,
    ) {
        val visibleQuickFilters = customization.passwordListQuickFilterItems
            .takeIf { customization.passwordListQuickFiltersEnabled }
            .orEmpty()
            .toSet()
        if (UiCustomizationPreferences.QUICK_FILTER_FAVORITE !in visibleQuickFilters) state.favoriteOnly = false
        if (UiCustomizationPreferences.QUICK_FILTER_TWO_FA !in visibleQuickFilters) state.authenticatorOnly = false
        if (UiCustomizationPreferences.QUICK_FILTER_NOTES !in visibleQuickFilters) state.notesOnly = false
        if (UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS !in visibleQuickFilters) state.attachmentsOnly = false
    }

    Column(modifier.fillMaxSize()) {
        ExpressiveTopBar(
            title = passwordListTitle(state),
            searchQuery = state.searchQuery,
            onSearchQueryChange = { state.searchQuery = it },
            searchExpanded = searchExpanded,
            onSearchExpandedChange = { searchExpanded = it },
        ) {
            Box {
                val categoryLabel = stringResource(Res.string.category)
                DesktopTooltip(categoryLabel) {
                    IconButton(onClick = { categoryMenuExpanded = true }, modifier = Modifier.desktopPointerHand()) {
                        Icon(MonicaIcons.Action.folder, contentDescription = categoryLabel)
                    }
                }
                MonicaDropdownMenu(
                    expanded = categoryMenuExpanded,
                    onDismissRequest = { categoryMenuExpanded = false }, style = com.monicapass.kmp.ui.components.MonicaMenuStyle.CHOICE) {
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.filter_all)) },
                        onClick = {
                            state.selectedCategory = null
                            state.selectedPasswordSource = PasswordSourceFilter.ALL
                            categoryMenuExpanded = false
                        },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) }, selected = state.selectedCategory == null && state.selectedPasswordSource == PasswordSourceFilter.ALL)
                    MonicaDropdownMenuItem(
                        text = { Text("Monica") },
                        onClick = {
                            state.selectedCategory = null
                            state.selectedPasswordSource = PasswordSourceFilter.LOCAL
                            categoryMenuExpanded = false
                        },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) }, selected = state.selectedCategory == null && state.selectedPasswordSource == PasswordSourceFilter.LOCAL)
                    state.categories.forEach { category ->
                        MonicaDropdownMenuItem(
                            text = { Text(category) },
                            onClick = {
                                state.selectedCategory = category
                                state.selectedPasswordSource = PasswordSourceFilter.ALL
                                categoryMenuExpanded = false
                            },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) }, selected = state.selectedCategory == category)
                    }
                }
            }
            val searchLabel = stringResource(Res.string.search)
            DesktopTooltip(searchLabel) {
                IconButton(onClick = { searchExpanded = true }, modifier = Modifier.desktopPointerHand()) {
                    Icon(MonicaIcons.Action.search, contentDescription = searchLabel)
                }
            }
            Box {
                val moreLabel = stringResource(Res.string.more_options)
                DesktopTooltip(moreLabel) {
                    IconButton(onClick = { actionsMenuExpanded = true }, modifier = Modifier.desktopPointerHand()) {
                        Icon(MonicaIcons.Action.more, contentDescription = moreLabel)
                    }
                }
                MonicaDropdownMenu(
                    expanded = actionsMenuExpanded,
                    onDismissRequest = { actionsMenuExpanded = false }) {
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.display_options_menu_title)) },
                        onClick = { showDisplayOptions = true; actionsMenuExpanded = false },
                        leadingIcon = { Icon(MonicaIcons.Action.filter, null) })
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.common_account_templates_title)) },
                        onClick = { actionsMenuExpanded = false; onOpenCommonAccounts() },
                        leadingIcon = { Icon(MonicaIcons.Field.account, null) })
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.timeline_title)) },
                        onClick = { openCollection = PasswordListCollection.TIMELINE; actionsMenuExpanded = false },
                        leadingIcon = { Icon(MonicaIcons.Action.history, null) })
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.trash_bin)) },
                        onClick = { openCollection = PasswordListCollection.TRASH; actionsMenuExpanded = false },
                        leadingIcon = { Icon(MonicaIcons.Action.delete, null) })
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.archive_page_title)) },
                        onClick = { openCollection = PasswordListCollection.ARCHIVE; actionsMenuExpanded = false },
                        leadingIcon = { Icon(MonicaIcons.Action.archive, null) })
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.local_clear_filters)) },
                        onClick = {
                            state.clearFilters()
                            aggregateTypeFilter = null
                            actionsMenuExpanded = false
                        },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.clear, null) })
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.nav_settings)) },
                        onClick = {
                            state.selectDestination(VaultDestination.SETTINGS)
                            actionsMenuExpanded = false
                        },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Navigation.settings, null) })
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.local_lock_vault)) },
                        onClick = {
                            state.lock()
                            actionsMenuExpanded = false
                        },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Navigation.passwords, null) })
                }
            }
        }

        if (activeSelectedIds.isEmpty()) NativeSourceTiles(state.providers)
        if (activeSelectedIds.isNotEmpty()) PasswordSelectionBar(state, activeSelectedIds, visibleProjectIds) { selectedIds = it.intersect(visibleProjectIds) }
        if (customization.passwordListQuickFiltersEnabled) {
            PasswordQuickFilters(
                state = state,
                customization = customization,
                aggregateTypeFilter = aggregateTypeFilter,
                onAggregateTypeFilterChange = { aggregateTypeFilter = it },
            )
        }
        if (customization.passwordListCategoryQuickFiltersEnabled) {
            PasswordCategoryQuickFilters(state)
        }
        Spacer(Modifier.height(8.dp))

        val entryGroups = remember(
            state.visibleEntries,
            customization.passwordGroupMode,
            customization.passwordWebsiteStackMatchMode,
        ) {
            groupPasswordEntries(
                state.visibleEntries.distinctBy { it.passwordProjectKey() },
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
            customization.passwordPageAggregateEnabled,
            customization.passwordPageVisibleContentTypes,
            aggregateTypeFilter,
        ) {
            buildPasswordSupplementalItems(state, customization, aggregateTypeFilter)
        }
        val showPasswordEntries = aggregateTypeFilter == null
        val selectionUnits = if (showPasswordEntries) entryGroups.flatMap { group ->
            val expanded = customization.stackCardMode == UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED || group.key in expandedStackKeys
            if (!expanded && group.entries.size > 1) {
                listOf(group.entries.first().id to if (group.key.startsWith("manual:")) group.entries.map { it.id } else listOf(group.entries.first().id))
            } else group.entries.map { it.id to listOf(it.id) }
        }.toMap() else emptyMap()
        val orderedRowIds = selectionUnits.keys.toList()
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
        val contextActions: (VaultEntry) -> List<DesktopMenuAction> = { entry ->
                            val ids = if (entry.id in activeSelectedIds) activeSelectedIds else expandPasswordProjectSelection(setOf(entry.id), state.entries)
                            listOf(DesktopMenuAction(openLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.OPEN, singleItemOnly = true, icon = MonicaIcons.Field.document) { onEntrySelected(entry.id) },
                                DesktopMenuAction(editLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.EDIT, singleItemOnly = true, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit) { onEditEntry(entry.id) },
                                DesktopMenuAction(selectLabel, group = DesktopMenuGroup.SELECTION, shortcut = DesktopMenuShortcut.SELECT, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.checklist) { modifySelection(entry.id, true, false) },
                                DesktopMenuAction(favoriteLabel, group = DesktopMenuGroup.ORGANIZE, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.favorite) { state.toggleEntriesFavorite(ids) },
                                DesktopMenuAction(moveLabel, group = DesktopMenuGroup.ORGANIZE, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder) { contextMoveIds = ids },
                                DesktopMenuAction(deleteLabel, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, destructive = true) { contextDeleteIds = ids }).withDesktopSelectionScope(passwordProjectSelectionCount(ids, state.entries))
        }
        val nativeRows = nativePasswordRows(state).takeIf { showPasswordEntries && state.selectedCategory == null &&
            !state.favoriteOnly && !state.notesOnly && !state.attachmentsOnly && !state.authenticatorOnly }.orEmpty()
        val totalItemCount = nativeRows.size + (if (showPasswordEntries) state.visibleEntries.distinctBy { it.passwordProjectKey() }.size else 0) + supplementalItems.size
        if (totalItemCount == 0) {
            ExpressiveEmptyState(
                icon = MonicaIcons.Action.search,
                title = stringResource(Res.string.no_results),
                polygon = ExpressiveShapeTokens.SoftBurst,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            DesktopItemContextMenu(state.entries.firstOrNull { it.id == (activeRow ?: state.selectedEntryId) }?.let(contextActions).orEmpty(), keyboardOnly = true) {
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("password_list").focusRequester(listFocus)
                    .desktopListKeyboardNavigation(orderedRowIds, activeRow,
                        onActiveChange = { id -> activeRow = id
                            listScope.launch { val index = entryGroups.indexOfFirst { it.entries.any { entry -> entry.id == id } }; if (index >= 0) listState.animateScrollToItem(index + 1 + nativeRows.size) } },
                        onOpen = onEntrySelected, onEdit = { id ->
                            state.entries.firstOrNull { it.id == id }?.let { entry ->
                                contextActions(entry).firstOrNull { it.shortcut == DesktopMenuShortcut.EDIT && it.available }?.action?.invoke()
                            }
                        },
                        onSelectAll = { selectedIds = visibleProjectIds },
                        onToggleSelection = { modifySelection(it, true, false) },
                        onRangeSelection = { anchor, id -> if (selectionAnchor == null) selectionAnchor = anchor; modifySelection(id, false, true) }),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = if (isDesktopUi) 28.dp else 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(nativeRows.size, key = { i -> val row = nativeRows[i]; listOf(row.source.kind.name,row.source.id,row.summary.id).joinToString(prefix = "native:", separator = "") { "${it.length}:$it" } }) { i ->
                    val row = nativeRows[i]
                    androidx.compose.material3.ListItem(headlineContent = { Text(row.summary.title) },
                        supportingContent = { Text(listOf(row.source.name, row.summary.username).filter { it.isNotBlank() }.joinToString(" 路 ")) },
                        modifier = Modifier.clickable { state.providers.openNativeLogin(row.source, row.summary.id) })
                }
                item("count") {
                    Text(
                        text = stringResource(Res.string.local_item_count, totalItemCount),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (showPasswordEntries) items(entryGroups, key = PasswordEntryGroup::key) { group ->
                    val expanded = customization.stackCardMode ==
                        UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED || group.key in expandedStackKeys
                    PasswordStackCard(
                        entries = group.entries, expanded = expanded,
                        alwaysExpanded = customization.stackCardMode == UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED,
                        onToggleExpand = { expandedStackKeys = if (expanded) expandedStackKeys - group.key else expandedStackKeys + group.key },
                        selectedIds = activeSelectedIds, detailId = activeRow ?: state.selectedEntryId,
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
                        nowSeconds = nowSeconds, reduceAnimations = state.reduceAnimations,
                        modifier = if (state.reduceAnimations) Modifier else Modifier.animateItem(),
                        onEdit = onEditEntry,
                        onModifiedSelect = modifySelection,
                        contextActions = contextActions,
                    )
                }

                items(supplementalItems, key = PasswordSupplementalItem::stableId) { item ->
                    PasswordSupplementalCard(
                        item = item,
                        onClick = { item.open(state) },
                        customization = customization,
                        nowSeconds = nowSeconds,
                    )
                }
            }
            DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            }
        }
    }
    if (showDisplayOptions) PasswordDisplayOptionsSheet(customization, state::updateUiCustomizationPreferences) { showDisplayOptions = false }
    openCollection?.let { collection -> PasswordCollectionSheet(collection, state, onEntrySelected) { openCollection = null } }
    if (contextDeleteIds.isNotEmpty()) PasswordDestructiveDialog(
        stringResource(Res.string.vault_batch_delete_title, passwordProjectSelectionCount(contextDeleteIds, state.entries)),
        stringResource(Res.string.vault_batch_delete_message), stringResource(Res.string.delete),
        { contextDeleteIds = emptySet() }, {
            state.deleteEntries(contextDeleteIds.intersect(visibleProjectIds))
            contextDeleteIds = emptySet(); selectedIds = emptySet()
        },
    )
    if (contextMoveIds.isNotEmpty()) androidx.compose.material3.AlertDialog(
        onDismissRequest = { contextMoveIds = emptySet() }, title = { Text(stringResource(Res.string.move_to_category)) },
        text = { Column {
            TextButton(onClick = { state.moveEntriesToCategory(contextMoveIds.intersect(visibleProjectIds), null); contextMoveIds = emptySet() }) { Text(stringResource(Res.string.category_none)) }
            state.categoryRecords.sortedBy { it.sortOrder }.forEach { category ->
                TextButton(onClick = { state.moveEntriesToCategory(contextMoveIds.intersect(visibleProjectIds), category.id); contextMoveIds = emptySet() }) { Text(category.name) }
            }
        } }, confirmButton = {}, dismissButton = { TextButton(onClick = { contextMoveIds = emptySet() }) { Text(stringResource(Res.string.cancel)) } },
    )

}

@Composable
private fun PasswordQuickFilters(
    state: VaultAppState,
    customization: UiCustomizationPreferences,
    aggregateTypeFilter: String?,
    onAggregateTypeFilterChange: (String?) -> Unit,
) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier.fillMaxWidth().desktopHorizontalWheelScroll(scroll).horizontalScroll(scroll).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        customization.passwordListQuickFilterItems.forEach { item ->
            when (item) {
                UiCustomizationPreferences.QUICK_FILTER_FAVORITE -> FilterChip(
                    selected = state.favoriteOnly,
                    onClick = { state.favoriteOnly = !state.favoriteOnly },
                    label = { Text(stringResource(Res.string.favorite)) },
                    leadingIcon = { Icon(MonicaIcons.Action.favorite, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_TWO_FA -> FilterChip(
                    selected = state.authenticatorOnly,
                    onClick = {
                        state.authenticatorOnly = !state.authenticatorOnly
                        onAggregateTypeFilterChange(null)
                    },
                    label = { Text("2FA") },
                    leadingIcon = { Icon(MonicaIcons.Field.security, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_NOTES -> FilterChip(
                    selected = state.notesOnly,
                    onClick = {
                        state.notesOnly = !state.notesOnly
                        onAggregateTypeFilterChange(null)
                    },
                    label = { Text(stringResource(Res.string.notes)) },
                    leadingIcon = { Icon(MonicaIcons.Field.notes, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_UNCATEGORIZED -> FilterChip(
                    selected = state.selectedCategory == "未分类",
                    onClick = {
                        state.selectedCategory = if (state.selectedCategory == "未分类") null else "未分类"
                        state.selectedPasswordSource = PasswordSourceFilter.ALL
                    },
                    label = { Text(stringResource(Res.string.filter_uncategorized)) },
                )
                UiCustomizationPreferences.QUICK_FILTER_LOCAL_ONLY -> FilterChip(
                    selected = state.selectedPasswordSource == PasswordSourceFilter.LOCAL,
                    onClick = {
                        state.selectedPasswordSource = if (state.selectedPasswordSource == PasswordSourceFilter.LOCAL) {
                            PasswordSourceFilter.ALL
                        } else {
                            PasswordSourceFilter.LOCAL
                        }
                        state.selectedCategory = null
                    },
                    label = { Text(stringResource(Res.string.v2_source_local)) },
                )
                UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS -> FilterChip(
                    selected = state.attachmentsOnly,
                    onClick = { state.attachmentsOnly = !state.attachmentsOnly },
                    label = { Text(stringResource(Res.string.attachment_section_title)) },
                    leadingIcon = { Icon(MonicaIcons.Action.image, contentDescription = null) },
                )
                UiCustomizationPreferences.QUICK_FILTER_CARD_WALLET -> if (
                    customization.passwordPageAggregateEnabled &&
                    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET in customization.passwordPageVisibleContentTypes
                ) {
                    AggregateFilterChip(
                        selected = aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET,
                        label = stringResource(Res.string.migration_wallet_nav_card_wallet),
                        icon = MonicaIcons.Navigation.wallet,
                        onClick = {
                            onAggregateTypeFilterChange(
                                UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET
                                    .takeUnless { it == aggregateTypeFilter },
                            )
                        },
                    )
                }
                UiCustomizationPreferences.QUICK_FILTER_PASSKEY -> if (
                    customization.passwordPageAggregateEnabled &&
                    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY in customization.passwordPageVisibleContentTypes
                ) {
                    AggregateFilterChip(
                        selected = aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
                        label = "Passkey",
                        icon = MonicaIcons.Navigation.passkey,
                        onClick = {
                            onAggregateTypeFilterChange(
                                UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY
                                    .takeUnless { it == aggregateTypeFilter },
                            )
                        },
                    )
                }
                UiCustomizationPreferences.QUICK_FILTER_NOTE -> if (
                    customization.passwordPageAggregateEnabled &&
                    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE in customization.passwordPageVisibleContentTypes
                ) {
                    AggregateFilterChip(
                        selected = aggregateTypeFilter == UiCustomizationPreferences.PASSWORD_CONTENT_NOTE,
                        label = stringResource(Res.string.note_detail_title),
                        icon = MonicaIcons.Navigation.notes,
                        onClick = {
                            onAggregateTypeFilterChange(
                                UiCustomizationPreferences.PASSWORD_CONTENT_NOTE
                                    .takeUnless { it == aggregateTypeFilter },
                            )
                        },
                    )
                }
            }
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
private fun PasswordCategoryQuickFilters(state: VaultAppState) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier.fillMaxWidth().desktopHorizontalWheelScroll(scroll).horizontalScroll(scroll).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = state.selectedCategory == null && state.selectedPasswordSource == PasswordSourceFilter.ALL,
            onClick = {
                state.selectedCategory = null
                state.selectedPasswordSource = PasswordSourceFilter.ALL
            },
            label = { Text(stringResource(Res.string.kmp_ui_all_categories)) },
            leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
        )
        state.categories.forEach { category ->
            FilterChip(
                selected = state.selectedCategory == category,
                onClick = {
                    state.selectedCategory = if (state.selectedCategory == category) null else category
                    state.selectedPasswordSource = PasswordSourceFilter.ALL
                },
                label = { Text(category) },
            )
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
            VaultSecureItemType.DOCUMENT -> listOf(value.document?.fullName, value.document?.documentNumber)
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
    if (!customization.passwordPageAggregateEnabled || state.selectedPasswordSource != PasswordSourceFilter.ALL) {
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
private fun PasswordSupplementalCard(
    item: PasswordSupplementalItem,
    onClick: () -> Unit,
    customization: UiCustomizationPreferences,
    nowSeconds: Long,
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
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    if (!hasSourceIcon &&
                        customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL
                    ) {
                        Text(
                            text = item.iconInitial(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(
                            imageVector = item.typeIcon(),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                displayValues.forEach { (field, value) ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (field == UiCustomizationPreferences.PASSWORD_FIELD_USERNAME) {
                                MonicaIcons.Field.account
                            } else {
                                MonicaIcons.Field.website
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                authenticatorCode?.let { code ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            MonicaIcons.Field.security,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = formatSupplementalAuthenticatorCode(code),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            if (item.isFavorite) {
                Icon(
                    MonicaIcons.Action.favorite,
                    contentDescription = stringResource(Res.string.kmp_ui_favorited),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Icon(
                MonicaIcons.Navigation.forward,
                contentDescription = stringResource(Res.string.providers_open),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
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

private fun formatSupplementalAuthenticatorCode(code: String): String {
    val compact = code.replace(" ", "")
    if (compact.length <= 4) return compact
    return if (compact.length % 2 == 0) {
        compact.chunked(compact.length / 2).joinToString(" ")
    } else {
        compact.chunked(3).joinToString(" ")
    }
}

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
    val order = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
    return entries
        .groupBy { entry -> passwordGroupKey(entry, groupMode, websiteMatchMode) }
        .map { (key, values) ->
            PasswordEntryGroup(
                key,
                values.sortedWith(compareByDescending<VaultEntry> { it.isGroupCover }.thenBy { order[it.id] }),
            )
        }
        .sortedWith(compareByDescending<PasswordEntryGroup> { it.entries.size > 1 }
            .thenBy { group -> group.entries.minOfOrNull { order[it.id] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE })
}

internal fun passwordGroupKey(entry: VaultEntry, groupMode: String, websiteMatchMode: String): String {
    if (entry.customFields.any {
            it.title == VaultCustomField.NO_STACK_FIELD_TITLE && it.value != "0"
        }
    ) {
        return "entry:${entry.id}"
    }
    entry.customFields.firstOrNull { it.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE }
        ?.value
        ?.trim()
        ?.takeIf(String::isNotBlank)
        ?.let { return "manual:$it" }
    val note = entry.notes.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    val website = passwordGroupWebsite(entry.website, websiteMatchMode)
    val app = entry.appName.ifBlank { entry.appPackageName }.trim()
    val title = entry.title.trim()
    val value = when (groupMode) {
        UiCustomizationPreferences.PASSWORD_GROUP_NOTE -> note
        UiCustomizationPreferences.PASSWORD_GROUP_WEBSITE -> website
        UiCustomizationPreferences.PASSWORD_GROUP_APP -> app
        UiCustomizationPreferences.PASSWORD_GROUP_TITLE -> title
        else -> note.ifBlank { website }.ifBlank { app }.ifBlank { title }
    }
    return if (value.isBlank()) "entry:${entry.id}" else "$groupMode:$value"
}

internal fun passwordGroupWebsite(value: String, matchMode: String): String {
    val host = value.trim().lowercase()
        .substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .removePrefix("www.")
        .substringBefore(':')
    if (matchMode != UiCustomizationPreferences.WEBSITE_MATCH_RELAXED) return host
    val labels = host.split('.').filter(String::isNotBlank)
    if (labels.size <= 2) return host
    val commonSecondLevelDomains = setOf("ac", "co", "com", "edu", "gov", "mil", "net", "nom", "org")
    val tld = labels.last()
    val secondLevel = labels[labels.lastIndex - 1]
    return if (
        tld.length == 2 && tld.all { it in 'a'..'z' } &&
        secondLevel in commonSecondLevelDomains && labels.size >= 3
    ) {
        labels.takeLast(3).joinToString(".")
    } else {
        labels.takeLast(2).joinToString(".")
    }
}

internal fun VaultEntry.authenticatorCardCode(nowSeconds: Long): String? {
    val secret = authenticatorKey.trim()
    if (!hasAuthenticator || secret.isBlank()) return null
    return runCatching {
        val data = if (secret.startsWith("otpauth://", ignoreCase = true)) {
            (parseQrImport(secret, createId = { "password-card" }, nowEpochMillis = 0) as QrImportPreview.Authenticator)
                .item.authenticator
                ?: return@runCatching null
        } else {
            VaultAuthenticatorData(secret = secret)
        }
        generateVaultOtp(data, nowSeconds).takeIf(String::isNotEmpty)
    }.getOrNull()
}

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
private fun passwordListTitle(state: VaultAppState): String = state.selectedCategory ?: when (state.selectedPasswordSource) {
    PasswordSourceFilter.ALL -> "ALL"
    PasswordSourceFilter.LOCAL -> "Monica"
    PasswordSourceFilter.KEEPASS -> "KeePass"
    PasswordSourceFilter.BITWARDEN -> "Bitwarden"
    PasswordSourceFilter.MDBX -> "MDBX"
}
