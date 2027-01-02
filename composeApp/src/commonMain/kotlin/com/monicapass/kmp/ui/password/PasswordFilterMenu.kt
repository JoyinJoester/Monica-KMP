package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.OptionsDisclosure
import com.monicapass.kmp.ui.components.FilterOptionGrid
import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import com.monicapass.kmp.domain.*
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
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun passwordFilterLabel(id: String) = when (id) {
    UiCustomizationPreferences.QUICK_FILTER_FAVORITE -> Res.string.password_list_quick_filter_favorite
    UiCustomizationPreferences.QUICK_FILTER_TWO_FA -> Res.string.password_list_quick_filter_2fa
    UiCustomizationPreferences.QUICK_FILTER_NOTES -> Res.string.password_list_quick_filter_notes
    UiCustomizationPreferences.QUICK_FILTER_UNCATEGORIZED -> Res.string.password_list_quick_filter_uncategorized
    UiCustomizationPreferences.QUICK_FILTER_LOCAL_ONLY -> Res.string.password_list_quick_filter_local_only
    UiCustomizationPreferences.QUICK_FILTER_MANUAL_STACK_ONLY -> Res.string.password_list_quick_filter_manual_stack_only
    UiCustomizationPreferences.QUICK_FILTER_NEVER_STACK -> Res.string.password_list_quick_filter_never_stack
    UiCustomizationPreferences.QUICK_FILTER_UNSTACKED -> Res.string.password_list_quick_filter_unstacked
    UiCustomizationPreferences.QUICK_FILTER_PASSKEY -> Res.string.nav_passkey
    UiCustomizationPreferences.QUICK_FILTER_NOTE -> Res.string.kmp_filter_bound_note
    else -> Res.string.attachment_section_title
}

internal fun passwordTypeLabel(id: String) = when (id) {
    VaultEntry.LOGIN_TYPE_SSO -> Res.string.login_type_sso
    VaultEntry.LOGIN_TYPE_WIFI -> Res.string.kmp_filter_wifi
    VaultEntry.LOGIN_TYPE_SSH_KEY -> Res.string.password_list_quick_filter_ssh_key
    VaultEntry.LOGIN_TYPE_BARCODE -> Res.string.password_list_quick_filter_barcode
    else -> Res.string.login_type_password
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PasswordFilterMenu(
    state: VaultAppState,
    index: NativePasswordIndex,
    expanded: Boolean,
    width: Dp,
    onDismiss: () -> Unit,
) {
    val desktop = isDesktopUi
    var edit by rememberSaveable { mutableStateOf(false) }
    var nativeDialog by remember { mutableStateOf<NativeFolderEdit?>(null) }
    var categoryDialog by remember { mutableStateOf<CategoryEdit?>(null) }
    val preferences = state.uiCustomizationPreferences
    val sidebar = hasDatabaseSidebar
    val order = preferences.passwordFilterModuleOrder.filterNot { sidebar && it == "databases" }
    fun moveModule(index: Int, delta: Int) {
        // Compact windows still use the database section. Preserve its saved position.
        val reordered = order.moved(index, delta).iterator()
        val modules = preferences.passwordFilterModuleOrder.map { if (it in order) reordered.next() else it }
        state.updateUiCustomizationPreferences(preferences.copy(passwordFilterModuleOrder = modules))
    }
    val quickOrder = (preferences.passwordFilterQuickOrder + preferences.passwordListQuickFilterItems + PasswordFilterOptions.QUICK_FILTERS)
        .filter { it in PasswordFilterOptions.QUICK_FILTERS }
        .distinct()
    val local = state.categoryRecords
        .filter { it.bitwardenVaultId == null && it.mdbxDatabaseId == null && it.bitwardenFolderId == null }
        .sortedWith(compareBy<VaultCategory> { it.sortOrder }.thenBy { it.name })
    val activeCount = state.selectedTags.size + state.passwordFilterOptions.quick.size + state.passwordCredentialTypes.size +
        listOf(
            !sidebar && (state.selectedPasswordSourceKey != null || state.selectedPasswordSource != PasswordSourceFilter.ALL),
            state.passwordFolderFilter != null || state.selectedCategory != null,
        ).count { it }
    val activeSections = buildSet {
        if (!sidebar && (state.selectedPasswordSourceKey != null || state.selectedPasswordSource != PasswordSourceFilter.ALL)) add("databases")
        if (state.passwordFolderFilter != null || state.selectedCategory != null) add("folders")
        if (state.selectedTags.isNotEmpty() || state.passwordFilterOptions.quick.isNotEmpty() || state.passwordCredentialTypes.isNotEmpty()) add("quick")
    }
    fun editNative(request: NativeFolderEdit) {
        val source = request.source
        val providers = state.providers
        if (!source.current()) return
        if (source.kind == com.monicapass.kmp.providers.ProviderSearchKind.MDBX || source.sourceKey == providers.activeSourceKey) {
            nativeDialog = request
            return
        }
        val tile = providers.sourceTiles().singleOrNull { it.key == source.sourceKey && it.open } ?: return
        providers.openSourceTile(tile, inMonica = true) {
            val active = providers.loginSources().singleOrNull { it.sourceKey == tile.key } ?: return@openSourceTile
            nativeDialog = NativeFolderEdit(active, request.folder, request.folders, request.parent)
        }
    }
    val newFolder: () -> Unit = {
        val target = state.passwordFolderFilter?.sourceKey ?: state.selectedPasswordSourceKey
        val source = state.providers.sourceTiles().firstOrNull { it.key == target }
        val native = index.sources.firstOrNull { it.sourceKey == target }
        if (native != null) {
            editNative(NativeFolderEdit(
                native,
                null,
                index.folders,
                state.passwordFolderFilter?.takeIf { it.sourceKey == native.sourceKey }?.id,
            ))
        } else if (source != null) {
            onDismiss()
            requestOpenProviderSource(state, source)
        } else {
            categoryDialog = CategoryEdit(null, state.categoryRecords)
        }
    }
    if (expanded) FilterMenuPanel(
        width = width,
        tag = "password_filter_menu",
        order = order,
        editing = edit,
        sectionPrefix = "filter_section_",
        closeTag = "filter_close",
        dismiss = onDismiss,
        activeCount = activeCount,
        activeSections = activeSections,
        headerActions = {
            FilterActionIconButton(
                icon = if (edit) MonicaIcons.Action.check else MonicaIcons.Action.edit,
                label = stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.ux_edit_layout),
                tag = "filter_edit",
                onClick = { edit = !edit },
                active = edit,
                size = 36.dp,
                tonal = edit,
            )
        },
        searchTrailing = { tab ->
            if (tab == "folders") {
                NewFolderAction("filter_new_category", newFolder)
            }
        },
        footer = if (desktop) {
            { DesktopFilterFooter("filter_clear", { state.clearFilters(keepDatabase = sidebar) }, onDismiss) }
        } else null,
    ) { tab, query ->
        FilterMenuList(spacing = if (desktop) 10.dp else 4.dp) {
            order.forEachIndexed { moduleIndex, module ->
                if (tab != null && tab != module) return@forEachIndexed
                val title = stringResource(filterSectionLabel(module))
                val collapsed = module in preferences.passwordFilterCollapsedModules
                val renderModuleContent: @Composable () -> Unit = {
                    when (module) {
                        "databases" -> {
                            val allLabel = stringResource(Res.string.filter_all)
                            val localLabel = stringResource(Res.string.category_selection_menu_local_database)
                            val sources = state.providers.sourceTiles().filter { filterTextMatches(it.name, query) }
                            val renderDatabases: @Composable () -> Unit = {
                                if (filterTextMatches(allLabel, query)) {
                                    ExpressiveFilterChip(
                                        selectionRole = Role.RadioButton,
                                        animated = !state.reduceAnimations,
                                        selected = state.selectedPasswordSourceKey == null && state.selectedPasswordSource == PasswordSourceFilter.ALL,
                                        onClick = { state.selectPasswordDatabase(null) },
                                        label = { Text(allLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = if (desktop) ({ Icon(MonicaIcons.Action.folder, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
                                        modifier = Modifier.testTag("filter_source_all"),
                                    )
                                }
                                if (filterTextMatches(localLabel, query)) {
                                    ExpressiveFilterChip(
                                        selectionRole = Role.RadioButton,
                                        animated = !state.reduceAnimations,
                                        selected = state.selectedPasswordSourceKey == "local",
                                        onClick = { state.selectPasswordDatabase("local", PasswordSourceFilter.LOCAL) },
                                        label = { Text(localLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = if (desktop) ({ Icon(MonicaIcons.Action.folder, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
                                        modifier = Modifier.testTag("filter_source_local"),
                                    )
                                }
                                sources.forEach { tile ->
                                    ExpressiveFilterChip(
                                        selectionRole = Role.RadioButton,
                                        animated = !state.reduceAnimations,
                                        selected = state.selectedPasswordSourceKey == tile.key,
                                        enabled = !state.providers.busy,
                                        onClick = {
                                            val kind = PasswordSourceFilter.valueOf(tile.kind.name)
                                            if (tile.open) state.selectPasswordDatabase(tile.key, kind)
                                            else {
                                                onDismiss()
                                                requestOpenProviderSource(state, tile) { state.selectPasswordDatabase(tile.key, kind) }
                                            }
                                        },
                                        label = {
                                            Text(
                                                tile.name,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = if (desktop) Modifier else Modifier.widthIn(max = 220.dp),
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords,
                                                null,
                                                Modifier.size(FilterChipDefaults.IconSize),
                                            )
                                        },
                                        trailingIcon = if (desktop && !tile.open) ({ FilterUnlockBadge() }) else null,
                                        modifier = Modifier.testTag("filter_source_${tile.key}"),
                                    )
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
                                        modifier = Modifier.testTag("filter_source_manage_all"),
                                    ) {
                                        Text(stringResource(Res.string.providers_title))
                                    }
                                }
                            }
                            if (edit) state.providers.sourceTiles().let { tiles ->
                                tiles.forEachIndexed { i, tile ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(tile.name, Modifier.weight(1f), maxLines = 2)
                                        OrderActions(i, tiles.size, "source_$i") { delta ->
                                            state.providers.reorderSourceTiles(tiles.map { it.key }, tile.key, tiles[i + delta].key)
                                        }
                                    }
                                }
                            }
                        }

                        "folders" -> {
                            val allLabel = stringResource(Res.string.kmp_ui_all_categories)
                            val visibleLocal = local.filter { filterTextMatches(it.name, query) }.takeIf {
                                state.selectedPasswordSourceKey in setOf(null, "local") &&
                                    state.selectedPasswordSource in setOf(PasswordSourceFilter.ALL, PasswordSourceFilter.LOCAL)
                            }.orEmpty()
                            val visibleNative = index.folders.filter {
                                (state.selectedPasswordSourceKey == null || it.source.sourceKey == state.selectedPasswordSourceKey) &&
                                    filterTextMatches("${it.source.name} ${it.path}", query)
                            }
                            val renderFolders: @Composable () -> Unit = {
                                fun choose(category: VaultCategory) {
                                    if (edit) categoryDialog = CategoryEdit(category, state.categoryRecords)
                                    else state.selectPasswordFolder(PasswordFolderFilter(
                                        "local", category.id, category.name,
                                        local.filter { it.id == category.id || it.name.startsWith(category.name + "/") }
                                            .mapTo(hashSetOf()) { it.id },
                                    ))
                                }
                                val selected = state.passwordFolderFilter
                                val showAll = filterTextMatches(allLabel, query)
                                if (desktop && !edit) {
                                    CategoryFilterTree(
                                        matching = visibleLocal, searching = query.isNotBlank(),
                                        selectedId = selected?.takeIf { it.sourceKey == "local" }?.id,
                                        allSelected = selected == null && state.selectedCategory == null,
                                        allLabel = allLabel.takeIf { showAll }, allTag = "filter_category_all",
                                        tagPrefix = "filter_category_", onAll = { state.selectPasswordFolder(null) },
                                        onSelect = ::choose,
                                        onManage = { category, action -> categoryDialog = CategoryEdit(category, state.categoryRecords, action) },
                                    )
                                } else {
                                    if (showAll) ExpressiveFilterChip(
                                        selectionRole = Role.RadioButton,
                                        animated = !state.reduceAnimations,
                                        selected = selected == null && state.selectedCategory == null,
                                        onClick = { state.selectPasswordFolder(null) },
                                        label = { Text(allLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = if (desktop) ({ Icon(MonicaIcons.Action.folder, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
                                    )
                                    visibleLocal.forEach { category ->
                                        ExpressiveFilterChip(
                                            selectionRole = Role.RadioButton,
                                            animated = !state.reduceAnimations,
                                            selected = selected?.sourceKey == "local" && selected.id == category.id,
                                            onClick = { choose(category) },
                                            label = { Text(category.name, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                                            leadingIcon = { Icon(if (edit) MonicaIcons.Action.edit else MonicaIcons.Action.folder,
                                                null, Modifier.size(FilterChipDefaults.IconSize)) },
                                            modifier = Modifier.testTag("filter_category_${category.id}"),
                                        )
                                    }
                                }
                                visibleNative.forEach { item ->
                                    ExpressiveFilterChip(
                                        selectionRole = Role.RadioButton,
                                        animated = !state.reduceAnimations,
                                        selected = state.passwordFolderFilter?.let {
                                            it.sourceKey == item.source.sourceKey && it.id == item.folder.id
                                        } == true,
                                        onClick = {
                                            if (item.source.current()) {
                                                if (edit) editNative(NativeFolderEdit(item.source, item, index.folders, null))
                                                else state.selectPasswordFolder(
                                                    PasswordFolderFilter(item.source.sourceKey, item.folder.id, item.path, item.descendants),
                                                )
                                            }
                                        },
                                        label = {
                                            Text(
                                                if (state.selectedPasswordSourceKey == null) "${item.source.name} · ${item.path}" else item.path,
                                                maxLines = 3,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                if (edit) MonicaIcons.Action.edit else MonicaIcons.Action.folder,
                                                null,
                                                Modifier.size(FilterChipDefaults.IconSize),
                                            )
                                        },
                                        modifier = Modifier.testTag("filter_native_folder_${item.folder.id}"),
                                    )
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
                            if (visibleLocal.isEmpty() && visibleNative.isEmpty() && !filterTextMatches(allLabel, query)) {
                                FilterEmptyResults()
                            }
                            if (index.loading) Text(stringResource(Res.string.loading), style = MaterialTheme.typography.bodySmall)
                            if (index.hasFailureFor(state)) {
                                Text(stringResource(Res.string.kmp_filter_source_changed), style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        else -> {
                            if (edit) {
                                quickOrder.forEachIndexed { i, id ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(stringResource(passwordFilterLabel(id)), Modifier.weight(1f))
                                        OrderActions(i, quickOrder.size, "quick_$id") { delta ->
                                            state.updateUiCustomizationPreferences(
                                                preferences.copy(passwordFilterQuickOrder = quickOrder.moved(i, delta)),
                                            )
                                        }
                                    }
                                }
                            } else if (desktop) {
                                FilterGroupCard {
                                    FilterOptionGrid {
                                        quickOrder.forEach { PasswordQuickFilterChip(state, it) }
                                    }
                                }
                                val tags = remember(state.entries, state.selectedTags) {
                                    (state.entries.filter { !it.isArchived && !it.isDeleted }
                                        .flatMap { PasswordTags.read(it.customFields) } + state.selectedTags).distinct().sorted()
                                }
                                if (tags.isNotEmpty()) OptionsDisclosure(
                                    title = stringResource(Res.string.note_tags), icon = MonicaIcons.Action.list,
                                    summary = state.selectedTags.joinToString(", "), reduceAnimations = state.reduceAnimations,
                                ) {
                                    FilterOptionGrid {
                                        tags.forEach { tag ->
                                            val selected = tag in state.selectedTags
                                            ExpressiveFilterChip(selected = selected, onClick = {
                                                state.selectedTags = if (selected) state.selectedTags - tag else state.selectedTags + tag
                                            }, label = { Text(tag) })
                                        }
                                    }
                                }
                                OptionsDisclosure(
                                    title = stringResource(Res.string.login_type_label),
                                    icon = MonicaIcons.Field.key,
                                    modifier = Modifier.testTag("filter-login-types"),
                                    summary = state.passwordCredentialTypes.map { stringResource(passwordTypeLabel(it)) }.joinToString(" · "),
                                    reduceAnimations = state.reduceAnimations,
                                ) {
                                    FilterOptionGrid {
                                        PasswordFilterOptions.TYPES.forEach { type ->
                                            ExpressiveFilterChip(
                                                animated = !state.reduceAnimations,
                                                selected = type in state.passwordCredentialTypes,
                                                onClick = {
                                                    state.passwordCredentialTypes =
                                                        if (type in state.passwordCredentialTypes) state.passwordCredentialTypes - type
                                                        else state.passwordCredentialTypes + type
                                                },
                                                label = { Text(stringResource(passwordTypeLabel(type))) },
                                                modifier = Modifier.testTag("filter_type_$type"),
                                            )
                                        }
                                    }
                                }
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    quickOrder.forEach { PasswordQuickFilterChip(state, it) }
                                }
                                Text(
                                    stringResource(Res.string.login_type_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PasswordFilterOptions.TYPES.forEach { type ->
                                        ExpressiveFilterChip(
                                            animated = !state.reduceAnimations,
                                            selected = type in state.passwordCredentialTypes,
                                            onClick = {
                                                state.passwordCredentialTypes =
                                                    if (type in state.passwordCredentialTypes) state.passwordCredentialTypes - type
                                                    else state.passwordCredentialTypes + type
                                            },
                                            label = { Text(stringResource(passwordTypeLabel(type))) },
                                            modifier = Modifier.testTag("filter_type_$type"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (desktop && edit) {
                    FilterGroupCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            FilterSectionHeader(title, collapsed, Modifier.weight(1f).testTag("filter_section_$module")) {
                                state.updateUiCustomizationPreferences(
                                    preferences.copy(
                                        passwordFilterCollapsedModules =
                                            if (collapsed) preferences.passwordFilterCollapsedModules - module
                                            else preferences.passwordFilterCollapsedModules + module,
                                    ),
                                )
                            }
                            OrderActions(moduleIndex, order.size, "module_$module") { delta ->
                                moveModule(moduleIndex, delta)
                            }
                        }
                        renderModuleContent()
                    }
                } else {
                    if (tab == null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FilterSectionHeader(title, collapsed, Modifier.weight(1f).testTag("filter_section_$module")) {
                            state.updateUiCustomizationPreferences(
                                preferences.copy(
                                    passwordFilterCollapsedModules =
                                        if (collapsed) preferences.passwordFilterCollapsedModules - module
                                        else preferences.passwordFilterCollapsedModules + module,
                                ),
                            )
                        }
                        if (edit) OrderActions(moduleIndex, order.size, "module_$module") { delta ->
                            moveModule(moduleIndex, delta)
                        }
                    }
                    if (tab != null || !collapsed || edit) renderModuleContent()
                }
            }
        }
        if (!desktop) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = newFolder,
                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("filter_new_category"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(Res.string.providers_new_folder))
                }
                FilledTonalButton(
                    onClick = { edit = !edit },
                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("filter_edit"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.ux_edit_layout))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = state::clearFilters, modifier = Modifier.testTag("filter_clear")) {
                    Text(stringResource(Res.string.local_clear_filters))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
            }
        }
    }
    if (expanded) nativeDialog?.let { NativeFilterFolderEditor(state, it) { nativeDialog = null } }
    if (expanded) categoryDialog?.let { CategoryEditDialog(state, it) { categoryDialog = null } }
    LaunchedEffect(expanded) { if (!expanded) { categoryDialog = null; nativeDialog = null; edit = false } }
}

@Composable
internal fun PasswordQuickFilterChip(state: VaultAppState, id: String, tagPrefix: String = "filter_quick_") {
    ExpressiveFilterChip(
        animated = !state.reduceAnimations,
        selected = id in state.passwordFilterOptions.quick,
        onClick = { state.togglePasswordFilter(id) },
        label = { Text(stringResource(passwordFilterLabel(id)), maxLines = if (tagPrefix == "filter_quick_") 2 else 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            Icon(
                when (id) {
                    UiCustomizationPreferences.QUICK_FILTER_FAVORITE ->
                        if (state.favoriteOnly) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder
                    UiCustomizationPreferences.QUICK_FILTER_TWO_FA -> MonicaIcons.Field.security
                    UiCustomizationPreferences.QUICK_FILTER_NOTES, UiCustomizationPreferences.QUICK_FILTER_NOTE -> MonicaIcons.Field.notes
                    UiCustomizationPreferences.QUICK_FILTER_PASSKEY, UiCustomizationPreferences.QUICK_FILTER_LOCAL_ONLY -> MonicaIcons.Field.key
                    UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS -> MonicaIcons.Action.image
                    UiCustomizationPreferences.QUICK_FILTER_NEVER_STACK -> MonicaIcons.Action.linkOff
                    UiCustomizationPreferences.QUICK_FILTER_MANUAL_STACK_ONLY -> MonicaIcons.Action.link
                    else -> MonicaIcons.Action.folder
                },
                null,
                Modifier.size(FilterChipDefaults.IconSize),
            )
        },
        modifier = Modifier.testTag("$tagPrefix$id"),
    )
}

internal fun <T> List<T>.moved(index: Int, delta: Int): List<T> = toMutableList().also { it.add(index + delta, it.removeAt(index)) }

@Composable
internal fun OrderActions(index: Int, count: Int, tag: String, onMove: (Int) -> Unit) {
    IconButton(onClick = { onMove(-1) }, enabled = index > 0, modifier = Modifier.testTag("${tag}_up")) {
        Icon(MonicaIcons.Action.expandLess, stringResource(Res.string.move_up))
    }
    IconButton(onClick = { onMove(1) }, enabled = index < count - 1, modifier = Modifier.testTag("${tag}_down")) {
        Icon(MonicaIcons.Action.expandMore, stringResource(Res.string.move_down))
    }
}

internal enum class FolderAction { CREATE, RENAME, MOVE, DELETE }

internal class CategoryEdit(
    val category: VaultCategory?,
    val expected: List<VaultCategory>,
    val action: FolderAction = if (category == null) FolderAction.CREATE else FolderAction.RENAME,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CategoryEditDialog(state: VaultAppState, request: CategoryEdit, onDismiss: () -> Unit) {
    val create = request.action == FolderAction.CREATE
    val move = request.action == FolderAction.MOVE
    val original = request.category?.name.orEmpty()
    var name by remember(request) { mutableStateOf(if (create) "" else original) }
    var delete by remember(request) { mutableStateOf(request.action == FolderAction.DELETE) }
    val previousParent = original.substringBeforeLast('/', "")
    var parent by remember(request) { mutableStateOf(if (create) original else previousParent) }
    val path = when {
        move -> listOf(parent, original.substringAfterLast('/')).filter { it.isNotEmpty() }.joinToString("/")
        create && parent.isNotEmpty() -> parent + "/" + name.trim().trim('/')
        else -> name.trim().trim('/')
    }
    val changed = state.categoryRecords != request.expected
    val conflict = request.expected.any { (create || it.id != request.category?.id) && it.name.equals(path, true) }
    val valid = !conflict && path.isNotBlank() && path.length <= 512 && path.split('/').all { it.isNotBlank() && it !in setOf(".", "..") } &&
        (create || path != original && !path.startsWith(original + "/"))
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerLow,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MonicaMorphingMedallion(
                    icon = if (delete) MonicaIcons.Action.delete else MonicaIcons.Action.folder,
                    active = delete, idlePolygon = MaterialShapes.Cookie9Sided, activePolygon = MaterialShapes.Circle,
                    containerColor = if (delete) colors.errorContainer else colors.primaryContainer,
                    contentColor = if (delete) colors.onErrorContainer else colors.onPrimaryContainer,
                    reduceAnimations = state.reduceAnimations, rotationDegrees = 0f,
                )
                Text(stringResource(when {
                    delete -> Res.string.folder_delete
                    create && parent.isNotEmpty() -> Res.string.kmp_filter_new_subfolder
                    create -> Res.string.providers_new_folder
                    move -> Res.string.move_folder_title
                    else -> Res.string.rename_category
                }), style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (delete || move) Text(original, style = MaterialTheme.typography.titleMedium)
                if (delete) {
                    Text(stringResource(Res.string.kmp_filter_delete_category))
                } else if (move) {
                    val targets = remember(request) {
                        val folders = request.expected.filter {
                            it.bitwardenVaultId == null && it.bitwardenFolderId == null && it.mdbxDatabaseId == null &&
                                it.name != original && !it.name.startsWith(original + "/")
                        }.sortedBy { it.sortOrder }
                        // Imported paths may have an implicit parent. Keep it available for undoing a choice.
                        if (previousParent.isNotEmpty() && folders.none { it.name == previousParent }) {
                            folders + requireNotNull(request.category).copy(name = previousParent)
                        } else folders
                    }
                    FolderDestinationPicker(
                        folders = targets, rootLabel = stringResource(Res.string.move_folder_root_target),
                        selectedId = targets.firstOrNull { it.name == parent }?.id, rootSelected = parent.isEmpty(),
                    ) { parent = it?.name.orEmpty() }
                    Text(path, color = if (!valid && path != original) colors.error else colors.primary,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("filter_category_destination"))
                } else {
                    if (create && parent.isNotEmpty()) Text(stringResource(Res.string.category_parent_path_hint, parent))
                    ExpressiveFormField(
                        name, { name = it }, singleLine = true,
                        isError = name.isNotBlank() && !valid && (create || name != original),
                        label = { Text(stringResource(Res.string.folder_name_label)) },
                        modifier = Modifier.fillMaxWidth().testTag("filter_category_name"),
                    )
                    Text(stringResource(Res.string.kmp_filter_category_path), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (!create) {
                        TextButton(
                            onClick = { delete = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                            modifier = Modifier.testTag("filter_category_delete"),
                        ) { Text(stringResource(Res.string.delete)) }
                    }
                }
                if (!delete && conflict) Text(stringResource(Res.string.kmp_filter_path_taken), color = colors.error)
                if (changed || state.operationError != null) Text(stringResource(Res.string.kmp_filter_source_changed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(
                enabled = !changed && (delete || valid),
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = if (delete) ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ) else ButtonDefaults.buttonColors(),
                onClick = {
                    if (create) state.createPasswordCategory(request.expected, path, onDismiss)
                    else state.changePasswordCategory(request.expected, requireNotNull(request.category).id, if (delete) null else path, onDismiss)
                },
                modifier = Modifier.testTag("filter_category_save"),
            ) {
                Text(stringResource(when {
                    delete -> Res.string.delete
                    move -> Res.string.move
                    else -> Res.string.save
                }))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Anchor to the toolbar, keeping the complete panel within a small window. */
internal object FilterMenuPosition : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val below = anchorBounds.bottom
        val y = if (below + popupContentSize.height <= windowSize.height) below
        else (anchorBounds.top - popupContentSize.height).takeIf { it >= 0 }
            ?: (windowSize.height - popupContentSize.height) / 2
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}
