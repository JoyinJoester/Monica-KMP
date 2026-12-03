package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.providers.keepass.NativeKeePassField
import com.monicapass.kmp.ui.components.SensitiveSelectionContainer
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Mirrors Android NativeFieldCard: display/selection uses resolved content,
 * raw expressions remain visible separately, and protected fields start masked.
 */
@Composable
internal fun KeePassNativeFieldValue(field: NativeKeePassField) {
    var revealed by remember(field) { mutableStateOf(false) }
    val resumed = LocalAppResumed.current
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(resumed) { if (!resumed) revealed = false }
    BitwardenSensitiveFocusEffect { revealed = false }
    Card(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().testTag("kp-field-${field.name}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = if (com.monicapass.kmp.ui.desktop.isDesktopUi) null else CardDefaults.outlinedCardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(nativeFieldLabel(field.name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (field.protected && !revealed) {
                        Text("••••••••", style = MaterialTheme.typography.bodyLarge)
                    } else SensitiveSelectionContainer {
                        Text(field.displayValue, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.testTag("kp-field-display-${field.name}"))
                    }
                }
                if (field.protected) IconButton(onClick = { revealed = !revealed }, enabled = resumed,
                    modifier = Modifier.testTag("kp-field-reveal-${field.name}")) {
                    Icon(if (revealed) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        stringResource(Res.string.providers_reveal))
                }
                IconButton(onClick = { scope.launch { clipboard.copySensitive(field.displayValue) } }, enabled = resumed,
                    modifier = Modifier.testTag("kp-field-copy-${field.name}")) {
                    Icon(MonicaIcons.Action.copy, stringResource(Res.string.providers_copy))
                }
            }
            if ((!field.protected || revealed) && field.value != field.displayValue) {
                Text(stringResource(Res.string.kp_native_raw_value, field.value), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("kp-field-raw-${field.name}"))
            }
        }
    }
}
