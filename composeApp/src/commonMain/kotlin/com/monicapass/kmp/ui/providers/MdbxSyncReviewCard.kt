package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxSyncReviewCard(
    vaultName: String,
    accountName: String?,
    path: String,
    status: String,
    warning: Boolean,
    enabled: Boolean,
    onCheck: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val missingAccount = accountName.isNullOrBlank()
    val attention = warning || missingAccount
    val accountLabel = accountName?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.keepass_webdav_not_configured)
    val badgeBg = if (attention) colors.tertiaryContainer else colors.primaryContainer
    val badgeFg = if (attention) colors.onTertiaryContainer else colors.onPrimaryContainer
    val outerBorder = if (attention) colors.tertiary.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.55f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesktopExpressive.banner,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, outerBorder),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.Top) {
                Surface(Modifier.size(36.dp), shape = RoundedCornerShape(12.dp), color = badgeBg, contentColor = badgeFg) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (attention) MonicaIcons.Field.warning else MonicaIcons.Action.sync, null, Modifier.size(18.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (vaultName.isNotBlank()) {
                        Text(vaultName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (missingAccount) colors.errorContainer else colors.surfaceContainerHigh,
                        contentColor = if (missingAccount) colors.onErrorContainer else colors.onSurfaceVariant,
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            Icon(if (missingAccount) MonicaIcons.Action.cloudOff else MonicaIcons.Field.account, null, Modifier.size(14.dp))
                            Text(accountLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            if (path.isNotBlank()) {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = DesktopExpressive.field,
                    color = colors.surfaceContainer,
                    border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(Res.string.keepass_remote_path), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Top) {
                            Icon(MonicaIcons.Action.folder, null, Modifier.padding(top = 2.dp).size(16.dp), tint = colors.primary)
                            SelectionContainer(Modifier.weight(1f)) {
                                Text(path, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = colors.onSurface)
                            }
                        }
                    }
                }
            }
            if (status.isNotBlank()) {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = DesktopExpressive.field,
                    color = if (warning) colors.tertiaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (warning) colors.onTertiaryContainer else colors.onSurfaceVariant,
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.Top) {
                        Icon(if (warning) MonicaIcons.Field.warning else MonicaIcons.Settings.info, null, Modifier.padding(top = 2.dp).size(16.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(Res.string.keepass_remote_sync_status), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text(status, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            FilledTonalButton(
                onClick = onCheck,
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).testTag("mdbx-sync-recheck"),
            ) {
                Icon(MonicaIcons.Action.refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.mdbx_sync_recheck))
            }
        }
    }
}
