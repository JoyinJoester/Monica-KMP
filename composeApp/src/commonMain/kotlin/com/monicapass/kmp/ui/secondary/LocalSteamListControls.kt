package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import com.monicapass.kmp.ui.AdaptiveModalPanel

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.DesktopFilterFooter
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.components.FilterMenuButton
import com.monicapass.kmp.ui.components.FilterMenuList
import com.monicapass.kmp.ui.components.FilterMenuPanel
import com.monicapass.kmp.ui.components.SecondaryDatabaseMenuItems
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.StandaloneSettingsMenu
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LocalSteamListTopBar(state: VaultAppState, selectedCategory: String?, searchExpanded: Boolean,
    selectionActive: Boolean, onAdd: () -> Unit, onSearch: (String) -> Unit, onExpand: (Boolean) -> Unit, onCategory: (String?) -> Unit,
    onOnline: (() -> Unit)? = null, sourceKey: String? = null, onSelectExternalSource: () -> Unit = {}) {
    var categoryMenu by remember { mutableStateOf(false) }
    val selectedTile = state.providers.sourceTiles().firstOrNull { it.key == sourceKey }
    val title = if (!hasDatabaseSidebar && selectedTile != null) selectedTile.name else stringResource(Res.string.nav_steam)
    ExpressiveTopBar(title, state.searchQuery, onSearch, searchExpanded, onExpand,
        searchHint = stringResource(Res.string.steam_search_tokens_hint), searchBackEnabled = !selectionActive,
        actions = {
            if (onOnline != null && state.steamOnlineAvailable) TextButton(onClick = onOnline, modifier = Modifier.testTag("steam_online_open")) { Text(stringResource(Res.string.pc_steam_online)) }
            val desktop = isDesktopUi
            val sidebar = hasDatabaseSidebar
            val steamActiveFilters = listOf(selectedCategory != null, !sidebar && sourceKey != null).count { it }
            if (desktop) {
                val hasDatabases = !sidebar && (state.providers.sourceTiles().isNotEmpty() || sourceKey != null)
                val sections = if (hasDatabases) listOf("databases", "folders") else listOf("folders")
                val activeSections = buildSet {
                    if (!sidebar && sourceKey != null) add("databases")
                    if (selectedCategory != null) add("folders")
                }
                if (!sidebar || sourceKey == null || sourceKey == "local") Box {
                    FilterMenuButton(steamActiveFilters, "steam_category_filter") { categoryMenu = true }
                    if (categoryMenu) FilterMenuPanel(
                        width = 360.dp,
                        tag = "steam_filter_menu",
                        order = sections,
                        editing = false,
                        sectionPrefix = "steam_filter_section_",
                        closeTag = "steam_filter_close",
                        dismiss = { categoryMenu = false },
                        initialSection = "folders",
                        activeCount = steamActiveFilters,
                        activeSections = activeSections,
                        footer = {
                            DesktopFilterFooter(
                                clearTag = "steam_filter_clear",
                                clear = {
                                    requestSecondaryFilterSourceChange(state, { categoryMenu = false }) {
                                        onCategory(null)
                                        if (!sidebar) state.selectSecondarySource(VaultDestination.STEAM, null)
                                    }
                                },
                                done = { categoryMenu = false },
                            )
                        },
                    ) { tab, query ->
                        FilterMenuList {
                            when (tab) {
                                "databases" -> SecondaryFilterDatabasesContent(
                                    state = state,
                                    destination = VaultDestination.STEAM,
                                    sourceKey = sourceKey,
                                    query = query,
                                    tagPrefix = "steam_menu_source",
                                    onDismiss = { categoryMenu = false },
                                    onSelectExternalSource = onSelectExternalSource,
                                )

                                else -> SecondaryFilterCategoriesContent(
                                    state = state,
                                    categories = localSteamCategories(state.categoryRecords),
                                    selectedCategoryId = selectedCategory,
                                    query = query,
                                    allLabel = stringResource(Res.string.filter_all),
                                    allTag = "steam_filter_all",
                                    itemTagPrefix = "steam_filter_",
                                    onSelectAll = { onCategory(null) },
                                    onSelectCategory = { category ->
                                        if (sourceKey == null || sourceKey == "local") onCategory(category.id)
                                        else requestSecondaryFilterSourceChange(state, { categoryMenu = false }) { onCategory(category.id) }
                                    },
                                )
                            }
                        }
                    }
                }
            } else Box {
                IconButton(onClick = { categoryMenu = true }, modifier = Modifier.testTag("steam_category_filter")) {
                    Icon(MonicaIcons.Action.folder, stringResource(Res.string.database_source_label))
                }
                MonicaDropdownMenu(categoryMenu, { categoryMenu = false },
                    style = MonicaMenuStyle.CHOICE) {
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.filter_all)) },
                        trailingIcon = if (selectedCategory == null) ({ Icon(MonicaIcons.Action.check, null) }) else null,
                        modifier = Modifier.testTag("steam_filter_all"), onClick = { categoryMenu = false; onCategory(null) },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) },
                        selected = selectedCategory == null)
                    localSteamCategories(state.categoryRecords).forEach { category ->
                        MonicaDropdownMenuItem(text = { Text(category.name) },
                            trailingIcon = if (selectedCategory == category.id) ({ Icon(MonicaIcons.Action.check, null) }) else null,
                            modifier = Modifier.testTag("steam_filter_${category.id}"), onClick = { categoryMenu = false; onCategory(category.id) },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) },
                            selected = selectedCategory == category.id)
                    }
                    SecondaryDatabaseMenuItems(
                        state = state,
                        destination = VaultDestination.STEAM,
                        sourceKey = sourceKey,
                        menuTagPrefix = "steam_menu_source",
                        onDismiss = { categoryMenu = false },
                        onSelectExternalSource = onSelectExternalSource,
                    )
                }
            }
            if (!isDesktopUi) IconButton(onClick = { onExpand(true) }, modifier = Modifier.testTag("steam_search_open")) {
                Icon(MonicaIcons.Action.search, stringResource(Res.string.search))
            }
            if (desktop && !selectionActive) com.monicapass.kmp.ui.components.DesktopToolbarAdd(
                stringResource(Res.string.steam_add_account_title), Modifier.testTag("steam_add"), onClick = onAdd,
            )
            StandaloneSettingsMenu(state)
        })
}

@Composable
internal fun LocalSteamSelectionBar(count: Int, onExit: () -> Unit, onAll: () -> Unit,
    onMove: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.testTag("steam_selection_bar"), shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest, tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Text(count.toString(), Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("steam_selection_count"), style = MaterialTheme.typography.labelLarge)
            }
            IconButton(onClick = onAll, modifier = Modifier.size(40.dp).testTag("steam_selection_all")) { Icon(MonicaIcons.Action.checklist, stringResource(Res.string.select_all)) }
            IconButton(onClick = onMove, modifier = Modifier.size(40.dp).testTag("steam_selection_move")) { Icon(MonicaIcons.Action.folder, stringResource(Res.string.move_to_category)) }
            IconButton(onClick = onDelete, modifier = Modifier.size(40.dp).testTag("steam_selection_delete")) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete)) }
            IconButton(onClick = onExit, modifier = Modifier.size(40.dp).testTag("steam_selection_exit")) { Icon(Icons.Default.Close, stringResource(Res.string.close)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalSteamMoveSheet(state: VaultAppState, selectedIds: Set<String>, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val expected = remember { state.secureItems.toList() }
    val selected = remember { selectedIds.toSet() }
    val generation = remember { state.localSteamEditGeneration }
    val categories = remember { localSteamCategories(state.categoryRecords) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun move(category: VaultCategory?) {
        if (busy) return
        busy = true; failed = false
        scope.launch {
            try { if (state.moveLocalSteamItems(selected, category, expected, generation)) onSaved() else failed = true }
            finally { busy = false }
        }
    }
    AdaptiveModalPanel(onDismissRequest = { if (!busy) onDismiss() }, modifier = Modifier.testTag("steam_move_sheet")) {
        val desktop = isDesktopUi
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.move_to_category), style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            if (failed) Text(stringResource(Res.string.save_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("steam_move_error"))
            Surface(
                onClick = { move(null) },
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().testTag("steam_move_uncategorized"),
            ) {
                Text(stringResource(Res.string.password_list_quick_filter_uncategorized), Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
            }
            categories.forEach { category ->
                Surface(
                    onClick = { move(category) },
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().testTag("steam_move_${category.id}"),
                ) {
                    Text(category.name, Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                }
            }
            TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.align(Alignment.End).testTag("steam_move_cancel")) { Text(stringResource(Res.string.cancel)) }
        }
    }
}
