package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.NewConnection
import com.monicapass.kmp.presentation.SettingsConnections
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.providers.FolderBackupDialog
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private class DatabaseRow(val title: StringResource, val detail: String, val icon: ImageVector,
    val enabled: Boolean = true, val open: () -> Unit)

@Composable
internal fun DatabaseBackupSettings(state: VaultAppState, navigate: (SettingsPage) -> Unit) {
    val providers = state.providers
    val ready = providers.canStartConnection && !state.exchangeBusy
    var folderBackup by remember { mutableStateOf(false) }
    fun open(section: SettingsConnections) = state.desktopWorkspace.requestLeave { providers.showSettingsConnections(section) }

    DatabaseGroup(Res.string.sync_backup_database_tools, listOfNotNull(
        if (providers.mdbx.available) DatabaseRow(Res.string.mdbx_pc_title, stringResource(Res.string.mdbx_pc_intro),
            MonicaIcons.Action.archive, ready) { open(SettingsConnections.MDBX) } else null,
        if (providers.supports(NewConnection.KEEPASS)) DatabaseRow(Res.string.local_keepass_database,
            stringResource(Res.string.local_keepass_database_description), MonicaIcons.Field.key, ready) { open(SettingsConnections.KEEPASS) } else null,
        if (providers.available) DatabaseRow(Res.string.providers_title, stringResource(Res.string.providers_intro),
            MonicaIcons.Action.link, ready) { open(SettingsConnections.ALL) } else null,
    ))
    if (providers.supports(NewConnection.BITWARDEN)) DatabaseGroup(Res.string.nav_v2_sync, listOf(
        DatabaseRow(Res.string.sync_backup_bitwarden_sync_title, stringResource(Res.string.providers_bitwarden_intro),
            MonicaIcons.Action.sync, ready) { open(SettingsConnections.BITWARDEN) },
    ))
    DatabaseGroup(Res.string.quick_action_backup, listOfNotNull(
        if (providers.folderBackups.available) DatabaseRow(Res.string.kmp_folder_backups, stringResource(Res.string.providers_auto_title),
            MonicaIcons.Action.folder, !state.exchangeBusy) { folderBackup = true } else null,
        if (providers.available) DatabaseRow(Res.string.webdav_backup, stringResource(Res.string.webdav_backup_description),
            MonicaIcons.Action.sync, ready) { open(SettingsConnections.WEBDAV) } else null,
    ))
    val formats = "Monica · ZIP · JSON · CSV"
    DatabaseGroup(Res.string.sync_backup_import_export_low_freq, listOf(
        DatabaseRow(Res.string.export_data, formats, MonicaIcons.Action.exportFile) { navigate(SettingsPage.EXPORT) },
        DatabaseRow(Res.string.import_data, formats, MonicaIcons.Action.importFile) { navigate(SettingsPage.IMPORT) },
    ))
    if (folderBackup) FolderBackupDialog(providers.folderBackups) { folderBackup = false }
}

@Composable
private fun DatabaseGroup(title: StringResource, rows: List<DatabaseRow>) {
    if (rows.isEmpty()) return
    Column {
        Text(stringResource(title), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        rows.forEachIndexed { index, row ->
            SettingsOverviewItem(index, rows.size, row.icon, stringResource(row.title), row.detail, row.open, enabled = row.enabled)
        }
    }
}
