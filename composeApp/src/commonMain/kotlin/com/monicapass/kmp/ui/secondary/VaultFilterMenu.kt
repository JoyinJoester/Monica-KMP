package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.CategoryEdit
import com.monicapass.kmp.ui.password.CategoryEditDialog
import com.monicapass.kmp.ui.password.FilterMenuPosition
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun clearVaultFilters(state: VaultAppState) {
    state.unifiedVaultSource = null
    state.updateVaultV2Preferences(state.vaultV2Preferences.copy(filter = "ALL", favoritesOnly = false,
        uncategorizedOnly = false, categoryId = null))
}

@Composable
internal fun VaultFilterChip(state: VaultAppState, selected: Boolean, label: String, icon: ImageVector,
    tag: String, onClick: () -> Unit) {
    ExpressiveFilterChip(selected, onClick, { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 240.dp)) }, animated = !state.reduceAnimations,
        leadingIcon = { Icon(icon, null, Modifier.size(24.dp)) }, modifier = Modifier.testTag(tag))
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
    VaultFilterChip(state, selected, label, icon, prefix + id) {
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
    var edit by remember { mutableStateOf(false) }
    var categoryEdit by remember { mutableStateOf<CategoryEdit?>(null) }
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    val prefs = state.vaultV2Preferences
    val categories = state.categoryRecords.filter { it.bitwardenVaultId == null && it.bitwardenFolderId == null && it.mdbxDatabaseId == null }
        .sortedBy { it.sortOrder }
    if (expanded) Popup(popupPositionProvider = FilterMenuPosition, onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
            Column(Modifier.width(width).heightIn(max = 660.dp).testTag("vault-filter-menu")) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    listOf("databases", "folders", "quick").forEach { section ->
                        Row(Modifier.fillMaxWidth().clickable {
                            collapsed = if (section in collapsed) collapsed - section else collapsed + section
                        }.padding(vertical = 12.dp).testTag("vault-filter-section-$section"), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(when (section) {
                                "databases" -> Res.string.category_selection_menu_databases
                                "folders" -> Res.string.category_selection_menu_folders
                                else -> Res.string.category_selection_menu_quick_filters
                            }), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Icon(if (section in collapsed) MonicaIcons.Action.expandMore else MonicaIcons.Action.expandLess,
                                stringResource(if (section in collapsed) Res.string.expand else Res.string.collapse), Modifier.size(20.dp))
                        }
                        if (section !in collapsed || edit) when (section) {
                            "databases" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VaultFilterChip(state, state.unifiedVaultSource == null, stringResource(Res.string.filter_all),
                                    MonicaIcons.Action.folder, "vault-source-all") { state.unifiedVaultSource = null }
                                VaultFilterChip(state, state.unifiedVaultSource == "local", stringResource(Res.string.category_selection_menu_local_database),
                                    MonicaIcons.Action.folder, "vault-source-local") { state.unifiedVaultSource = "local" }
                                state.providers.sourceTiles().forEach { tile ->
                                    VaultFilterChip(state, state.unifiedVaultSource == tile.key, tile.name,
                                        if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords, "vault-source-${tile.key}") {
                                        if (!state.providers.busy) {
                                            state.unifiedVaultSource = tile.key
                                            if (!tile.open) { onDismiss(); state.providers.openSourceTile(tile) }
                                        }
                                    }
                                }
                            }
                            "folders" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VaultFilterChip(state, prefs.categoryId == null, stringResource(Res.string.kmp_ui_all_categories),
                                    MonicaIcons.Action.folder, "vault-category-all") {
                                    state.updateVaultV2Preferences(prefs.copy(categoryId = null, uncategorizedOnly = false))
                                }
                                categories.forEach { category ->
                                    VaultFilterChip(state, prefs.categoryId == category.id, category.name,
                                        if (edit) MonicaIcons.Action.edit else MonicaIcons.Action.folder, "vault-category-${category.id}") {
                                        if (edit) categoryEdit = CategoryEdit(category, state.categoryRecords)
                                        else {
                                            state.unifiedVaultSource = "local"
                                            state.updateVaultV2Preferences(prefs.copy(categoryId = if (prefs.categoryId == category.id) null else category.id, uncategorizedOnly = false))
                                        }
                                    }
                                }
                            }
                            else -> {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    VaultQuickFilter(state, "FAVORITE", "vault-menu-quick-")
                                    VaultQuickFilter(state, "UNCATEGORIZED", "vault-menu-quick-")
                                }
                                Text(stringResource(Res.string.common_account_template_type), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                Column(Modifier.padding(horizontal = 16.dp)) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ categoryEdit = CategoryEdit(null, state.categoryRecords) }, Modifier.weight(1f).testTag("vault-new-category")) {
                            Text(stringResource(Res.string.new_category))
                        }
                        FilledTonalButton({ edit = !edit }, Modifier.weight(1f).testTag("vault-edit-categories")) {
                            Text(stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.edit))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ clearVaultFilters(state) }, Modifier.testTag("vault-clear-filters")) { Text(stringResource(Res.string.local_clear_filters)) }
                        TextButton(onDismiss, Modifier.testTag("vault-filter-done")) { Text(stringResource(Res.string.autofill_blacklist_dialog_done)) }
                    }
                }
            }
        }
    }
    if (expanded) categoryEdit?.let { CategoryEditDialog(state, it) { categoryEdit = null } }
    LaunchedEffect(expanded) { if (!expanded) { edit = false; categoryEdit = null } }
}
