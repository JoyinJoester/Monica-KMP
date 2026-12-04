package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import com.monicapass.kmp.ui.components.FilterMenuPanel
import com.monicapass.kmp.ui.components.FilterMenuList
import com.monicapass.kmp.ui.components.DesktopFilterTools
import com.monicapass.kmp.ui.components.filterSectionLabel
import com.monicapass.kmp.ui.components.filterTextMatches
import com.monicapass.kmp.ui.components.requestOpenProviderManager
import com.monicapass.kmp.ui.components.requestOpenProviderSource
import androidx.compose.ui.semantics.Role
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.FilterSectionHeader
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
internal fun PasswordFilterMenu(state: VaultAppState, index: NativePasswordIndex, expanded: Boolean, width: androidx.compose.ui.unit.Dp, onDismiss: () -> Unit) {
    var edit by rememberSaveable { mutableStateOf(false) }
    var nativeDialog by remember { mutableStateOf<NativeFolderEdit?>(null) }
    var categoryDialog by remember { mutableStateOf<CategoryEdit?>(null) }
    val preferences = state.uiCustomizationPreferences
    val order = preferences.passwordFilterModuleOrder
    val quickOrder = (preferences.passwordFilterQuickOrder + preferences.passwordListQuickFilterItems + PasswordFilterOptions.QUICK_FILTERS)
        .filter { it in PasswordFilterOptions.QUICK_FILTERS }.distinct()
    val local = state.categoryRecords.filter { it.bitwardenVaultId == null && it.mdbxDatabaseId == null && it.bitwardenFolderId == null }
        .sortedWith(compareBy<VaultCategory> { it.sortOrder }.thenBy { it.name })
    if (expanded) FilterMenuPanel(width, "password_filter_menu", order, edit, "filter_section_", "filter_close", onDismiss) { tab, query ->
        FilterMenuList(spacing = 4.dp) {
            order.forEachIndexed { moduleIndex, module ->
                if (tab != null && tab != module) return@forEachIndexed
                val title = stringResource(filterSectionLabel(module))
                val collapsed = module in preferences.passwordFilterCollapsedModules
                if (tab == null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FilterSectionHeader(title, collapsed, Modifier.weight(1f).testTag("filter_section_$module")) {
                        state.updateUiCustomizationPreferences(preferences.copy(passwordFilterCollapsedModules =
                            if (collapsed) preferences.passwordFilterCollapsedModules - module else preferences.passwordFilterCollapsedModules + module))
                    }
                    if (edit) OrderActions(moduleIndex, order.size, "module_$module") { delta ->
                        state.updateUiCustomizationPreferences(preferences.copy(passwordFilterModuleOrder = order.moved(moduleIndex, delta)))
                    }
                }
                if (tab != null || !collapsed || edit) when (module) {
                    "databases" -> {
                        val allLabel = stringResource(Res.string.filter_all)
                        val localLabel = stringResource(Res.string.category_selection_menu_local_database)
                        val sources = state.providers.sourceTiles().filter { filterTextMatches(it.name, query) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (filterTextMatches(allLabel, query)) ExpressiveFilterChip(selectionRole = Role.RadioButton, animated = !state.reduceAnimations, selected = state.selectedPasswordSourceKey == null && state.selectedPasswordSource == PasswordSourceFilter.ALL,
                                onClick = { state.selectPasswordDatabase(null) }, label = { Text(stringResource(Res.string.filter_all)) },
                                modifier = Modifier.testTag("filter_source_all"))
                            if (filterTextMatches(localLabel, query)) ExpressiveFilterChip(selectionRole = Role.RadioButton, animated = !state.reduceAnimations, selected = state.selectedPasswordSourceKey == "local", onClick = { state.selectPasswordDatabase("local", PasswordSourceFilter.LOCAL) },
                                label = { Text(stringResource(Res.string.category_selection_menu_local_database)) }, modifier = Modifier.testTag("filter_source_local"))
                            sources.forEach { tile ->
                                ExpressiveFilterChip(selectionRole = Role.RadioButton, animated = !state.reduceAnimations, selected = state.selectedPasswordSourceKey == tile.key, enabled = !state.providers.busy,
                                    onClick = {
                                        val kind = PasswordSourceFilter.valueOf(tile.kind.name)
                                        if (tile.open) state.selectPasswordDatabase(tile.key, kind)
                                        else {
                                            onDismiss()
                                            requestOpenProviderSource(state, tile) { state.selectPasswordDatabase(tile.key, kind) }
                                        }
                                    }, label = { Text(tile.name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) },
                                    leadingIcon = { Icon(if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords, null, Modifier.size(FilterChipDefaults.IconSize)) },
                                    modifier = Modifier.testTag("filter_source_${tile.key}"))
                            }
                        }
                        if (sources.isEmpty() && !filterTextMatches(allLabel, query) && !filterTextMatches(localLabel, query))
                            Text(stringResource(Res.string.no_results), Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall)
                        if (!edit && state.providers.sourceTiles().isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.providers.sourceTiles().firstOrNull { it.key == state.selectedPasswordSourceKey && it.open }?.let { tile ->
                                    TextButton(onClick = { onDismiss(); requestOpenProviderSource(state, tile) },
                                        modifier = Modifier.testTag("filter_source_open_manager")) {
                                        Text("${stringResource(Res.string.providers_open)} · ${tile.name}")
                                    }
                                }
                                if (state.providers.available) TextButton(onClick = { onDismiss(); requestOpenProviderManager(state) },
                                    modifier = Modifier.testTag("filter_source_manage_all")) {
                                    Text(stringResource(Res.string.providers_title))
                                }
                            }
                        }
                        if (edit) state.providers.sourceTiles().let { tiles -> tiles.forEachIndexed { i, tile ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tile.name, Modifier.weight(1f), maxLines = 2)
                                OrderActions(i, tiles.size, "source_$i") { delta ->
                                    state.providers.reorderSourceTiles(tiles.map { it.key }, tile.key, tiles[i + delta].key)
                                }
                            }
                        } }
                    }
                    "folders" -> {
                        val allLabel = stringResource(Res.string.kmp_ui_all_categories)
                        val visibleLocal = local.filter { filterTextMatches(it.name, query) }.takeIf {
                            state.selectedPasswordSourceKey in setOf(null, "local") && state.selectedPasswordSource in setOf(PasswordSourceFilter.ALL, PasswordSourceFilter.LOCAL)
                        }.orEmpty()
                        val visibleNative = index.folders.filter {
                            (state.selectedPasswordSourceKey == null || it.source.sourceKey == state.selectedPasswordSourceKey) &&
                                filterTextMatches("${it.source.name} ${it.path}", query)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (filterTextMatches(allLabel, query)) ExpressiveFilterChip(selectionRole = Role.RadioButton, animated = !state.reduceAnimations, selected = state.passwordFolderFilter == null && state.selectedCategory == null,
                                onClick = { state.selectPasswordFolder(null) }, label = { Text(stringResource(Res.string.kmp_ui_all_categories)) })
                            if (state.selectedPasswordSourceKey in setOf(null, "local") && state.selectedPasswordSource in setOf(PasswordSourceFilter.ALL, PasswordSourceFilter.LOCAL)) {
                                visibleLocal.forEach { category ->
                                    ExpressiveFilterChip(selectionRole = Role.RadioButton, animated = !state.reduceAnimations, selected = state.passwordFolderFilter?.let { it.sourceKey == "local" && it.id == category.id } == true,
                                        onClick = { if (edit) categoryDialog = CategoryEdit(category, state.categoryRecords) else state.selectPasswordFolder(
                                            PasswordFolderFilter("local", category.id, category.name, local.filter { it.id == category.id || it.name.startsWith(category.name + "/") }.mapTo(hashSetOf()) { it.id })) },
                                        label = { Text(category.name, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = { Icon(if (edit) MonicaIcons.Action.edit else MonicaIcons.Action.folder, null, Modifier.size(FilterChipDefaults.IconSize)) },
                                        modifier = Modifier.testTag("filter_category_${category.id}"))
                                }
                            }
                            visibleNative.forEach { item ->
                                ExpressiveFilterChip(selectionRole = Role.RadioButton, animated = !state.reduceAnimations, selected = state.passwordFolderFilter?.let { it.sourceKey == item.source.sourceKey && it.id == item.folder.id } == true,
                                    onClick = { if (item.source.current()) {
                                        if (edit) nativeDialog = NativeFolderEdit(item.source, item, index.folders, null)
                                        else state.selectPasswordFolder(PasswordFolderFilter(item.source.sourceKey, item.folder.id, item.path, item.descendants))
                                    } },
                                    label = { Text(if (state.selectedPasswordSourceKey == null) "${item.source.name} · ${item.path}" else item.path, maxLines = 3) },
                                    leadingIcon = { Icon(if (edit) MonicaIcons.Action.edit else MonicaIcons.Action.folder, null, Modifier.size(FilterChipDefaults.IconSize)) },
                                    modifier = Modifier.testTag("filter_native_folder_${item.folder.id}"))
                            }
                        }
                        if (visibleLocal.isEmpty() && visibleNative.isEmpty() && !filterTextMatches(allLabel, query))
                            Text(stringResource(Res.string.no_results), Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall)
                        if (index.loading) Text(stringResource(Res.string.loading), style = MaterialTheme.typography.bodySmall)
                        if (index.hasFailureFor(state)) Text(stringResource(Res.string.kmp_filter_source_changed), style = MaterialTheme.typography.bodySmall)
                        state.providers.sourceTiles().firstOrNull { it.key == state.selectedPasswordSourceKey }?.let { tile ->
                            TextButton(onClick = { onDismiss(); requestOpenProviderSource(state, tile) }) { Text(stringResource(Res.string.folder_management_title)) }
                        }
                    }
                    else -> {
                        if (edit) quickOrder.forEachIndexed { i, id ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(passwordFilterLabel(id)), Modifier.weight(1f))
                                OrderActions(i, quickOrder.size, "quick_$id") { delta -> state.updateUiCustomizationPreferences(
                                    preferences.copy(passwordFilterQuickOrder = quickOrder.moved(i, delta))) }
                            }
                        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            quickOrder.forEach { PasswordQuickFilterChip(state, it) }
                        }
                        Text(stringResource(Res.string.login_type_label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PasswordFilterOptions.TYPES.forEach { type -> ExpressiveFilterChip(animated = !state.reduceAnimations, selected = type in state.passwordCredentialTypes,
                                onClick = { state.passwordCredentialTypes = if (type in state.passwordCredentialTypes) state.passwordCredentialTypes - type else state.passwordCredentialTypes + type },
                                label = { Text(stringResource(passwordTypeLabel(type))) }, modifier = Modifier.testTag("filter_type_$type")) }
                        }
                    }
                }
            }
        }
        val newFolder: () -> Unit = {
                    val target = state.passwordFolderFilter?.sourceKey ?: state.selectedPasswordSourceKey
                    val source = state.providers.sourceTiles().firstOrNull { it.key == target }
                    val native = index.sources.firstOrNull { it.sourceKey == target }
                    if (native != null) nativeDialog = NativeFolderEdit(native, null, index.folders,
                        state.passwordFolderFilter?.takeIf { it.sourceKey == native.sourceKey }?.id)
                    else if (source != null) { onDismiss(); requestOpenProviderSource(state, source) }
                    else categoryDialog = CategoryEdit(null, state.categoryRecords)
        }
        if (isDesktopUi) DesktopFilterTools(edit, "filter_new_category", "filter_edit", "filter_clear",
            newFolder, { edit = !edit }, state::clearFilters, onDismiss)
        else Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = newFolder, modifier = Modifier.weight(1f).fillMaxHeight().testTag("filter_new_category"), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(stringResource(Res.string.providers_new_folder))
                }
                FilledTonalButton(onClick = { edit = !edit }, modifier = Modifier.weight(1f).fillMaxHeight().testTag("filter_edit"), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.ux_edit_layout))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = state::clearFilters, modifier = Modifier.testTag("filter_clear")) { Text(stringResource(Res.string.local_clear_filters)) }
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
    ExpressiveFilterChip(animated = !state.reduceAnimations, selected = id in state.passwordFilterOptions.quick, onClick = { state.togglePasswordFilter(id) },
        label = { Text(stringResource(passwordFilterLabel(id)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(when (id) {
            UiCustomizationPreferences.QUICK_FILTER_FAVORITE -> if (state.favoriteOnly) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder
            UiCustomizationPreferences.QUICK_FILTER_TWO_FA -> MonicaIcons.Field.security
            UiCustomizationPreferences.QUICK_FILTER_NOTES, UiCustomizationPreferences.QUICK_FILTER_NOTE -> MonicaIcons.Field.notes
            UiCustomizationPreferences.QUICK_FILTER_PASSKEY, UiCustomizationPreferences.QUICK_FILTER_LOCAL_ONLY -> MonicaIcons.Field.key
            UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS -> MonicaIcons.Action.image
            UiCustomizationPreferences.QUICK_FILTER_NEVER_STACK -> MonicaIcons.Action.linkOff
            UiCustomizationPreferences.QUICK_FILTER_MANUAL_STACK_ONLY -> MonicaIcons.Action.link
            else -> MonicaIcons.Action.folder
        }, null, Modifier.size(FilterChipDefaults.IconSize)) }, modifier = Modifier.testTag("$tagPrefix$id"))
}

internal fun <T> List<T>.moved(index: Int, delta: Int): List<T> = toMutableList().also { it.add(index + delta, it.removeAt(index)) }
@Composable internal fun OrderActions(index: Int, count: Int, tag: String, onMove: (Int) -> Unit) {
    IconButton(onClick = { onMove(-1) }, enabled = index > 0, modifier = Modifier.testTag("${tag}_up")) {
        Icon(MonicaIcons.Action.expandLess, stringResource(Res.string.move_up))
    }
    IconButton(onClick = { onMove(1) }, enabled = index < count - 1, modifier = Modifier.testTag("${tag}_down")) {
        Icon(MonicaIcons.Action.expandMore, stringResource(Res.string.move_down))
    }
}

internal class CategoryEdit(val category: VaultCategory?, val expected: List<VaultCategory>)
@Composable internal fun CategoryEditDialog(state: VaultAppState, request: CategoryEdit, onDismiss: () -> Unit) {
    var name by remember(request) { mutableStateOf(request.category?.name.orEmpty()) }
    var delete by remember(request) { mutableStateOf(false) }
    val path = name.trim().trim('/')
    val changed = state.categoryRecords != request.expected
    val valid = path.isNotBlank() && path.length <= 512 && path.split('/').all { it.isNotBlank() && it !in setOf(".", "..") } &&
        request.expected.none { it.id != request.category?.id && it.name.equals(path, true) } &&
        (request.category == null || path != request.category.name && !path.startsWith(request.category.name + "/"))
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(if (delete) Res.string.delete else if (request.category == null) Res.string.new_category else Res.string.rename_category)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (delete) Text(stringResource(Res.string.kmp_filter_delete_category)) else {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.category_name)) }, modifier = Modifier.testTag("filter_category_name"))
                Text(stringResource(Res.string.kmp_filter_category_path), style = MaterialTheme.typography.bodySmall)
                if (request.category != null) TextButton(onClick = { delete = true }, modifier = Modifier.testTag("filter_category_delete")) { Text(stringResource(Res.string.delete)) }
            }
            if (changed || state.operationError != null) Text(stringResource(Res.string.kmp_filter_source_changed))
        } }, confirmButton = { TextButton(enabled = !changed && (delete || valid), onClick = {
            if (request.category == null) state.createPasswordCategory(request.expected, path, onDismiss)
            else state.changePasswordCategory(request.expected, request.category.id, if (delete) null else path, onDismiss)
        }, modifier = Modifier.testTag("filter_category_save")) { Text(stringResource(if (delete) Res.string.delete else Res.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } })
}

/** Anchor to the toolbar, keeping the complete panel within a small window. */
internal object FilterMenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val below = anchorBounds.bottom
        val y = if (below + popupContentSize.height <= windowSize.height) below
            else (anchorBounds.top - popupContentSize.height).takeIf { it >= 0 }
                ?: (windowSize.height - popupContentSize.height) / 2
        return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}
