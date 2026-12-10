@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.steam.SteamConfirmation
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.desktop.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SteamConfirmationsContent(state: VaultAppState, selectedItemId: String?, onRefresh: () -> Unit,
    onRespond: (List<SteamConfirmation>, Boolean) -> Unit) {
    val session = selectedItemId?.let(state::steamSession)
    var selectionMode by remember(selectedItemId, session, state.steamForeground) { mutableStateOf(false) }
    var selected by remember(selectedItemId, session, state.steamForeground) { mutableStateOf(emptySet<SteamConfirmation>()) }
    var anchor by remember(selectedItemId, session, state.steamForeground) { mutableStateOf<String?>(null) }
    var detail by remember(selectedItemId, session, state.steamForeground) { mutableStateOf<SteamConfirmation?>(null) }
    val query = state.searchQuery.trim()
    val rows = state.steamConfirmations.filter { row -> query.isBlank() ||
        listOf(row.headline, row.summary, row.type).any { it.contains(query, ignoreCase = true) } }
    val selectedRows = rows.filter { it in selected }
    val enabled = state.steamForeground && !state.steamNetworkBusy && session != null && selectedItemId == state.steamNetworkItemId && state.pendingSteamAction(selectedItemId) == null
    LaunchedEffect(rows) {
        selected = selected.intersect(rows.toSet())
        anchor = anchor?.takeIf { id -> rows.any { it.id == id } }
    }
    fun current(row: SteamConfirmation) = enabled && state.steamForeground && !state.steamNetworkBusy &&
        selectedItemId == state.steamNetworkItemId && selectedItemId?.let(state::steamSession) == session &&
        state.pendingSteamAction(selectedItemId) == null && row in state.steamConfirmations
    fun modify(row: SteamConfirmation, control: Boolean, shift: Boolean) {
        if (!current(row)) return
        val next = desktopRangeSelection(rows.map { it.id }, selectedRows.map { it.id }.toSet(), anchor, row.id, control, shift)
        val retained = if (control) selectedRows.filter { it.id in next.ids }.toSet() else emptySet()
        selected = retained + rows.filter { it.id in next.ids && it !in retained }.take(100 - retained.size)
        anchor = next.anchor; selectionMode = true
    }
    if (rows.isEmpty()) {
        Text(stringResource(if (state.steamNetworkBusy && !state.steamNativeReloading) Res.string.kmp_steam_loading_confirmations else Res.string.steam_no_confirmations),
            style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = onRefresh, enabled = !state.steamNetworkBusy) { Text(stringResource(Res.string.refresh)) }
        return
    }
    SteamSelectionBar(selectedRows.size, enabled, selectionMode,
        onSelectAll = { selectionMode = true; selected = rows.take(100).toSet(); anchor = rows.firstOrNull()?.id },
        onClear = { selectionMode = false; selected = emptySet(); anchor = null },
        onStart = { selectionMode = true })
    if (selectedRows.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = enabled, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("steam_batch_allow"), onClick = {
                onRespond(selectedRows.toList(), true); selected = emptySet(); selectionMode = false
            }) { Text(stringResource(Res.string.steam_approve)) }
            OutlinedButton(enabled = enabled, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("steam_batch_reject"), onClick = {
                onRespond(selectedRows.toList(), false); selected = emptySet(); selectionMode = false
            }) { Text(stringResource(Res.string.steam_reject)) }
        }
    }
    rows.forEach { row -> key(row.id) {
        val isSelected = row in selectedRows
        fun toggle() {
            if (!current(row)) return
            selected = if (row in selectedRows) selectedRows.toSet() - row
                else if (selectedRows.size < 100) selectedRows.toSet() + row else selectedRows.toSet()
            anchor = row.id
        }
        val interactions = remember { MutableInteractionSource() }
        DesktopItemContextMenu(listOf(
            DesktopMenuAction(stringResource(Res.string.details), MonicaIcons.Navigation.steam,
                enabled = enabled, action = { if (current(row)) detail = row }),
            DesktopMenuAction(stringResource(Res.string.select), MonicaIcons.Action.check,
                group = DesktopMenuGroup.SELECTION, enabled = enabled && !isSelected && selectedRows.size < 100,
                action = { if (current(row)) { selected = selectedRows.toSet() + row; anchor = row.id; selectionMode = true } }),
        )) {
        val colors = MaterialTheme.colorScheme
        Card(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = if (isSelected) androidx.compose.foundation.BorderStroke(1.5.dp, colors.primary) else if (isDesktopUi) desktopCardBorder() else null,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            colors = CardDefaults.cardColors(containerColor = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow),
        ) {
            Row(Modifier.fillMaxWidth().testTag("steam_confirmation_row_${row.id}").semantics { this.selected = isSelected }
                .then(if (isDesktopUi) Modifier.rowMarker(interactions, enabled) else Modifier)
                .desktopItemClickable(desktopInteractionSource = interactions, enabled = enabled, onClick = { if (current(row)) { if (selectionMode) toggle() else detail = row } },
                    onLongClick = { if (current(row)) { selectionMode = true; toggle() } },
                    onModifiedClick = { control, shift -> modify(row, control, shift) })
                .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(48.dp), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    SteamItemImage(state, row.imageUrl, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.headline.ifBlank { row.type }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(row.summary.ifBlank { row.id }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (selectionMode) Checkbox(isSelected, { toggle() }, enabled = enabled)
            }
        }
        }
    } }
    detail?.takeIf { it in rows && state.steamForeground }?.let { row ->
        AlertDialog(onDismissRequest = { detail = null }, shape = DesktopExpressive.dialog,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(Res.string.steam_confirmation_action_title), fontWeight = FontWeight.SemiBold) },
            text = { SteamDialogBody(Modifier, maxHeight = 440.dp, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = if (isDesktopUi) desktopCardBorder() else null, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(row.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(row.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("#${row.id}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } },
            confirmButton = { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = enabled, shapes = ButtonDefaults.shapes(), onClick = { detail = null; onRespond(listOf(row), false) }) { Text(stringResource(Res.string.steam_reject)) }
                Button(enabled = enabled, shapes = ButtonDefaults.shapes(), onClick = { detail = null; onRespond(listOf(row), true) },
                    modifier = Modifier.testTag("steam_confirmation_allow_${row.id}")) { Text(stringResource(Res.string.steam_approve)) }
            } },
            dismissButton = { TextButton(onClick = { detail = null }) { Text(stringResource(Res.string.cancel)) } })
    }
}

@Composable
internal fun SteamSelectionBar(count: Int, enabled: Boolean, selectionMode: Boolean,
    onSelectAll: () -> Unit, onClear: () -> Unit, onStart: () -> Unit = onSelectAll) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
        if (selectionMode) {
            Text(stringResource(Res.string.steam_selected_accounts_count, count), Modifier.align(Alignment.CenterVertically),
                style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = onSelectAll, enabled = enabled, modifier = Modifier.testTag("steam_select_all")) { Text(stringResource(Res.string.select_all)) }
            TextButton(onClick = onClear, enabled = enabled) { Text(stringResource(Res.string.deselect_all)) }
        } else TextButton(onClick = onStart, enabled = enabled, modifier = Modifier.testTag("steam_selection_start")) { Text(stringResource(Res.string.multi_select)) }
    }
}
