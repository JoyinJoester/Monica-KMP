package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.components.DesktopFilterFooter
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.FilterActionIconButton
import com.monicapass.kmp.ui.components.FilterEmptyResults
import com.monicapass.kmp.ui.components.FilterGroupCard
import com.monicapass.kmp.ui.components.FilterMenuList
import com.monicapass.kmp.ui.components.FilterMenuPanel
import com.monicapass.kmp.ui.components.FilterSectionHeader
import com.monicapass.kmp.ui.components.FilterUnlockBadge
import com.monicapass.kmp.ui.components.filterSectionLabel
import com.monicapass.kmp.ui.components.filterTextMatches
import com.monicapass.kmp.ui.components.requestOpenProviderManager
import com.monicapass.kmp.ui.components.requestOpenProviderSource
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.CategoryEdit
import com.monicapass.kmp.ui.password.CategoryEditDialog
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun clearVaultFilters(state: VaultAppState, keepDatabase: Boolean = false) {
    if (!keepDatabase) state.unifiedVaultSource = null
    state.updateVaultV2Preferences(
        state.vaultV2Preferences.copy(
            filter = "ALL",
            favoritesOnly = false,
            uncategorizedOnly = false,
            categoryId = null,
        ),
    )
}

@Composable
internal fun VaultFilterChip(
    state: VaultAppState,
    selected: Boolean,
    label: String,
    icon: ImageVector,
    tag: String,
    selectionRole: Role = Role.RadioButton,
    trailingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    ExpressiveFilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (isDesktopUi) 320.dp else 240.dp),
            )
        },
        animated = !state.reduceAnimations,
        selectionRole = selectionRole,
        leadingIcon = { Icon(icon, null, Modifier.size(FilterChipDefaults.IconSize)) },
        trailingIcon = trailingIcon,
        modifier = Modifier.testTag(tag),
    )
}

@Composable
internal fun VaultQuickFilter(state: VaultAppState, id: String, prefix: String = "vault-quick-") {
    val prefs = state.vaultV2Preferences
    val selected = when (id) {
        "FAVORITE" -> prefs.favoritesOnly
        "UNCATEGORIZED" -> prefs.uncategorizedOnly
        else -> prefs.filter == id
    }
    val label = stringResource(
        when (id) {
            "FAVORITE" -> Res.string.password_list_quick_filter_favorite
            "UNCATEGORIZED" -> Res.string.password_list_quick_filter_uncategorized
            else -> UnifiedVaultKind.valueOf(id).label()
        },
    )
    val icon = when (id) {
        "FAVORITE" -> if (selected) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder
        "UNCATEGORIZED" -> MonicaIcons.Action.folder
        else -> UnifiedVaultKind.valueOf(id).icon()
    }
    VaultFilterChip(
        state = state,
        selected = selected,
        label = label,
        icon = icon,
        tag = prefix + id,
        selectionRole = if (id in setOf("FAVORITE", "UNCATEGORIZED")) Role.Checkbox else Role.RadioButton,
    ) {
        state.updateVaultV2Preferences(
            when (id) {
                "FAVORITE" -> prefs.copy(favoritesOnly = !selected)
                "UNCATEGORIZED" -> prefs.copy(uncategorizedOnly = !selected, categoryId = null)
                else -> prefs.copy(filter = if (selected) "ALL" else id)
            },
        )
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
    val categories = state.categoryRecords
        .filter { it.bitwardenVaultId == null && it.bitwardenFolderId == null && it.mdbxDatabaseId == null }
        .sortedBy { it.sortOrder }
    val sidebar = hasDatabaseSidebar
    val sections = buildList {
        if (!sidebar) add("databases")
        if (!sidebar || state.unifiedVaultSource in listOf(null, "local")) add("folders")
        add("quick")
    }
    val activeCount = listOf(
        prefs.favoritesOnly,
        prefs.uncategorizedOnly,
        prefs.categoryId != null,
        prefs.filter != "ALL",
        !sidebar && state.unifiedVaultSource != null,
    ).count { it }
    val activeSections = buildSet {
        if (!sidebar && state.unifiedVaultSource != null) add("databases")
        if (prefs.categoryId != null) add("folders")
        if (prefs.favoritesOnly || prefs.uncategorizedOnly || prefs.filter != "ALL") add("quick")
    }
    if (expanded) FilterMenuPanel(
        width = width,
        tag = "vault-filter-menu",
        order = sections,
        editing = if (desktop) false else edit,
        sectionPrefix = "vault-filter-section-",
        closeTag = "vault-filter-done",
        dismiss = onDismiss,
        activeCount = activeCount,
        activeSections = activeSections,
        onSectionChanged = { if (it != "folders") edit = false },
        searchTrailing = { tab ->
            if (tab == "folders") {
                FilterActionIconButton(
                    icon = MonicaIcons.Action.add,
                    label = stringResource(Res.string.providers_new_folder),
                    tag = "vault-new-category",
                    onClick = { categoryEdit = CategoryEdit(null, state.categoryRecords) },
                )
                FilterActionIconButton(
                    icon = if (edit) MonicaIcons.Action.check else MonicaIcons.Action.edit,
                    label = stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.ux_edit_layout),
                    tag = "vault-edit-categories",
                    onClick = { edit = !edit },
                    active = edit,
                )
            }
        },
        footer = if (desktop) {
            { DesktopFilterFooter("vault-clear-filters", { clearVaultFilters(state, keepDatabase = sidebar) }, onDismiss) }
        } else null,
    ) { tab, query ->
        FilterMenuList(spacing = if (desktop) 10.dp else 6.dp) {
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
                        val renderDatabases: @Composable () -> Unit = {
                            if (filterTextMatches(allLabel, query)) {
                                VaultFilterChip(
                                    state,
                                    state.unifiedVaultSource == null,
                                    allLabel,
                                    MonicaIcons.Action.folder,
                                    "vault-source-all",
                                ) { state.unifiedVaultSource = null }
                            }
                            if (filterTextMatches(localLabel, query)) {
                                VaultFilterChip(
                                    state,
                                    state.unifiedVaultSource == "local",
                                    localLabel,
                                    MonicaIcons.Action.folder,
                                    "vault-source-local",
                                ) { state.unifiedVaultSource = "local" }
                            }
                            sources.forEach { tile ->
                                VaultFilterChip(
                                    state = state,
                                    selected = state.unifiedVaultSource == tile.key,
                                    label = tile.name,
                                    icon = if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords,
                                    tag = "vault-source-${tile.key}",
                                    trailingIcon = if (desktop && !tile.open) ({ FilterUnlockBadge() }) else null,
                                ) {
                                    if (!state.providers.busy) {
                                        if (tile.open) {
                                            state.unifiedVaultSource = tile.key
                                            if (prefs.categoryId != null) {
                                                state.updateVaultV2Preferences(prefs.copy(categoryId = null))
                                            }
                                        } else {
                                            onDismiss()
                                            requestOpenProviderSource(state, tile) {
                                                state.unifiedVaultSource = tile.key
                                                if (prefs.categoryId != null) {
                                                    state.updateVaultV2Preferences(prefs.copy(categoryId = null))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (desktop) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                renderDatabases()
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) { renderDatabases() }
                        }
                        if (sources.isEmpty() && !filterTextMatches(allLabel, query) && !filterTextMatches(localLabel, query)) {
                            FilterEmptyResults()
                        }
                        if (!edit && state.providers.sourceTiles().isNotEmpty() && state.providers.available) {
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                                TextButton(
                                    onClick = { onDismiss(); requestOpenProviderManager(state) },
                                    modifier = Modifier.testTag("vault-source-manage-all"),
                                ) {
                                    Text(stringResource(Res.string.providers_title))
                                }
                            }
                        }
                    }

                    "folders" -> {
                        val allLabel = stringResource(Res.string.kmp_ui_all_categories)
                        val matching = categories.filter { filterTextMatches(it.name, query) }
                        val renderFolders: @Composable () -> Unit = {
                            if (filterTextMatches(allLabel, query)) {
                                VaultFilterChip(
                                    state,
                                    prefs.categoryId == null,
                                    allLabel,
                                    MonicaIcons.Action.folder,
                                    "vault-category-all",
                                ) {
                                    state.updateVaultV2Preferences(prefs.copy(categoryId = null, uncategorizedOnly = false))
                                }
                            }
                            matching.forEach { category ->
                                VaultFilterChip(
                                    state = state,
                                    selected = prefs.categoryId == category.id,
                                    label = category.name,
                                    icon = if (edit) MonicaIcons.Action.edit else MonicaIcons.Action.folder,
                                    tag = "vault-category-${category.id}",
                                ) {
                                    if (edit) categoryEdit = CategoryEdit(category, state.categoryRecords)
                                    else {
                                        if (!sidebar) state.unifiedVaultSource = "local"
                                        state.updateVaultV2Preferences(
                                            prefs.copy(
                                                categoryId = if (!desktop && prefs.categoryId == category.id) null else category.id,
                                                uncategorizedOnly = false,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                        if (desktop) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                renderFolders()
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) { renderFolders() }
                        }
                        if (matching.isEmpty() && !filterTextMatches(allLabel, query)) {
                            FilterEmptyResults()
                        }
                    }

                    else -> {
                        if (desktop) {
                            FilterGroupCard {
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    VaultQuickFilter(state, "FAVORITE", "vault-menu-quick-")
                                    VaultQuickFilter(state, "UNCATEGORIZED", "vault-menu-quick-")
                                }
                            }
                            FilterGroupCard(stringResource(Res.string.common_account_template_type)) {
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    UnifiedVaultKind.entries.forEach { kind ->
                                        VaultFilterChip(
                                            state,
                                            prefs.filter == kind.name,
                                            stringResource(kind.label()),
                                            kind.icon(),
                                            "vault-kind-${kind.name}",
                                        ) {
                                            state.updateVaultV2Preferences(prefs.copy(filter = kind.name))
                                        }
                                    }
                                }
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                VaultQuickFilter(state, "FAVORITE", "vault-menu-quick-")
                                VaultQuickFilter(state, "UNCATEGORIZED", "vault-menu-quick-")
                            }
                            Text(
                                stringResource(Res.string.common_account_template_type),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                UnifiedVaultKind.entries.forEach { kind ->
                                    VaultFilterChip(
                                        state,
                                        prefs.filter == kind.name,
                                        stringResource(kind.label()),
                                        kind.icon(),
                                        "vault-kind-${kind.name}",
                                    ) {
                                        state.updateVaultV2Preferences(prefs.copy(filter = kind.name))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!desktop) Column(Modifier.padding(horizontal = 16.dp)) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    { categoryEdit = CategoryEdit(null, state.categoryRecords) },
                    Modifier.weight(1f).fillMaxHeight().testTag("vault-new-category"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(Res.string.providers_new_folder))
                }
                FilledTonalButton(
                    { edit = !edit },
                    Modifier.weight(1f).fillMaxHeight().testTag("vault-edit-categories"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.ux_edit_layout))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ clearVaultFilters(state, keepDatabase = sidebar) }, Modifier.testTag("vault-clear-filters")) {
                    Text(stringResource(Res.string.local_clear_filters))
                }
                TextButton(onDismiss, Modifier.testTag("vault-filter-done")) {
                    Text(stringResource(Res.string.close))
                }
            }
        }
    }
    if (expanded) categoryEdit?.let { CategoryEditDialog(state, it) { categoryEdit = null } }
    LaunchedEffect(expanded) { if (!expanded) { edit = false; categoryEdit = null } }
}
