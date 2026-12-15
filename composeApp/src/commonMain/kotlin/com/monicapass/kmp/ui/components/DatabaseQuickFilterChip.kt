package com.monicapass.kmp.ui.components

import com.monicapass.kmp.ui.desktop.hasDatabaseSidebar
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.desktopHorizontalWheel
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Open the database from the current page after resolving any unsaved edits. */
internal fun requestOpenProviderSource(
    state: VaultAppState,
    tile: ProviderWorkspaceState.SourceTile,
    inMonica: Boolean = isDesktopUi,
    onOpened: () -> Unit = {},
) {
    val destination = state.currentDestination
    val session = state.desktopSessionVersion
    if (state.editorSaveBusy || state.providers.busy) return
    state.desktopWorkspace.requestLeave {
        if (state.isUnlocked && state.desktopSessionVersion == session && !state.editorSaveBusy && !state.providers.busy) {
            state.isAddDialogOpen = false
            state.closeSecondaryEditor()
            state.closeNativeRecord()
            state.desktopWorkspace.resetEditors()
            if (!inMonica) onOpened()
            state.providers.openSourceTile(tile, inMonica) {
                if (inMonica && state.isUnlocked && state.desktopSessionVersion == session && state.currentDestination == destination) onOpened()
            }
        }
    }
}

internal fun requestOpenProviderManager(state: VaultAppState) {
    val session = state.desktopSessionVersion
    if (state.editorSaveBusy || state.providers.busy || !state.providers.available) return
    state.desktopWorkspace.requestLeave {
        if (state.isUnlocked && state.desktopSessionVersion == session && !state.editorSaveBusy && !state.providers.busy) {
            state.isAddDialogOpen = false
            state.closeSecondaryEditor()
            state.closeNativeRecord()
            state.desktopWorkspace.resetEditors()
            state.openSettingsPage("CONNECTIONS")
        }
    }
}

/** Compact quick-filter database selector reusing ExpressiveFilterChip and MonicaDropdownMenu. */
@Composable
internal fun DatabaseQuickFilterChip(
    state: VaultAppState,
    selectedSourceKey: String?,
    chipTag: String,
    menuTagPrefix: String,
    onSelectAll: () -> Unit,
    onSelectLocal: () -> Unit,
    onSelectTile: (ProviderWorkspaceState.SourceTile) -> Unit,
    isAllSelected: Boolean = selectedSourceKey == null,
    fallbackLabel: String? = null,
    onOpenProviderManager: () -> Unit = { requestOpenProviderManager(state) },
) {
    val tiles = state.providers.sourceTiles()
    val selectedTile = tiles.firstOrNull { it.key == selectedSourceKey }
    var expanded by remember { mutableStateOf(false) }
    val activeLabel = when {
        selectedSourceKey == "local" -> stringResource(Res.string.category_selection_menu_local_database)
        selectedTile != null -> selectedTile.name
        !isAllSelected && fallbackLabel != null -> fallbackLabel
        else -> stringResource(Res.string.password_picker_all_databases)
    }
    Box {
        ExpressiveFilterChip(
            selected = !isAllSelected,
            onClick = { expanded = true },
            enabled = !state.providers.busy,
            animated = !state.reduceAnimations,
            leadingIcon = {
                Icon(
                    if (selectedTile != null && !selectedTile.open) MonicaIcons.Navigation.passwords else MonicaIcons.Action.folder,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            },
            label = {
                Text(
                    activeLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 180.dp),
                )
            },
            trailingIcon = {
                Icon(
                    MonicaIcons.Action.expandMore,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            },
            modifier = Modifier.testTag(chipTag),
        )
        MonicaDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE,
        ) {
            DatabaseDropdownMenuItems(
                state = state,
                selectedSourceKey = selectedSourceKey,
                isAllSelected = isAllSelected,
                menuTagPrefix = menuTagPrefix,
                onDismiss = { expanded = false },
                onSelectAll = onSelectAll,
                onSelectLocal = onSelectLocal,
                onSelectTile = onSelectTile,
                onOpenProviderManager = onOpenProviderManager,
            )
        }
    }
}

/** The inline sidebar and the compact picker share the same draft and session checks. */
@Composable
internal fun databaseSelectionHandler(state: VaultAppState, onDismiss: () -> Unit): (() -> Unit) -> Unit {
    val session = state.desktopSessionVersion
    val destination = state.currentDestination
    return fun(action: () -> Unit) {
        onDismiss()
        fun ready() = state.isUnlocked && state.desktopSessionVersion == session && state.currentDestination == destination &&
            !state.editorSaveBusy && !state.providers.busy && !state.providers.mdbx.busy && !state.settingsConnectionsBusy
        if (!ready()) return
        state.desktopWorkspace.requestLeave {
            if (!ready()) return@requestLeave
            state.closeNativeRecord()
            action()
        }
    }
}

@Composable
internal fun ColumnScope.DatabaseDropdownMenuItems(
    state: VaultAppState,
    selectedSourceKey: String?,
    isAllSelected: Boolean,
    menuTagPrefix: String,
    onDismiss: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectLocal: () -> Unit,
    onSelectTile: (ProviderWorkspaceState.SourceTile) -> Unit,
    query: String = "",
    onOpenProviderManager: () -> Unit = { requestOpenProviderManager(state) },
) {
    val tiles = state.providers.sourceTiles()
    val select = databaseSelectionHandler(state, onDismiss)
    val allLabel = stringResource(Res.string.password_picker_all_databases)
    val localLabel = stringResource(Res.string.category_selection_menu_local_database)
    val matching = tiles.filter { filterTextMatches(it.name, query) }
    val showAll = filterTextMatches(allLabel, query)
    val showLocal = filterTextMatches(localLabel, query)
    if (!showAll && !showLocal && matching.isEmpty()) FilterEmptyResults()
    if (showAll) MonicaDropdownMenuItem(
        text = { Text(allLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        onClick = { select(onSelectAll) },
        leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
        selected = isAllSelected,
        modifier = Modifier.testTag("$menuTagPrefix-all"),
    )
    if (showLocal) MonicaDropdownMenuItem(
        text = { Text(localLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        onClick = { select(onSelectLocal) },
        leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
        selected = selectedSourceKey == "local",
        modifier = Modifier.testTag("$menuTagPrefix-local"),
    )
    matching.forEach { tile ->
        val tileSelected = selectedSourceKey == tile.key
        MonicaDropdownMenuItem(
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        tile.name,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!tile.open) {
                        Text(
                            stringResource(Res.string.unlock),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
            },
            onClick = { select { onSelectTile(tile) } },
            enabled = !state.providers.busy,
            leadingIcon = {
                Icon(
                    if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords,
                    contentDescription = null,
                )
            },
            selected = tileSelected,
            modifier = Modifier.testTag("$menuTagPrefix-${tile.key}"),
        )
    }
    if (state.providers.available) {
        HorizontalDivider()
        MonicaDropdownMenuItem(
            text = { Text(stringResource(Res.string.providers_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            onClick = { onDismiss(); onOpenProviderManager() },
            enabled = !state.providers.busy,
            leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
            modifier = Modifier.testTag("$menuTagPrefix-manage"),
        )
    }
}

/** Desktop quick-filter bar for secondary vault pages when connected external databases exist. */
@Composable
internal fun SecondaryQuickFilterBar(
    state: VaultAppState,
    destination: VaultDestination,
    sourceKey: String?,
    barTag: String,
    chipTag: String,
    menuTagPrefix: String,
    onSelectExternalSource: () -> Unit = {},
    extraFilters: (@Composable RowScope.() -> Unit)? = null,
) {
    val sidebar = hasDatabaseSidebar
    if (sidebar && (extraFilters == null || (sourceKey != null && sourceKey != "local"))) return
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(barTag)
            .desktopHorizontalWheel(scroll)
            .horizontalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!sidebar) DatabaseQuickFilterChip(
            state = state,
            selectedSourceKey = sourceKey,
            chipTag = chipTag,
            menuTagPrefix = menuTagPrefix,
            onSelectAll = { state.selectSecondarySource(destination, null) },
            onSelectLocal = { state.selectSecondarySource(destination, "local") },
            onSelectTile = { tile ->
                if (tile.open) {
                    onSelectExternalSource()
                    state.selectSecondarySource(destination, tile.key)
                } else {
                    requestOpenProviderSource(state, tile) {
                        onSelectExternalSource()
                        state.selectSecondarySource(destination, tile.key)
                    }
                }
            },
        )
        extraFilters?.invoke(this)
    }
}

@Composable
internal fun ColumnScope.SecondaryDatabaseMenuItems(
    state: VaultAppState,
    destination: VaultDestination,
    sourceKey: String?,
    menuTagPrefix: String,
    onDismiss: () -> Unit,
    onSelectExternalSource: () -> Unit = {},
) {
    if (!isDesktopUi || hasDatabaseSidebar || (state.providers.sourceTiles().isEmpty() && sourceKey == null)) return
    HorizontalDivider()
    DatabaseDropdownMenuItems(
        state = state,
        selectedSourceKey = sourceKey,
        isAllSelected = sourceKey == null,
        menuTagPrefix = menuTagPrefix,
        onDismiss = onDismiss,
        onSelectAll = { state.selectSecondarySource(destination, null) },
        onSelectLocal = { state.selectSecondarySource(destination, "local") },
        onSelectTile = { tile ->
            if (tile.open) {
                onSelectExternalSource()
                state.selectSecondarySource(destination, tile.key)
            } else {
                requestOpenProviderSource(state, tile) {
                    onSelectExternalSource()
                    state.selectSecondarySource(destination, tile.key)
                }
            }
        },
    )
}
