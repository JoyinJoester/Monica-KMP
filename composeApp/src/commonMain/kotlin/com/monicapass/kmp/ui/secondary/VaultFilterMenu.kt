package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.FilterMenuPanel
import com.monicapass.kmp.ui.components.FilterMenuList
import com.monicapass.kmp.ui.components.DesktopFilterTools
import com.monicapass.kmp.ui.components.filterSectionLabel
import com.monicapass.kmp.ui.components.filterTextMatches
import com.monicapass.kmp.ui.components.requestOpenProviderManager
import com.monicapass.kmp.ui.components.requestOpenProviderSource
import androidx.compose.ui.semantics.Role
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.FilterSectionHeader
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.CategoryEdit
import com.monicapass.kmp.ui.password.CategoryEditDialog
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun clearVaultFilters(state: VaultAppState) {
    state.unifiedVaultSource = null
    state.updateVaultV2Preferences(state.vaultV2Preferences.copy(filter = "ALL", favoritesOnly = false,
        uncategorizedOnly = false, categoryId = null))
}

@Composable
internal fun VaultFilterChip(state: VaultAppState, selected: Boolean, label: String, icon: ImageVector,
    tag: String, selectionRole: Role = Role.RadioButton, onClick: () -> Unit) {
    ExpressiveFilterChip(selected, onClick, { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = if (isDesktopUi) 320.dp else 240.dp)) }, animated = !state.reduceAnimations, selectionRole = selectionRole,
        leadingIcon = { Icon(icon, null, Modifier.size(FilterChipDefaults.IconSize)) }, modifier = Modifier.testTag(tag))
}

@Composable
internal fun VaultQuickFilter(state: VaultAppState, id: String, prefix: String = "vault-quick-") {
    val prefs = state.vaultV2Preferences
    val selected = when (id) {
        "FAVORITE" -> prefs.favoritesOnly
        "UNCATEGORIZED" -> prefs.uncategorizedOnly
        else -> prefs.filter == id
    }
    val label = stringResource(when (id) {
        "FAVORITE" -> Res.string.password_list_quick_filter_favorite
        "UNCATEGORIZED" -> Res.string.password_list_quick_filter_uncategorized
        else -> UnifiedVaultKind.valueOf(id).label()
    })
    val icon = when (id) {
        "FAVORITE" -> if (selected) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder
        "UNCATEGORIZED" -> MonicaIcons.Action.folder
        else -> UnifiedVaultKind.valueOf(id).icon()
    }
    VaultFilterChip(state, selected, label, icon, prefix + id, selectionRole = if (id in setOf("FAVORITE", "UNCATEGORIZED")) Role.Checkbox else Role.RadioButton) {
        state.updateVaultV2Preferences(when (id) {
            "FAVORITE" -> prefs.copy(favoritesOnly = !selected)
            "UNCATEGORIZED" -> prefs.copy(uncategorizedOnly = !selected, categoryId = null)
            else -> prefs.copy(filter = if (selected) "ALL" else id)
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VaultFilterMenu(state: VaultAppState, expanded: Boolean, width: Dp, onDismiss: () -> Unit) {
    val desktop = isDesktopUi
    var edit by remember { mutableStateOf(false) }
    var categoryEdit by remember { mutableStateOf<CategoryEdit?>(null) }
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    val prefs = state.vaultV2Preferences
    val categories = state.categoryRecords.filter { it.bitwardenVaultId == null && it.bitwardenFolderId == null && it.mdbxDatabaseId == null }
        .sortedBy { it.sortOrder }
    val sections = listOf("databases", "folders", "quick")
    if (expanded) FilterMenuPanel(width, "vault-filter-menu", sections, edit, "vault-filter-section-", "vault-filter-done", onDismiss) { tab, query ->
        FilterMenuList {
            sections.forEach { section ->
                if (tab != null && section != tab) return@forEach
                if (tab == null) FilterSectionHeader(
                    title = stringResource(filterSectionLabel(section)),
                    collapsed = section in collapsed,
                    modifier = Modifier.fillMaxWidth().testTag("vault-filter-section-$section"),
                ) {
                    collapsed = if (section in collapsed) collapsed - section else collapsed + section
                }
                if (tab != null || section !in collapsed || edit) when (section) {
                    "databases" -> {
                        val allLabel = stringResource(Res.string.filter_all)
                        val localLabel = stringResource(Res.string.category_selection_menu_local_database)
                        val sources = state.providers.sourceTiles().filter { filterTextMatches(it.name, query) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (filterTextMatches(allLabel, query)) VaultFilterChip(state, state.unifiedVaultSource == null, stringResource(Res.string.filter_all),
                                MonicaIcons.Action.folder, "vault-source-all") { state.unifiedVaultSource = null }
                            if (filterTextMatches(localLabel, query)) VaultFilterChip(state, state.unifiedVaultSource == "local", stringResource(Res.string.category_selection_menu_local_database),
                                MonicaIcons.Action.folder, "vault-source-local") { state.unifiedVaultSource = "local" }
                            sources.forEach { tile ->
                                VaultFilterChip(state, state.unifiedVaultSource == tile.key, tile.name,
                                    if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords, "vault-source-${tile.key}") {
                                    if (!state.providers.busy) {
                                        if (tile.open) {
                                            state.unifiedVaultSource = tile.key
                                            if (prefs.categoryId != null) state.updateVaultV2Preferences(prefs.copy(categoryId = null))
                                        } else {
                                            onDismiss()
                                            requestOpenProviderSource(state, tile) {
                                                state.unifiedVaultSource = tile.key
                                                if (prefs.categoryId != null) state.updateVaultV2Preferences(prefs.copy(categoryId = null))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (sources.isEmpty() && !filterTextMatches(allLabel, query) && !filterTextMatches(localLabel, query))
                            Text(stringResource(Res.string.no_results), Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall)
                        if (!edit && state.providers.sourceTiles().isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.providers.sourceTiles().firstOrNull { it.key == state.unifiedVaultSource && it.open }?.let { tile ->
                                    TextButton(onClick = { onDismiss(); requestOpenProviderSource(state, tile) },
                                        modifier = Modifier.testTag("vault-source-open-manager")) {
                                        Text("${stringResource(Res.string.providers_open)} · ${tile.name}")
                                    }
                                }
                                if (state.providers.available) TextButton(onClick = { onDismiss(); requestOpenProviderManager(state) },
                                    modifier = Modifier.testTag("vault-source-manage-all")) {
                                    Text(stringResource(Res.string.providers_title))
                                }
                            }
                        }
                    }
                    "folders" -> {
                        val allLabel = stringResource(Res.string.kmp_ui_all_categories)
                        val matching = categories.filter { filterTextMatches(it.name, query) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (filterTextMatches(allLabel, query)) VaultFilterChip(state, prefs.categoryId == null, stringResource(Res.string.kmp_ui_all_categories),
                                MonicaIcons.Action.folder, "vault-category-all") {
                                state.updateVaultV2Preferences(prefs.copy(categoryId = null, uncategorizedOnly = false))
                            }
                            matching.forEach { category ->
                                VaultFilterChip(state, prefs.categoryId == category.id, category.name,
                                    if (edit) MonicaIcons.Action.edit else MonicaIcons.Action.folder, "vault-category-${category.id}") {
                                    if (edit) categoryEdit = CategoryEdit(category, state.categoryRecords)
                                    else {
                                        state.unifiedVaultSource = "local"
                                        state.updateVaultV2Preferences(prefs.copy(categoryId = if (!desktop && prefs.categoryId == category.id) null else category.id, uncategorizedOnly = false))
                                    }
                                }
                            }
                        }
                        if (matching.isEmpty() && !filterTextMatches(allLabel, query))
                            Text(stringResource(Res.string.no_results), Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    else -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            VaultQuickFilter(state, "FAVORITE", "vault-menu-quick-")
                            VaultQuickFilter(state, "UNCATEGORIZED", "vault-menu-quick-")
                        }
                        Text(stringResource(Res.string.common_account_template_type), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            UnifiedVaultKind.entries.forEach { kind ->
                                VaultFilterChip(state, prefs.filter == kind.name, stringResource(kind.label()), kind.icon(), "vault-kind-${kind.name}") {
                                    state.updateVaultV2Preferences(prefs.copy(filter = kind.name))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (isDesktopUi) DesktopFilterTools(edit, "vault-new-category", "vault-edit-categories", "vault-clear-filters",
            { categoryEdit = CategoryEdit(null, state.categoryRecords) }, { edit = !edit }, { clearVaultFilters(state) }, onDismiss)
        else Column(Modifier.padding(horizontal = 16.dp)) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ categoryEdit = CategoryEdit(null, state.categoryRecords) }, Modifier.weight(1f).fillMaxHeight().testTag("vault-new-category"), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(stringResource(Res.string.providers_new_folder))
                }
                FilledTonalButton({ edit = !edit }, Modifier.weight(1f).fillMaxHeight().testTag("vault-edit-categories"), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.ux_edit_layout))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ clearVaultFilters(state) }, Modifier.testTag("vault-clear-filters")) { Text(stringResource(Res.string.local_clear_filters)) }
                TextButton(onDismiss, Modifier.testTag("vault-filter-done")) { Text(stringResource(Res.string.close)) }
            }
        }
    }
    if (expanded) categoryEdit?.let { CategoryEditDialog(state, it) { categoryEdit = null } }
    LaunchedEffect(expanded) { if (!expanded) { edit = false; categoryEdit = null } }
}
