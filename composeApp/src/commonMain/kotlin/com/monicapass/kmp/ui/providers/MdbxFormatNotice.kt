package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.mdbx_original_path
import monica_kmp.composeapp.generated.resources.mdbx_upgrade_copy
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MdbxFormatNotice(
    format: String,
    message: String?,
    originalPath: String?,
    approved: Boolean,
    onApproval: ((Boolean) -> Unit)?,
    blocked: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val warning = blocked || onApproval != null
    val path = originalPath?.takeIf { it.isNotBlank() }
    val badgeBg = if (warning) colors.tertiaryContainer else if (path != null) colors.secondaryContainer else colors.primaryContainer
    val badgeFg = if (warning) colors.onTertiaryContainer else if (path != null) colors.onSecondaryContainer else colors.onPrimaryContainer
    val icon = if (warning) MonicaIcons.Field.warning else if (path != null) MonicaIcons.Action.check else MonicaIcons.Settings.storage
    val outerBorder = if (warning) colors.tertiary.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.6f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesktopExpressive.banner,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, outerBorder),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Surface(Modifier.size(34.dp), shape = RoundedCornerShape(10.dp), color = badgeBg, contentColor = badgeFg) {
                    Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp)) }
                }
                if (format.isNotBlank()) {
                    Surface(Modifier.weight(1f, fill = false), shape = CircleShape, color = badgeBg, contentColor = badgeFg) {
                        Text(format, Modifier.padding(horizontal = 12.dp, vertical = 5.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            message?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (path != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DesktopExpressive.field,
                    color = colors.surfaceContainer,
                    border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
                        Icon(MonicaIcons.Action.folder, null, Modifier.padding(top = 2.dp).size(18.dp), tint = colors.primary)
                        SelectionContainer(Modifier.weight(1f)) {
                            Text(stringResource(Res.string.mdbx_original_path, path), style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
                        }
                    }
                }
            }
            if (onApproval != null) {
                val interactions = remember { MutableInteractionSource() }
                val checkBorder = if (approved) colors.primary.copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.55f)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DesktopExpressive.field,
                    color = if (approved) colors.secondaryContainer else colors.surfaceContainer,
                    contentColor = if (approved) colors.onSecondaryContainer else colors.onSurface,
                    border = BorderStroke(1.dp, checkBorder),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).rowMarker(interactions).testTag("mdbx-upgrade-copy")
                            .toggleable(approved, role = Role.Checkbox, interactionSource = interactions, indication = null, onValueChange = onApproval)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = approved, onCheckedChange = null)
                        Text(stringResource(Res.string.mdbx_upgrade_copy), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = if (approved) FontWeight.Medium else FontWeight.Normal)
                    }
                }
            }
        }
    }
}
