package com.monicapass.kmp.extensions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

// Derive exposure from the validated manifest. A grant is separate from what the code requests.
internal val ExtensionManifest.riskLabel get() = when {
    requestsEntry -> Res.string.plugin_risk_preview
    declarative -> Res.string.plugin_risk_static
    else -> Res.string.plugin_risk_script
}

@Composable
internal fun LocalExtension.pickerStatus() = stringResource(
    if (allowEntryPicker) Res.string.permission_status_granted else Res.string.permission_status_denied
)

@Composable
internal fun ExtensionPermissions(
    item: LocalExtension,
    installing: Boolean = false,
    previous: LocalExtension? = null,
    ready: Boolean = false,
    revoke: (() -> Unit)? = null,
) {
    val manifest = item.manifest
    val colors = MaterialTheme.colorScheme
    val sensitive = manifest.requestsEntry
    val accent = if (sensitive) colors.tertiary else colors.primary
    Surface(Modifier.fillMaxWidth().testTag("extension_access_" + manifest.id),
        color = colors.surfaceContainerLowest, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (installing) Text(stringResource(Res.string.plugin_risk_title), style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (sensitive) MonicaIcons.Settings.permissions else MonicaIcons.Settings.shield,
                    null, Modifier.size(20.dp), tint = accent)
                val scope = stringResource(manifest.riskLabel)
                val label = if (previous != null && previous.manifest.riskLabel != manifest.riskLabel) {
                    stringResource(previous.manifest.riskLabel) + " → " + scope
                } else scope
                Text(label, style = MaterialTheme.typography.titleSmall, color = accent)
            }
            if (sensitive) {
                if (previous != null && !previous.manifest.requestsEntry) {
                    Text(stringResource(Res.string.plugin_risk_new), color = colors.error, style = MaterialTheme.typography.labelLarge)
                }
                Text("entry.preview · " + item.pickerStatus(), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(Res.string.plugin_entry_access), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.plugin_risk_excluded), style = MaterialTheme.typography.bodyMedium)
                if (item.allowEntryPicker && revoke != null) {
                    OutlinedButton(onClick = revoke, enabled = ready) {
                        Text(stringResource(Res.string.desktop_source_revoke))
                    }
                }
            }
            val scopeText = when (manifest.kind) {
                ExtensionKind.Wallet -> Res.string.plugin_risk_wallet
                ExtensionKind.Theme -> Res.string.plugin_risk_theme
                else -> Res.string.plugin_risk_sandbox
            }
            Text(stringResource(scopeText), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (installing && manifest.kind == ExtensionKind.Wallet) {
                Text(stringResource(Res.string.plugin_preset), style = MaterialTheme.typography.bodyMedium)
            }
            manifest.wheel?.let { wheel ->
                if (installing) Text(stringResource(Res.string.pointer_menu) + " · " + wheel.label,
                    style = MaterialTheme.typography.labelLarge)
                Text(stringResource(Res.string.plugin_risk_shortcut), style = MaterialTheme.typography.bodyMedium)
            }
            if (manifest.wheelTheme != null && !manifest.declarative) {
                Text(stringResource(if (item.themeApplied) Res.string.wheel_theme_active else Res.string.wheel_theme),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
