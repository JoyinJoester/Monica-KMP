package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.PasswordSourceFilter
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.OrderActions
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopDatabaseSwitcher(
    state: VaultAppState,
    current: VaultDestination,
    compact: Boolean,
    onLeaveEditor: () -> Unit,
) {
    val tiles = state.providers.sourceTiles()
    val key = when (current) {
        VaultDestination.PASSWORDS -> state.selectedPasswordSourceKey
            ?: "local".takeIf { state.selectedPasswordSource == PasswordSourceFilter.LOCAL }
        VaultDestination.NOTES, VaultDestination.WALLET, VaultDestination.AUTHENTICATOR,
        VaultDestination.PASSKEY, VaultDestination.STEAM -> state.secondarySourceKey(current)
        else -> state.unifiedVaultSource
    }
    val tile = tiles.firstOrNull { it.key == key }
    val title = when {
        key == "local" -> stringResource(Res.string.category_selection_menu_local_database)
        tile != null -> tile.name
        key != null -> stringResource(Res.string.kmp_filter_source_changed)
        else -> stringResource(Res.string.password_picker_all_databases)
    }
    val label = stringResource(Res.string.database_source_label)
    val enabled = state.isUnlocked && !state.editorSaveBusy && !state.isBusy && !state.exchangeBusy &&
        !state.providers.busy && !state.providers.mdbx.busy && !state.settingsConnectionsBusy
    var expanded by remember(state.desktopSessionVersion, current) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    fun switchTo(source: String?, kind: PasswordSourceFilter) {
        onLeaveEditor()
        state.selectDesktopDatabase(source, kind)
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        DesktopTooltip("$label · $title", beside = true) {
            Surface(
                onClick = { expanded = true }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().testTag("sidebar-database").semantics { contentDescription = "$label · $title" },
                shape = RoundedCornerShape(14.dp),
                color = if (expanded) colors.secondaryContainer else colors.surfaceContainerHigh,
            ) {
                Row(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = if (compact) 0.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (compact) Arrangement.Center else Arrangement.spacedBy(8.dp),
                ) {
                    Surface(shape = RoundedCornerShape(10.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                        Icon(if (tile?.open == false) MonicaIcons.Navigation.passwords else MonicaIcons.Settings.storage,
                            null, Modifier.padding(7.dp).size(18.dp))
                    }
                    if (!compact) {
                        Text(title, Modifier.weight(1f).testTag("sidebar-database-name"), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore,
                            null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
        var query by remember(expanded, current, state.desktopSessionVersion) { mutableStateOf("") }
        var sorting by remember(expanded, current, state.desktopSessionVersion) { mutableStateOf(false) }
        MonicaDropdownMenu(expanded, { expanded = false }, Modifier.width(272.dp).testTag("sidebar-database-menu"), style = MonicaMenuStyle.CHOICE) {
            if (tiles.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!sorting) DesktopToolbarSearch(query, { query = it }, stringResource(Res.string.search), false,
                    modifier = Modifier.weight(1f), searchTag = "sidebar-database-search", clearTag = "sidebar-database-clear",
                    registerShortcut = false, backEnabled = query.isNotEmpty())
                else Text(label, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
                if (tiles.size > 1 || sorting) IconButton({ sorting = !sorting; query = "" }, Modifier.testTag("sidebar-database-sort")) {
                    Icon(if (sorting) MonicaIcons.Action.check else MonicaIcons.Action.edit,
                        stringResource(if (sorting) Res.string.dock_done else Res.string.ux_edit_layout), Modifier.size(18.dp))
                }
            }
            if (sorting) tiles.forEachIndexed { index, source ->
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(source.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    OrderActions(index, tiles.size, "sidebar-source-$index") { delta ->
                        state.providers.reorderSourceTiles(tiles.map { it.key }, source.key, tiles[index + delta].key)
                    }
                }
            } else DatabaseDropdownMenuItems(
                state = state, selectedSourceKey = key, isAllSelected = key == null, menuTagPrefix = "sidebar-source",
                query = query, onDismiss = { expanded = false },
                onSelectAll = { switchTo(null, PasswordSourceFilter.ALL) },
                onSelectLocal = { switchTo("local", PasswordSourceFilter.LOCAL) },
                onSelectTile = { source ->
                    val apply = { switchTo(source.key, PasswordSourceFilter.valueOf(source.kind.name)) }
                    if (source.open) apply() else requestOpenProviderSource(state, source, onOpened = apply)
                },
            )
        }
    }
}
