package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun KeePassSteamCopyDialogs(state: ProviderWorkspaceState) {
    val colors = MaterialTheme.colorScheme
    state.localSteamSources?.let { sources ->
        var selected by remember(sources) { mutableStateOf<VaultSecureItem?>(null) }
        AlertDialog(
            onDismissRequest = state::closeSteamCopy,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.keepass_pc_copy_steam_in)) },
            text = {
                Column(
                    Modifier.widthIn(max = 560.dp).heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(state.activeName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        state.keepassWorkspace?.groups?.firstOrNull { it.id == (state.selectedGroup ?: state.keepassWorkspace?.rootGroupId) }?.name.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Text(stringResource(Res.string.keepass_pc_copy_scope), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(Res.string.keepass_pc_copy_atomic), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (sources.isEmpty()) Text(stringResource(Res.string.mdbx_pc_no_steam), color = colors.onSurfaceVariant)
                    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        sources.forEach { source ->
                            val isSelected = selected == source
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                                border = if (isDesktopUi) desktopCardBorder() else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("keepass-copy-source-${source.id}")
                                    .selectable(selected = isSelected, enabled = !state.busy, role = Role.RadioButton) { selected = source },
                            ) {
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(isSelected, onClick = null, enabled = !state.busy)
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(source.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(source.authenticator?.accountName.orEmpty(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    state.problem?.let { Text(stringResource(Res.string.keepass_pc_copy_failed), color = colors.error) }
                }
            },
            dismissButton = { TextButton(onClick = state::closeSteamCopy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { selected?.let(state::copyLocalSteam) },
                    enabled = selected != null && !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("keepass-copy-confirm"),
                ) { Text(stringResource(Res.string.providers_copy)) }
            },
        )
    }
    state.nativeSteamCopy?.let { source ->
        AlertDialog(
            onDismissRequest = state::closeSteamCopy,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.keepass_pc_copy_steam_out)) },
            text = {
                Column(
                    Modifier.widthIn(max = 560.dp).heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(source.entry.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(Res.string.keepass_pc_copy_scope), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(Res.string.mdbx_pc_copy_local_conflict), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    state.problem?.let { Text(stringResource(Res.string.keepass_pc_copy_failed), color = colors.error) }
                }
            },
            dismissButton = { TextButton(onClick = state::closeSteamCopy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = state::copyNativeSteam,
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("keepass-copy-confirm"),
                ) { Text(stringResource(Res.string.providers_copy)) }
            },
        )
    }
}
