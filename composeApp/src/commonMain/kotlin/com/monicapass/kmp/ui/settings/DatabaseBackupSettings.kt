package com.monicapass.kmp.ui.settings

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import com.monicapass.kmp.ui.components.rememberConnectedRowShape
import com.monicapass.kmp.ui.components.selectionBadgeShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.NewConnection
import com.monicapass.kmp.presentation.SettingsConnections
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.providers.FolderBackupDialog
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private class DatabaseRow(
    val title: StringResource,
    val detail: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val badge: String? = null,
    val emphasized: Boolean = false,
    val open: () -> Unit,
)

@Composable
internal fun DatabaseBackupSettings(state: VaultAppState, navigate: (SettingsPage) -> Unit) {
    val providers = state.providers
    val ready = providers.canStartConnection && !state.exchangeBusy
    var folderBackup by remember { mutableStateOf(false) }
    fun open(section: SettingsConnections) = state.desktopWorkspace.requestLeave { providers.showSettingsConnections(section) }

    val webDavBadge = when {
        providers.automaticBackups.config.enabled -> stringResource(Res.string.webdav_auto_backup)
        providers.connections.webDav.isNotEmpty() -> providers.connections.webDav.size.toString()
        else -> null
    }
    val keePassBadge = (providers.connections.localKeePass.size + providers.connections.remoteKeePassFiles.values.sumOf { it.size }).takeIf { it > 0 }?.toString()
    val bitwardenBadge = providers.connections.bitwarden.size.takeIf { it > 0 }?.toString()

    DatabaseGroup(Res.string.sync_backup_database_tools, listOfNotNull(
        if (providers.mdbx.available) DatabaseRow(Res.string.mdbx_pc_title, stringResource(Res.string.mdbx_pc_intro),
            MonicaIcons.Action.archive, ready, badge = providers.connections.localMdbx.size.takeIf { it > 0 }?.toString()) { open(SettingsConnections.MDBX) } else null,
        if (providers.supports(NewConnection.KEEPASS)) DatabaseRow(Res.string.local_keepass_database,
            stringResource(Res.string.local_keepass_database_description), MonicaIcons.Field.key, ready, badge = keePassBadge) { open(SettingsConnections.KEEPASS) } else null,
        if (providers.available) DatabaseRow(Res.string.providers_title, stringResource(Res.string.providers_intro),
            MonicaIcons.Action.link, ready) { open(SettingsConnections.ALL) } else null,
    ))
    if (providers.supports(NewConnection.BITWARDEN)) DatabaseGroup(Res.string.nav_v2_sync, listOf(
        DatabaseRow(Res.string.sync_backup_bitwarden_sync_title, stringResource(Res.string.providers_bitwarden_intro),
            MonicaIcons.Action.sync, ready, badge = bitwardenBadge) { open(SettingsConnections.BITWARDEN) },
    ))
    DatabaseGroup(Res.string.quick_action_backup, listOfNotNull(
        if (providers.folderBackups.available) DatabaseRow(Res.string.kmp_folder_backups, stringResource(Res.string.providers_auto_title),
            MonicaIcons.Action.folder, !state.exchangeBusy, emphasized = true) { folderBackup = true } else null,
        if (providers.available) DatabaseRow(Res.string.webdav_backup, stringResource(Res.string.webdav_backup_description),
            MonicaIcons.Action.sync, ready, badge = webDavBadge, emphasized = true) { open(SettingsConnections.WEBDAV) } else null,
    ))
    val formats = "ZIP · KDBX · 1PUX · JSON · CSV · QR"
    DatabaseGroup(if (isDesktopUi) Res.string.settings_data_management else Res.string.sync_backup_import_export_low_freq, listOf(
        DatabaseRow(Res.string.export_data, "ZIP \u00b7 KDBX \u00b7 JSON \u00b7 QR \u00b7 TOTP CSV \u00b7 maFile", MonicaIcons.Action.exportFile) { navigate(SettingsPage.EXPORT) },
        DatabaseRow(Res.string.import_data, formats, MonicaIcons.Action.importFile) { navigate(SettingsPage.IMPORT) },
    ))
    if (folderBackup) FolderBackupDialog(providers.folderBackups) { folderBackup = false }
}

@Composable
private fun DatabaseGroup(title: StringResource, rows: List<DatabaseRow>) {
    if (rows.isEmpty()) return
    if (!isDesktopUi) {
        Column {
            Text(
                stringResource(title),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            rows.forEachIndexed { index, row ->
                SettingsOverviewItem(index, rows.size, row.icon, stringResource(row.title), row.detail, row.open, enabled = row.enabled)
            }
        }
        return
    }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(title),
            modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        rows.forEachIndexed { index, row ->
            DesktopDatabaseBackupRow(
                index = index,
                count = rows.size,
                row = row,
            )
        }
    }
}

@Composable
private fun DesktopDatabaseBackupRow(index: Int, count: Int, row: DatabaseRow) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val motion = desktopMotionEnabled()
    val targetContainer = when {
        (hovered || focused) && row.enabled -> colors.surfaceContainerHigh
        row.emphasized && row.enabled -> colors.secondaryContainer.copy(alpha = 0.5f)
        else -> colors.surfaceContainerLow
    }
    val animatedContainer by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "database_backup_row_container",
    )
    val containerColor = if (motion) animatedContainer else targetContainer
    val shape = rememberConnectedRowShape(index, count, interactions, selected = focused, innerRadius = 4.dp)
    val emphasized = row.enabled && (row.emphasized || focused)
    val iconTint = when {
        !row.enabled -> colors.onSurfaceVariant.copy(alpha = 0.5f)
        emphasized -> colors.onPrimary
        else -> colors.primary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = containerColor,
    ) {
        ListItem(
            modifier = Modifier
                .fillMaxWidth()
                .hoverable(interactions, enabled = row.enabled)
                .rowMarker(interactions, enabled = row.enabled)
                .clickable(
                    interactionSource = interactions,
                    indication = null,
                    enabled = row.enabled,
                    role = Role.Button,
                    onClick = row.open,
                ),
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Surface(
                    shape = selectionBadgeShape(emphasized || hovered),
                    color = if (emphasized) colors.primary else colors.surfaceContainerHigh,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(row.icon, null, Modifier.size(20.dp), tint = iconTint)
                    }
                }
            },
            headlineContent = {
                Text(
                    text = stringResource(row.title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (row.enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.5f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = if (row.title != Res.string.import_data && row.title != Res.string.export_data) null else ({
                Text(row.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }),
            trailingContent = {
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.badge?.takeIf { it.isNotBlank() }?.let { badge ->
                        Surface(shape = MaterialTheme.shapes.small, color = colors.secondaryContainer) {
                            Text(badge, Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Icon(
                        imageVector = MonicaIcons.Navigation.forward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            },
        )
    }
}
