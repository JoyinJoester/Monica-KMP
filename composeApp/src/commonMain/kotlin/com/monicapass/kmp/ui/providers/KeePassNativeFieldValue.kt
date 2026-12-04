package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.providers.keepass.NativeKeePassField
import com.monicapass.kmp.ui.components.SensitiveSelectionContainer
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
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
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(resumed) { if (!resumed) revealed = false }
    BitwardenSensitiveFocusEffect { revealed = false }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainer,
        border = if (isDesktopUi) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.2f)) else null,
        modifier = Modifier.fillMaxWidth().testTag("kp-field-${field.name}"),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                nativeFieldLabel(field.name),
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (field.protected && !revealed) {
                        Text(
                            "••••••••",
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                            color = colors.onSurfaceVariant,
                        )
                    } else SensitiveSelectionContainer {
                        Text(
                            field.displayValue,
                            style = if (field.protected) MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.testTag("kp-field-display-${field.name}"),
                        )
                    }
                }
                if (field.protected) {
                    DesktopTooltip(stringResource(Res.string.providers_reveal)) {
                        IconButton(
                            onClick = { revealed = !revealed },
                            enabled = resumed,
                            modifier = Modifier.testTag("kp-field-reveal-${field.name}"),
                        ) {
                            Icon(
                                if (revealed) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                stringResource(Res.string.providers_reveal),
                                modifier = Modifier.size(18.dp),
                                tint = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                DesktopTooltip(stringResource(Res.string.providers_copy)) {
                    IconButton(
                        onClick = { scope.launch { clipboard.copySensitive(field.displayValue) } },
                        enabled = resumed,
                        modifier = Modifier.testTag("kp-field-copy-${field.name}"),
                    ) {
                        Icon(
                            MonicaIcons.Action.copy,
                            stringResource(Res.string.providers_copy),
                            modifier = Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if ((!field.protected || revealed) && field.value != field.displayValue) {
                Text(
                    stringResource(Res.string.kp_native_raw_value, field.value),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.testTag("kp-field-raw-${field.name}"),
                )
            }
        }
    }
}
