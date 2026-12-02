package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasswordOwnership
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private fun eligible(entry: VaultEntry) = !entry.isDeleted && !entry.isArchived &&
    entry.resolveOwnership() == VaultPasswordOwnership.MonicaLocal &&
    entry.loginType.equals(VaultEntry.LOGIN_TYPE_PASSWORD, ignoreCase = true)

/** Android's explicit saved-password selection, kept within the unlocked foreground dialog. */
@Composable
internal fun SteamLoginPasswordPicker(state: VaultAppState, onSelect: (VaultEntry) -> Unit, onDismiss: () -> Unit) {
    if (!state.isUnlocked || !state.steamForeground) return
    var query by remember { mutableStateOf("") }
    val candidates = remember(state.entries, query) {
        state.entries.filter { eligible(it) && (query.isBlank() ||
            listOf(it.title, it.username, it.website).any { value -> value.contains(query.trim(), ignoreCase = true) }) }
    }
    AlertDialog(onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 560.dp).testTag("steam_login_password_picker"),
        shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.autofill_select_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true,
                    leadingIcon = { Icon(MonicaIcons.Action.search, contentDescription = null) },
                    label = { Text(stringResource(Res.string.search_passwords)) },
                    modifier = Modifier.fillMaxWidth().testTag("steam_login_password_search"))
                if (candidates.isEmpty()) Text(stringResource(Res.string.no_passwords_found))
                SteamDialogList(Modifier.weight(1f, fill = false)) {
                    itemsIndexed(candidates, key = { _, entry -> entry.id }) { index, entry ->
                        ListItem(headlineContent = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(listOf(entry.username, entry.website).filter(String::isNotBlank).joinToString(" · "),
                                maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(MonicaIcons.Navigation.passwords, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier.clip(steamSelectionShape(index, candidates.size)).testTag("steam_login_password_${entry.id}").rowAction {
                                if (state.isUnlocked && state.steamForeground && !state.steamAuthBusy &&
                                    state.entries.singleOrNull { it.id == entry.id } == entry && eligible(entry)) onSelect(entry)
                            })
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } })
}
