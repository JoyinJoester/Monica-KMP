package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.AdaptiveModalPanel

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The sheet owns a reviewed snapshot; failed writes keep the chosen row for an explicit retry. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalSteamBindingDialog(state: VaultAppState, item: VaultSecureItem, onDismiss: () -> Unit) {
    val expectedItem = remember { item }
    val generation = remember { state.localSteamEditGeneration }
    val entries = remember { state.entries.filter { !it.isDeleted && !it.isArchived } }
    var query by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf(item.authenticator?.boundPasswordId) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AdaptiveModalPanel(onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), modifier = Modifier.testTag("steam_binding_dialog")) {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.select_password_to_bind), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(query, { query = it }, enabled = !busy, singleLine = true,
                shape = RoundedCornerShape(14.dp),
                label = { Text(stringResource(Res.string.search_passwords_hint)) }, modifier = Modifier.fillMaxWidth().testTag("steam_binding_search"))
            val filtered = entries.filter { it.title.contains(query.trim(), true) || it.username.contains(query.trim(), true) || it.website.contains(query.trim(), true) }
            if (filtered.isEmpty()) Text(stringResource(if (entries.isEmpty()) Res.string.no_passwords_saved else Res.string.no_passwords_found))
            val colors = MaterialTheme.colorScheme
            SteamDialogList(Modifier.weight(1f, fill = false)) {
                itemsIndexed(filtered, key = { _, entry -> entry.id }) { index, entry ->
                    val isSelected = entry.id == selectedId
                    Surface(
                        shape = steamSelectionShape(index, filtered.size),
                        color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                        border = if (isSelected) androidx.compose.foundation.BorderStroke(1.5.dp, colors.primary) else com.monicapass.kmp.ui.desktop.desktopCardBorder(),
                        modifier = Modifier.fillMaxWidth().testTag("steam_binding_option_${entry.id}").rowAction(enabled = !busy) {
                            selectedId = entry.id; busy = true; failed = false
                            scope.launch {
                                try { if (state.saveLocalSteamBinding(expectedItem, entry, generation)) onDismiss() else failed = true }
                                finally { busy = false }
                            }
                        }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(MonicaIcons.Field.key, null); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(entry.title, fontWeight = FontWeight.Bold)
                                Text(listOf(entry.username, entry.website).filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (entry.id == selectedId) Icon(MonicaIcons.Action.check, stringResource(Res.string.local_settings_selected), modifier = Modifier.testTag("steam_binding_selected_${entry.id}"))
                        }
                    }
                }
            }
            if (failed) Text(stringResource(Res.string.save_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("steam_binding_error"))
            TextButton(enabled = !busy, onClick = onDismiss, modifier = Modifier.align(Alignment.End).testTag("steam_binding_cancel")) { Text(stringResource(Res.string.cancel)) }
        }
    }
}
