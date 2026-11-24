package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun KeePassSteamCopyDialogs(state: ProviderWorkspaceState) {
    state.localSteamSources?.let { sources ->
        var selected by remember(sources) { mutableStateOf<VaultSecureItem?>(null) }
        AlertDialog(onDismissRequest = state::closeSteamCopy,
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(Res.string.keepass_pc_copy_steam_in)) },
            text = { Column(Modifier.widthIn(max = 560.dp).heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.activeName, style = MaterialTheme.typography.titleSmall)
                Text(state.keepassWorkspace?.groups?.firstOrNull { it.id == (state.selectedGroup ?: state.keepassWorkspace?.rootGroupId) }?.name.orEmpty())
                Text(stringResource(Res.string.keepass_pc_copy_scope))
                Text(stringResource(Res.string.keepass_pc_copy_atomic))
                if (sources.isEmpty()) Text(stringResource(Res.string.mdbx_pc_no_steam))
                sources.forEach { source ->
                    Surface(onClick = { selected = source }, enabled = !state.busy, shape = RoundedCornerShape(12.dp),
                        color = if (selected == source) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().testTag("keepass-copy-source-${source.id}")) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected == source, onClick = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(source.title); Text(source.authenticator?.accountName.orEmpty(), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                state.problem?.let { Text(stringResource(Res.string.keepass_pc_copy_failed), color = MaterialTheme.colorScheme.error) }
            } },
            dismissButton = { TextButton(onClick = state::closeSteamCopy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = { TextButton(onClick = { selected?.let(state::copyLocalSteam) }, enabled = selected != null && !state.busy,
                modifier = Modifier.testTag("keepass-copy-confirm")) { Text(stringResource(Res.string.providers_copy)) } })
    }
    state.nativeSteamCopy?.let { source ->
        AlertDialog(onDismissRequest = state::closeSteamCopy, shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(Res.string.keepass_pc_copy_steam_out)) },
            text = { Column(Modifier.widthIn(max = 560.dp).heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(source.entry.title)
                Text(stringResource(Res.string.keepass_pc_copy_scope))
                Text(stringResource(Res.string.mdbx_pc_copy_local_conflict))
                state.problem?.let { Text(stringResource(Res.string.keepass_pc_copy_failed), color = MaterialTheme.colorScheme.error) }
            } },
            dismissButton = { TextButton(onClick = state::closeSteamCopy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = { TextButton(onClick = state::copyNativeSteam, enabled = !state.busy,
                modifier = Modifier.testTag("keepass-copy-confirm")) { Text(stringResource(Res.string.providers_copy)) } })
    }
}
