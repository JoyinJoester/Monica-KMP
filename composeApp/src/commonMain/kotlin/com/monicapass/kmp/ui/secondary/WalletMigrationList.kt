package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.VaultSelectionBar
import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import com.monicapass.kmp.ui.components.DesktopToolbarAdd
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.providers.NativeItemPage
import com.monicapass.kmp.ui.components.DesktopFilterFooter
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.components.FilterGroupCard
import com.monicapass.kmp.ui.components.FilterMenuButton
import com.monicapass.kmp.ui.components.FilterMenuList
import com.monicapass.kmp.ui.components.FilterMenuPanel
import com.monicapass.kmp.ui.components.SecondaryDatabaseMenuItems
import com.monicapass.kmp.ui.components.SecondaryQuickFilterBar
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.NativeCatalogItemsSection
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.monicapass.kmp.ui.desktop.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import kotlinx.coroutines.launch
import com.monicapass.kmp.ui.platform.LocalAppResumed

internal enum class MigratedWalletType(val type: VaultSecureItemType?, val template: VaultWalletPassTemplate?, val label: StringResource) {
    ALL(null, null, Res.string.migration_wallet_filter_all),
    BANK(VaultSecureItemType.BANK_CARD, null, Res.string.migration_wallet_bank_cards),
    DOCUMENT(VaultSecureItemType.DOCUMENT, null, Res.string.migration_wallet_nav_documents_short),
    ADDRESS(VaultSecureItemType.BILLING_ADDRESS, null, Res.string.migration_wallet_billing_address),
    MEMBERSHIP(VaultSecureItemType.DOCUMENT, VaultWalletPassTemplate.MEMBERSHIP, Res.string.migration_wallet_wallet_membership_card),
    REWARDS(VaultSecureItemType.DOCUMENT, VaultWalletPassTemplate.REWARDS, Res.string.migration_wallet_wallet_rewards_card),
    TRAVEL(VaultSecureItemType.DOCUMENT, VaultWalletPassTemplate.TRAVEL, Res.string.migration_wallet_wallet_travel_pass);

    fun matches(item: VaultSecureItem): Boolean = this == ALL ||
        (item.itemType == type && if (template == null) item.document?.walletTemplate.isNullOrBlank() else item.document?.walletTemplate == template.name)
}

internal enum class WalletCategoryFilter { ALL, STARRED, UNCATEGORIZED, CATEGORY }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun MigratedWalletList(
    state: VaultAppState,
    modifier: Modifier,
    detail: (@Composable (Modifier) -> Unit)?,
    emptyDetail: @Composable (Modifier) -> Unit,
) {
    var type by rememberSaveable { mutableStateOf(MigratedWalletType.ALL) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var categoryFilter by rememberSaveable { mutableStateOf(WalletCategoryFilter.ALL) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionAnchor by remember { mutableStateOf<String?>(null) }
    var listFocused by remember { mutableStateOf(false) }
    var activeRow by rememberSaveable { mutableStateOf<String?>(null) }
    val listFocus = remember { FocusRequester() }
    val listScope = rememberCoroutineScope()
    var filterOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(state.searchQuery.isNotBlank()) }
    var deleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var moveOpen by remember { mutableStateOf(false) }
    var stackDialog by remember { mutableStateOf<VaultWalletStack?>(null) }
    var browseStack by rememberSaveable { mutableStateOf<String?>(null) }
    var activeBounds by rememberSaveable { mutableStateOf<List<Float>?>(null) }
    var browserOpened by rememberSaveable { mutableStateOf(false) }
    var focusedCardId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCover by remember { mutableStateOf(true) }
    val coverBounds = remember { mutableStateMapOf<String, Rect>() }
    var addToStack by remember { mutableStateOf(false) }
    val sourceKey = state.secondarySourceKey(VaultDestination.WALLET)
    val sourceTiles = state.providers.sourceTiles()
    val effectiveSource = sourceKey?.takeIf { it == "local" || sourceTiles.any { tile -> tile.key == it } }
    LaunchedEffect(sourceKey, sourceTiles) {
        if (sourceKey != null && effectiveSource == null) state.selectSecondarySource(VaultDestination.WALLET, null)
    }
    val showLocal = effectiveSource == null || effectiveSource == "local"
    LaunchedEffect(effectiveSource) {
        if (showLocal) return@LaunchedEffect
        categoryFilter = WalletCategoryFilter.ALL
        category = null
        type = MigratedWalletType.ALL
        browseStack = null
        selected = emptySet()
    }
    var nativeRowCount by remember { mutableIntStateOf(0) }
    val all = orderNoteItems(state.secureItems.filter { !it.isDeleted && it.itemType in walletTypes }, state.walletItemOrder, VaultSecureItem::id)
    val matchingSearch = state.visibleSecureItems(*walletTypes.toTypedArray()).map { it.id }.toSet()
    val visible = if (!showLocal) emptyList() else all.filter { item -> item.id in matchingSearch && type.matches(item) && when (categoryFilter) {
        WalletCategoryFilter.ALL -> true
        WalletCategoryFilter.STARRED -> item.isFavorite
        WalletCategoryFilter.UNCATEGORIZED -> item.categoryId == null
        WalletCategoryFilter.CATEGORY -> item.categoryId == category
    } }
    val visibleIds = visible.map { it.id }.toSet()
    val stacks = state.walletStacks.mapNotNull { it.normalized(all.map { item -> item.id }.toSet()) }
        .filter { it.memberIds.any { id -> id in visibleIds } }
    val stackMembers = stacks.flatMap { it.memberIds }.toSet()
    val singles = visible.filterNot { it.id in stackMembers }
    val selectionUnits = stacks.associate { "stack:${it.id}" to it.memberIds.filter { id -> id in visibleIds } } + singles.associate { it.id to listOf(it.id) }
    val orderedRows = selectionUnits.keys.toList()
    fun mutateFromList(action: () -> Unit) {
        if (state.editorSaveBusy) return
        if (!state.isSecondaryEditorOpen) action()
        else state.desktopWorkspace.requestLeave {
            state.desktopWorkspace.resetEditors()
            state.closeSecondaryEditor()
            action()
        }
    }
    fun openDetail(id: String) {
        if (state.editorSaveBusy || (!state.isSecondaryEditorOpen && state.secondaryDetailItemId == id)) return
        state.desktopWorkspace.requestLeave {
            state.desktopWorkspace.resetEditors()
            state.openSecondaryDetail(id)
        }
    }
    fun openEditor(id: String?) {
        if (state.editorSaveBusy || (state.isSecondaryEditorOpen && state.secondaryEditorItemId == id)) return
        state.desktopWorkspace.requestLeave {
            state.desktopWorkspace.resetEditors()
            state.openSecondaryEditor(id)
        }
    }
    fun modifySelection(id: String, control: Boolean, shift: Boolean) {
        val currentRows = selectionUnits.filterValues { members -> members.all { it in selected } }.keys
        val next = desktopRangeSelection(orderedRows, currentRows, selectionAnchor, id, control, shift)
        selected = next.ids.flatMap { selectionUnits[it].orEmpty() }.toSet().intersect(visibleIds)
        selectionAnchor = next.anchor; activeRow = id
        runCatching { listFocus.requestFocus() }
    }
    fun openItem(id: String) {
        activeRow = id; selectionAnchor = id
        runCatching { listFocus.requestFocus() }
        val stack = stacks.firstOrNull { "stack:${it.id}" == id }
        if (selected.isNotEmpty()) modifySelection(id, true, false)
        else if (stack != null) {
            activeBounds = coverBounds[stack.id]?.let { listOf(it.left, it.top, it.right, it.bottom) }
            browseStack = stack.id; focusedCardId = stack.coverId; browserOpened = false; showCover = false
        } else openDetail(id)
    }
    val openLabel = stringResource(Res.string.desktop_open_details)
    val editLabel = stringResource(Res.string.edit)
    val selectLabel = stringResource(Res.string.desktop_select_item)
    val favoriteLabel = stringResource(Res.string.favorite)
    val moveLabel = stringResource(Res.string.migration_wallet_move_to_category)
    val deleteLabel = stringResource(Res.string.migration_wallet_delete)
    fun contextActions(item: VaultSecureItem): List<DesktopMenuAction> {
        val ids = if (item.id in selected) selected.intersect(visibleIds) else setOf(item.id)
        return listOf(DesktopMenuAction(openLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.OPEN, singleItemOnly = true, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Field.document) { openDetail(item.id) },
            DesktopMenuAction(editLabel, group = DesktopMenuGroup.PRIMARY, shortcut = DesktopMenuShortcut.EDIT, singleItemOnly = true, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit) { openEditor(item.id) },
            DesktopMenuAction(selectLabel, group = DesktopMenuGroup.SELECTION, shortcut = DesktopMenuShortcut.SELECT, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.checklist) { modifySelection(item.id, true, false) },
            DesktopMenuAction(favoriteLabel, group = DesktopMenuGroup.ORGANIZE, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.favorite) { mutateFromList { state.toggleSecureItemsFavorite(ids) } },
            DesktopMenuAction(moveLabel, group = DesktopMenuGroup.ORGANIZE, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder) { mutateFromList { selected = ids; moveOpen = true } },
            DesktopMenuAction(deleteLabel, icon = com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, destructive = true) { mutateFromList { deleteIds = ids } }).withDesktopSelectionScope(ids.size)
    }
    fun stackContextActions(stack: VaultWalletStack): List<DesktopMenuAction> {
        val stackIds = stack.memberIds.filter { it in visibleIds }.toSet()
        val ids = if (stackIds.isNotEmpty() && stackIds.all { it in selected }) selected.intersect(visibleIds) else stackIds
        return buildList {
            if (ids == stackIds) add(DesktopMenuAction(openLabel, shortcut = DesktopMenuShortcut.OPEN,
                icon = MonicaIcons.Field.document) { openItem("stack:${stack.id}") })
            add(DesktopMenuAction(selectLabel, group = DesktopMenuGroup.SELECTION, shortcut = DesktopMenuShortcut.SELECT,
                icon = MonicaIcons.Action.checklist) { modifySelection("stack:${stack.id}", true, false) })
            add(DesktopMenuAction(favoriteLabel, group = DesktopMenuGroup.ORGANIZE,
                icon = MonicaIcons.Action.favorite) { mutateFromList { state.toggleSecureItemsFavorite(ids) } })
            add(DesktopMenuAction(moveLabel, group = DesktopMenuGroup.ORGANIZE,
                icon = MonicaIcons.Action.folder) { mutateFromList { selected = ids; moveOpen = true } })
            add(DesktopMenuAction(deleteLabel, destructive = true,
                icon = MonicaIcons.Action.delete) { mutateFromList { deleteIds = ids } })
        }.withDesktopSelectionScope(ids.size)
    }
    val selectedTile = sourceTiles.firstOrNull { it.key == effectiveSource }
    val title = when {
        categoryFilter == WalletCategoryFilter.CATEGORY -> state.categoryRecords.firstOrNull { it.id == category }?.name ?: stringResource(Res.string.migration_wallet_nav_card_wallet)
        categoryFilter == WalletCategoryFilter.STARRED -> stringResource(Res.string.migration_wallet_filter_starred)
        categoryFilter == WalletCategoryFilter.UNCATEGORIZED -> stringResource(Res.string.migration_wallet_filter_uncategorized)
        !hasDatabaseSidebar && selectedTile != null -> selectedTile.name
        else -> stringResource(Res.string.migration_wallet_nav_card_wallet)
    }
    fun moveItem(id: String, offset: Int) {
        val ids = singles.map { it.id }.toMutableList()
        val index = ids.indexOf(id); val target = index + offset
        if (index >= 0 && target in ids.indices) {
            ids.add(target, ids.removeAt(index)); state.reorderWalletItems(mergeVisibleNoteOrder(all.map { it.id }, ids))
        }
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(selected.isNotEmpty()) { selected = emptySet() }
    LaunchedEffect(visibleIds) { selected = selected.intersect(visibleIds) }
    val keyboardActions = stacks.firstOrNull { "stack:${it.id}" == activeRow }?.let(::stackContextActions)
        ?: visible.firstOrNull { it.id == activeRow }?.let(::contextActions).orEmpty()
    val savedList = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val toolbar: @Composable () -> Unit = {
        ExpressiveTopBar(title, state.searchQuery, { state.searchQuery = it }, searchOpen,
            { searchOpen = it; if (!it) state.searchQuery = "" }, stringResource(Res.string.migration_wallet_search),
            modifier = Modifier.testTag("wallet-toolbar"), actions = {
                val desktop = isDesktopUi
                val sidebar = hasDatabaseSidebar
                val walletActiveFilters = listOf(
                    categoryFilter != WalletCategoryFilter.ALL,
                    type != MigratedWalletType.ALL,
                    !sidebar && effectiveSource != null,
                ).count { it }
                if (desktop) {
                    val hasDatabases = !sidebar && (sourceTiles.isNotEmpty() || effectiveSource != null)
                    val sections = if (hasDatabases) listOf("databases", "folders", "quick") else listOf("folders", "quick")
                    val activeSections = buildSet {
                        if (!sidebar && effectiveSource != null) add("databases")
                        if (categoryFilter == WalletCategoryFilter.CATEGORY && category != null) add("folders")
                        if (categoryFilter == WalletCategoryFilter.STARRED ||
                            categoryFilter == WalletCategoryFilter.UNCATEGORIZED ||
                            type != MigratedWalletType.ALL
                        ) add("quick")
                    }
                    if (!sidebar || effectiveSource == null || effectiveSource == "local") Box {
                        FilterMenuButton(walletActiveFilters, "wallet_filter_open") { filterOpen = true }
                        if (filterOpen) FilterMenuPanel(
                            width = 360.dp,
                            tag = "wallet_filter_menu",
                            order = sections,
                            editing = false,
                            sectionPrefix = "wallet_filter_section_",
                            closeTag = "wallet_filter_close",
                            dismiss = { filterOpen = false },
                            activeCount = walletActiveFilters,
                            activeSections = activeSections,
                            footer = {
                                DesktopFilterFooter(
                                    clearTag = "wallet_filter_clear",
                                    clear = {
                                        requestSecondaryFilterSourceChange(state, { filterOpen = false }) {
                                            category = null
                                            categoryFilter = WalletCategoryFilter.ALL
                                            type = MigratedWalletType.ALL
                                            if (!sidebar) state.selectSecondarySource(VaultDestination.WALLET, null)
                                        }
                                    },
                                    done = { filterOpen = false },
                                )
                            },
                        ) { tab, query ->
                            FilterMenuList {
                                when (tab) {
                                    "databases" -> SecondaryFilterDatabasesContent(
                                        state = state,
                                        destination = VaultDestination.WALLET,
                                        sourceKey = effectiveSource,
                                        query = query,
                                        tagPrefix = "wallet_menu_source",
                                        onDismiss = { filterOpen = false },
                                        onSelectExternalSource = {
                                            if (categoryFilter == WalletCategoryFilter.CATEGORY) {
                                                category = null
                                                categoryFilter = WalletCategoryFilter.ALL
                                            }
                                        },
                                    )

                                    "folders" -> SecondaryFilterCategoriesContent(
                                        state = state,
                                        categories = state.categoryRecords.sortedBy { it.sortOrder },
                                        selectedCategoryId = if (categoryFilter == WalletCategoryFilter.CATEGORY) category else null,
                                        query = query,
                                        allLabel = stringResource(Res.string.kmp_ui_all_categories),
                                        allTag = "wallet_filter_category_all",
                                        itemTagPrefix = "wallet_filter_category_",
                                        onSelectAll = {
                                            category = null
                                            if (categoryFilter == WalletCategoryFilter.CATEGORY) {
                                                categoryFilter = WalletCategoryFilter.ALL
                                            }
                                        },
                                        onSelectCategory = { value ->
                                            val selectCategory = {
                                                category = value.id
                                                categoryFilter = WalletCategoryFilter.CATEGORY
                                                if (!showLocal) state.selectSecondarySource(VaultDestination.WALLET, "local")
                                            }
                                            if (showLocal) selectCategory()
                                            else requestSecondaryFilterSourceChange(state, { filterOpen = false }, selectCategory)
                                        },
                                    )

                                    else -> {
                                        FilterGroupCard(stringResource(Res.string.category_selection_menu_quick_filters)) {
                                            FlowRow(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                SecondaryFilterOption(
                                                    state = state,
                                                    selected = category == null && categoryFilter == WalletCategoryFilter.ALL,
                                                    label = stringResource(Res.string.migration_wallet_filter_all),
                                                    tag = "wallet_filter_all",
                                                    icon = MonicaIcons.Navigation.wallet,
                                                ) { category = null; categoryFilter = WalletCategoryFilter.ALL }
                                                SecondaryFilterOption(
                                                    state = state,
                                                    selected = category == null && categoryFilter == WalletCategoryFilter.STARRED,
                                                    label = stringResource(Res.string.migration_wallet_filter_starred),
                                                    tag = "wallet_filter_starred",
                                                    icon = if (categoryFilter == WalletCategoryFilter.STARRED) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                                ) { category = null; categoryFilter = WalletCategoryFilter.STARRED }
                                                SecondaryFilterOption(
                                                    state = state,
                                                    selected = category == null && categoryFilter == WalletCategoryFilter.UNCATEGORIZED,
                                                    label = stringResource(Res.string.migration_wallet_filter_uncategorized),
                                                    tag = "wallet_filter_uncategorized",
                                                    icon = MonicaIcons.Action.folder,
                                                ) { category = null; categoryFilter = WalletCategoryFilter.UNCATEGORIZED }
                                            }
                                        }
                                        FilterGroupCard(stringResource(Res.string.common_account_template_type)) {
                                            FlowRow(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                MigratedWalletType.entries.forEach { value ->
                                                    SecondaryFilterOption(
                                                        state = state,
                                                        selected = type == value,
                                                        label = stringResource(value.label),
                                                        tag = "wallet_filter_type_${value.name}",
                                                    ) { type = value }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else Box {
                    IconButton(onClick = { filterOpen = true }) { Icon(MonicaIcons.Action.folder, stringResource(Res.string.migration_wallet_category)) }
                    MonicaDropdownMenu(expanded = filterOpen, onDismissRequest = { filterOpen = false },
                        style = MonicaMenuStyle.CHOICE) {
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_filter_all)) }, onClick = { category = null; categoryFilter = WalletCategoryFilter.ALL; filterOpen = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) },
                            selected = category == null && categoryFilter == WalletCategoryFilter.ALL)
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_filter_starred)) }, onClick = { category = null; categoryFilter = WalletCategoryFilter.STARRED; filterOpen = false },
                            selected = category == null && categoryFilter == WalletCategoryFilter.STARRED)
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_filter_uncategorized)) }, onClick = { category = null; categoryFilter = WalletCategoryFilter.UNCATEGORIZED; filterOpen = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) },
                            selected = category == null && categoryFilter == WalletCategoryFilter.UNCATEGORIZED)
                        state.categoryRecords.forEach { value -> MonicaDropdownMenuItem(text = { Text(value.name) }, onClick = { category = value.id; categoryFilter = WalletCategoryFilter.CATEGORY; if (!showLocal) state.selectSecondarySource(VaultDestination.WALLET, "local"); filterOpen = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) },
                            selected = category == value.id && categoryFilter == WalletCategoryFilter.CATEGORY) }
                        HorizontalDivider()
                        MigratedWalletType.entries.forEach { value -> MonicaDropdownMenuItem(text = { Text(stringResource(value.label)) }, trailingIcon = { if (type == value) Icon(MonicaIcons.Action.check, null) }, onClick = { type = value; filterOpen = false },
                            selected = type == value) }
                        SecondaryDatabaseMenuItems(
                            state = state,
                            destination = VaultDestination.WALLET,
                            sourceKey = effectiveSource,
                            menuTagPrefix = "wallet_menu_source",
                            onDismiss = { filterOpen = false },
                            onSelectExternalSource = {
                                if (categoryFilter == WalletCategoryFilter.CATEGORY) {
                                    category = null; categoryFilter = WalletCategoryFilter.ALL
                                }
                            },
                        )
                    }
                }
                if (isDesktopUi && selected.isEmpty()) DesktopToolbarAdd(stringResource(Res.string.migration_wallet_add)) {
                    openEditor(null)
                }
                if (!isDesktopUi) IconButton(onClick = { searchOpen = true }) { Icon(MonicaIcons.Action.search, stringResource(Res.string.migration_wallet_search)) }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.migration_wallet_more_options)) }
                    MonicaDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                        style = MonicaMenuStyle.CHOICE) {
                        MigratedWalletType.entries.forEach { value -> MonicaDropdownMenuItem(text = { Text(stringResource(value.label)) }, onClick = { type = value; menuOpen = false },
                            selected = type == value) }
                        if (state.shouldAutoHideBottomNavigation) MonicaDropdownMenuItem(
                            text = { Text(stringResource(Res.string.nav_settings)) },
                            leadingIcon = { Icon(MonicaIcons.Navigation.settings, null) },
                            onClick = { menuOpen = false; state.selectDestination(com.monicapass.kmp.presentation.VaultDestination.SETTINGS) })
                    }
                }
            })
    }
    val list: @Composable (Modifier) -> Unit = { pane ->
        LaunchedEffect(Unit) { if (isDesktopUi && activeRow in orderedRows) listFocus.requestFocus() }
        Scaffold(modifier = pane, topBar = toolbar,
            floatingActionButton = { if (!isDesktopUi && selected.isEmpty()) FloatingActionButton(onClick = { openEditor(null) }) { Icon(MonicaIcons.Action.add, stringResource(Res.string.migration_wallet_add)) } },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (isDesktopUi && showLocal && selected.isEmpty() && state.isUnlocked) WalletExpiryNotice(all, ::openDetail)
                if (isDesktopUi && selected.isEmpty() && (sourceTiles.isNotEmpty() || effectiveSource != null)) {
                    SecondaryQuickFilterBar(
                        state = state,
                        destination = VaultDestination.WALLET,
                        sourceKey = effectiveSource,
                        barTag = "wallet_quick_shortcuts",
                        chipTag = "wallet_quick_database",
                        menuTagPrefix = "wallet_quick_source",
                        onSelectExternalSource = {
                            if (categoryFilter == WalletCategoryFilter.CATEGORY) {
                                category = null; categoryFilter = WalletCategoryFilter.ALL
                            }
                        },
                    ) {
                        ExpressiveFilterChip(
                            selected = categoryFilter == WalletCategoryFilter.STARRED,
                            onClick = {
                                category = null
                                categoryFilter = if (categoryFilter == WalletCategoryFilter.STARRED) WalletCategoryFilter.ALL else WalletCategoryFilter.STARRED
                                if (!showLocal) state.selectSecondarySource(VaultDestination.WALLET, null)
                            },
                            label = { Text(stringResource(Res.string.migration_wallet_filter_starred)) },
                            animated = !state.reduceAnimations,
                            leadingIcon = {
                                Icon(
                                    if (categoryFilter == WalletCategoryFilter.STARRED) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                )
                            },
                            modifier = Modifier.testTag("wallet_quick_starred"),
                        )
                        ExpressiveFilterChip(
                            selected = categoryFilter == WalletCategoryFilter.UNCATEGORIZED,
                            onClick = {
                                category = null
                                categoryFilter = if (categoryFilter == WalletCategoryFilter.UNCATEGORIZED) WalletCategoryFilter.ALL else WalletCategoryFilter.UNCATEGORIZED
                                if (!showLocal) state.selectSecondarySource(VaultDestination.WALLET, null)
                            },
                            label = { Text(stringResource(Res.string.migration_wallet_filter_uncategorized)) },
                            animated = !state.reduceAnimations,
                            leadingIcon = {
                                Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
                            },
                            modifier = Modifier.testTag("wallet_quick_uncategorized"),
                        )
                    }
                }
                val listWidth = if (isDesktopUi && !LocalDesktopSplitList.current) Modifier.widthIn(max = 480.dp) else Modifier
                val listPane = Modifier.align(Alignment.CenterHorizontally).then(listWidth).fillMaxWidth()
                if (isDesktopUi && effectiveSource != "local") {
                    NativeCatalogItemsSection(
                        state = state,
                        page = NativeItemPage.WALLET,
                        modifier = if (visible.isEmpty()) listPane else listPane.heightIn(max = 212.dp),
                        sourceFilter = effectiveSource,
                        searchQuery = state.searchQuery,
                        onVisibleCountChange = { nativeRowCount = it },
                    )
                } else LaunchedEffect(effectiveSource) { nativeRowCount = 0 }
            Box(listPane.weight(1f)) {
                val listState = rememberLazyListState()
                var localSingles by remember { mutableStateOf(singles) }
                var dragBase by remember { mutableStateOf<List<VaultSecureItem>?>(null) }
                var singlesBase by remember { mutableStateOf<List<VaultSecureItem>>(emptyList()) }
                var orderBase by remember { mutableStateOf<List<String>>(emptyList()) }
                var stacksBase by remember { mutableStateOf<List<VaultWalletStack>>(emptyList()) }
                var selectionBase by remember { mutableStateOf<Set<String>>(emptySet()) }
                var filterBase by remember { mutableStateOf<List<Any?>>(emptyList()) }
                var sessionVersion by remember { mutableLongStateOf(0) }
                var invalidated by remember { mutableStateOf(false) }
                var pendingOrder by remember { mutableStateOf<List<String>?>(null) }
                val interactions = remember { MutableInteractionSource() }
                val resumed = LocalAppResumed.current
                val latestSingles by rememberUpdatedState(singles)
                val latestAll by rememberUpdatedState(all)
                val latestSelected by rememberUpdatedState(selected)
                val latestResumed by rememberUpdatedState(resumed)
                val filters = listOf(state.searchQuery, type, category, categoryFilter, effectiveSource)
                val latestFilters by rememberUpdatedState(filters)
                val reorderEnabled = selected.isNotEmpty() && resumed && state.isUnlocked
                fun sourceUnchanged() = state.isUnlocked && latestResumed && latestSelected.isNotEmpty() &&
                    latestSelected == selectionBase && latestFilters == filterBase &&
                    state.desktopSessionVersion == sessionVersion && state.walletItemOrder == orderBase &&
                    state.walletStacks == stacksBase && latestAll == dragBase && latestSingles == singlesBase
                fun startDrag() {
                    if (!state.isUnlocked || !latestResumed || latestSelected.isEmpty() || dragBase != null) return
                    dragBase = latestAll.toList()
                    singlesBase = latestSingles.toList()
                    orderBase = state.walletItemOrder.toList()
                    stacksBase = state.walletStacks.toList()
                    selectionBase = latestSelected.toSet()
                    filterBase = latestFilters.toList()
                    sessionVersion = state.desktopSessionVersion
                    localSingles = singlesBase
                    invalidated = false
                }
                val reorder = rememberReorderableLazyListState(listState) { from, to ->
                    val a = localSingles.indexOfFirst { it.id == from.key }; val b = localSingles.indexOfFirst { it.id == to.key }
                    if (dragBase != null && !invalidated && sourceUnchanged() && a >= 0 && b >= 0 && a != b) {
                        localSingles = localSingles.toMutableList().apply { add(b, removeAt(a)) }
                    }
                }
                LaunchedEffect(singles, all, selected, filters, resumed, state.isUnlocked,
                    state.desktopSessionVersion, state.walletItemOrder, state.walletStacks, dragBase, pendingOrder) {
                    if (dragBase != null) {
                        if (!sourceUnchanged()) { invalidated = true; localSingles = latestSingles }
                    } else {
                        localSingles = orderNoteItems(singles, pendingOrder ?: singles.map { it.id }, VaultSecureItem::id)
                        if (pendingOrder == all.map { it.id }) pendingOrder = null
                    }
                }
                LaunchedEffect(interactions) {
                    interactions.interactions.collect { interaction ->
                        when (interaction) {
                            is DragInteraction.Cancel -> {
                                dragBase = null; pendingOrder = null; invalidated = true; localSingles = latestSingles
                            }
                            is DragInteraction.Stop -> dragBase?.let { before ->
                                // Reorder standalone visible slots only; stack membership and hidden cards stay put.
                                val after = mergeVisibleNoteOrder(before.map { it.id }, localSingles.map { it.id })
                                if (!invalidated && sourceUnchanged() && after != before.map { it.id }) {
                                    pendingOrder = after
                                    state.reorderWalletItems(after)
                                } else { pendingOrder = null; localSingles = latestSingles }
                                dragBase = null
                            }
                            else -> Unit
                        }
                    }
                }
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()
                    .testTag(if (reorder.isAnyItemDragging) "wallet_list_drag_active" else "wallet_list_drag_idle").focusRequester(listFocus)
                    .onFocusChanged { listFocused = it.isFocused }
                    .desktopListKeyboardNavigation(orderedRows, activeRow,
                        pageSize = listState::keyboardPageSize,
                        onActiveChange = { id ->
                            activeRow = id
                            listScope.launch { listState.revealKeyboardItem(orderedRows.indexOf(id), state.reduceAnimations) }
                        },
                        onOpen = ::openItem, onEdit = { id ->
                            val allowed = id.startsWith("stack:") || visible.firstOrNull { it.id == id }?.let { item -> contextActions(item).any { it.shortcut == DesktopMenuShortcut.EDIT && it.available } } == true
                            if (allowed) { if (id in visibleIds) openEditor(id) else openItem(id) }
                        }, onSelectAll = { selected = visibleIds },
                        onToggleSelection = { modifySelection(it, true, false) },
                        onRangeSelection = { anchor, id -> if (selectionAnchor == null) selectionAnchor = anchor; modifySelection(id, false, true) }),
                    contentPadding = PaddingValues(
                        start = 12.dp, top = 8.dp, end = if (isDesktopUi) 20.dp else 12.dp,
                        bottom = if (isDesktopUi && selected.isEmpty()) 12.dp else 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (isDesktopUi) 4.dp else 8.dp),
                ) {
                    if (visible.isEmpty() && (!isDesktopUi || nativeRowCount == 0)) item { SecondaryEmptyState(stringResource(Res.string.migration_wallet_ime_empty_card_wallet_title)) }
                    items(stacks, key = { "stack:${it.id}" }) { stack ->
                        val visibleCover = browseStack != stack.id || showCover
                        val focused = listFocused && activeRow == "stack:${stack.id}"
                        val stackIds = stack.memberIds.filter { it in visibleIds }.toSet()
                        val displayedCover = stack.coverId.takeIf { it in stackIds } ?: stackIds.first()
                        val member = all.first { it.id == displayedCover }
                        DesktopItemContextMenu(stackContextActions(stack)) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = if (isDesktopUi) 4.dp else 0.dp)
                            .padding(bottom = 14.dp).desktopItemClickable(
                            onClick = { openItem("stack:${stack.id}") },
                            onLongClick = { selected = selected + stackIds },
                            onModifiedClick = { control, shift -> modifySelection("stack:${stack.id}", control, shift) })) {
                            Box(Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_ASPECT_RATIO).onGloballyPositioned { coverBounds[stack.id] = it.boundsInWindow() }) {
                                WalletStackBackplates((stack.memberIds.size - 1).coerceAtMost(3), Modifier.fillMaxSize())
                                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (visibleCover) 1f else 0f }) {
                                    WalletStackFace(member, state, Modifier.fillMaxSize().then(
                                        if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, WalletCardCornerShape) else Modifier
                                    ), actions = {
                                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(stringResource(Res.string.migration_wallet_wallet_stack_count, stack.memberIds.size),
                                                    style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                    modifier = Modifier.widthIn(max = 92.dp))
                                                if (selected.isNotEmpty()) {
                                                    Checkbox(stackIds.all { it in selected }, { checked ->
                                                        selected = if (checked) selected + stackIds else selected - stackIds
                                                    }, enabled = visibleCover)
                                                } else IconButton(onClick = { stackDialog = stack }, enabled = visibleCover) {
                                                    Icon(MonicaIcons.Action.more, stringResource(Res.string.migration_wallet_wallet_stack_manage))
                                                }
                                            }
                                        }
                                    })
                                }
                            }
                        }
                        }
                    }
                    items(localSingles, key = { it.id }) { item ->
                        ReorderableItem(reorder, key = item.id, enabled = reorderEnabled) {
                            DesktopItemContextMenu(contextActions(item)) {
                                val drag = if (selected.isNotEmpty()) Modifier.longPressDraggableHandle(
                                    enabled = reorderEnabled, interactionSource = interactions, onDragStarted = { startDrag() },
                                ) else Modifier
                                WalletListCard(
                                    item, item.id in selected, selected.isNotEmpty(), modifier = drag,
                                    focused = listFocused && activeRow == item.id,
                                    onClick = { openItem(item.id) },
                                    onLongClick = { selected = selected + item.id },
                                    onSelectionChange = { checked -> selected = if (checked) selected + item.id else selected - item.id },
                                    onFavorite = { mutateFromList { state.toggleSecureItemFavorite(item.id) } },
                                    onDelete = { mutateFromList { deleteIds = setOf(item.id) } },
                                    onMoveUp = if (item.id != singles.firstOrNull()?.id) ({ moveItem(item.id, -1) }) else null,
                                    onMoveDown = if (item.id != singles.lastOrNull()?.id) ({ moveItem(item.id, 1) }) else null,
                                    state = state,
                                    onDoubleClick = if (selected.isEmpty()) ({ openEditor(item.id) }) else null,
                                    onModifiedClick = { control, shift -> modifySelection(item.id, control, shift) },
                                    dragHandle = {
                                        if (isDesktopUi) DesktopTooltip(stringResource(Res.string.desktop_drag_reorder)) {
                                            Icon(
                                                Icons.Default.DragHandle, stringResource(Res.string.desktop_drag_reorder),
                                                Modifier.testTag("wallet_drag_${item.id}").draggableHandle(
                                                    enabled = reorderEnabled, interactionSource = interactions, onDragStarted = { startDrag() },
                                                ).padding(start = 8.dp).size(24.dp),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                if (selected.isNotEmpty()) VaultSelectionBar(
                    tag = "wallet", count = selected.size, allSelected = selected == visibleIds,
                    allFavorite = visible.none { it.id in selected && !it.isFavorite },
                    onAll = { selected = if (selected == visibleIds) emptySet() else visibleIds },
                    onFavorite = {
                        val ids = selected.intersect(visibleIds)
                        mutateFromList { state.toggleSecureItemsFavorite(ids); selected = emptySet() }
                    },
                    extra = ActionStripItem(MonicaIcons.Action.grid, stringResource(Res.string.migration_wallet_wallet_stack_create),
                        onClick = { addToStack = true }, enabled = selected.size >= 2 || stacks.isNotEmpty()),
                    onMove = { mutateFromList { moveOpen = true } },
                    onDelete = { mutateFromList { deleteIds = selected } },
                    onClose = { selected = emptySet() },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                )
            }
            }
        }
        if (deleteIds.isNotEmpty()) AlertDialog(
            onDismissRequest = { deleteIds = emptySet() },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.migration_wallet_delete), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
            text = { Text(stringResource(Res.string.migration_wallet_delete_card_message)) },
            confirmButton = {
                Button(
                    onClick = { state.requestSecureItemsDeletion(deleteIds.intersect(visibleIds)); deleteIds = emptySet(); selected = emptySet() },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text(stringResource(Res.string.migration_wallet_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteIds = emptySet() }) { Text(stringResource(Res.string.migration_wallet_cancel)) } },
        )
        if (moveOpen) AlertDialog(
            onDismissRequest = { moveOpen = false },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.migration_wallet_move_to_category), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = { state.moveSecureItemsToCategory(selected, null); selected = emptySet(); moveOpen = false },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.migration_wallet_filter_uncategorized), Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) }
                    state.categoryRecords.forEach { value ->
                        Surface(
                            onClick = { state.moveSecureItemsToCategory(selected, value.id); selected = emptySet(); moveOpen = false },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(value.name, Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moveOpen = false }) { Text(stringResource(Res.string.migration_wallet_cancel)) } },
        )
        if (addToStack) AlertDialog(
            onDismissRequest = { addToStack = false },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.migration_wallet_wallet_stack_create), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selected.size >= 2) Surface(
                        onClick = { val ids = visible.filter { it.id in selected }.map { it.id }; state.saveWalletStack(VaultWalletStack(state.createItemId(), ids, ids.first())); selected = emptySet(); addToStack = false },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.migration_wallet_wallet_stack_create), Modifier.padding(horizontal = 14.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer) }
                    stacks.forEach { stack ->
                        Surface(
                            onClick = { state.saveWalletStack(stack.copy(memberIds = (stack.memberIds + selected).distinct())); selected = emptySet(); addToStack = false },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(Res.string.migration_wallet_wallet_stack_add_to_existing) + " · " + all.first { it.id == stack.coverId }.title, Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addToStack = false }) { Text(stringResource(Res.string.migration_wallet_cancel)) } },
        )
        stackDialog?.let { stack -> WalletStackManagement(stack, all, onDismiss = { stackDialog = null }, onSave = { state.saveWalletStack(it); stackDialog = null }, onDissolve = { state.dissolveWalletStack(stack.id); stackDialog = null }) }
        stacks.firstOrNull { it.id == browseStack }?.let { stack ->
            val cards = stack.memberIds.mapNotNull { id -> all.firstOrNull { it.id == id } }.filter { it.id in visibleIds }
            WalletStackBrowser(stack, cards, state, originBounds = coverBounds[stack.id] ?: activeBounds?.let { Rect(it[0], it[1], it[2], it[3]) },
                initialCardId = focusedCardId ?: stack.coverId, animateEntrance = !browserOpened,
                onOpened = { browserOpened = true }, onFocusedCardChanged = { focusedCardId = it },
                onCollapseStart = { focused ->
                    if (stack.coverId in visibleIds && focused != stack.coverId) {
                        state.saveWalletStack(stack.copy(coverId = focused))
                    }
                },
                onRevealCover = { showCover = true }, onDismiss = { browseStack = null; browserOpened = false },
                onOpenCard = { openDetail(it.id) }, onManage = { stackDialog = stack },
                reduceAnimations = state.reduceAnimations, loopEnabled = state.walletStackLoopEnabled)
        }
    }
    WalletStackOverlayHost(modifier) {
        DesktopMasterDetail(detail = detail, emptyDetail = emptyDetail, preferredListWidth = 384.dp, list = { pane ->
            savedList.SaveableStateProvider("wallet-list") {
                DesktopItemContextMenu(keyboardActions, keyboardOnly = true) { list(pane) }
            }
        })
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WalletStackManagement(stack: VaultWalletStack, items: List<VaultSecureItem>, onDismiss: () -> Unit, onSave: (VaultWalletStack) -> Unit, onDissolve: () -> Unit) {
    var members by remember(stack) { mutableStateOf(stack.memberIds) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.migration_wallet_wallet_stack_manage), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.migration_wallet_wallet_stack_manage_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                members.forEachIndexed { index, id ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(items.firstOrNull { it.id == id }?.title.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            IconButton(enabled = index > 0, onClick = { members = members.toMutableList().apply { add(index - 1, removeAt(index)) } }) { Icon(MonicaIcons.Action.expandLess, stringResource(Res.string.migration_wallet_move_up)) }
                            IconButton(enabled = index < members.lastIndex, onClick = { members = members.toMutableList().apply { add(index + 1, removeAt(index)) } }) { Icon(MonicaIcons.Action.expandMore, stringResource(Res.string.migration_wallet_move_down)) }
                            IconButton(onClick = { members = members - id }) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_wallet_stack_remove_card)) }
                        }
                    }
                }
                TextButton(onClick = onDissolve, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(Res.string.migration_wallet_wallet_stack_dissolve))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (members.size < 2) onDissolve() else onSave(stack.copy(memberIds = members, coverId = members.first())) },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.migration_wallet_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.migration_wallet_cancel)) } },
    )
}
