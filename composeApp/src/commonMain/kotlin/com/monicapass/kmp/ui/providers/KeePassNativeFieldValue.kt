package com.monicapass.kmp.ui.providers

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
        modifier = Modifier.fillMaxWidth().testTag("kp-field-${field.name}"),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                nativeFieldLabel(field.name),
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isDesktopUi) 8.dp else 0.dp),
            ) {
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
                val revealAction = if (field.protected) {
                    NativeFieldAction(
                        icon = if (revealed) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        contentDescription = stringResource(Res.string.providers_reveal),
                        onClick = { revealed = !revealed },
                        active = revealed,
                        enabled = resumed,
                        modifier = Modifier.testTag("kp-field-reveal-${field.name}"),
                    )
                } else null
                val copyAction = NativeFieldAction(
                    icon = MonicaIcons.Action.copy,
                    contentDescription = stringResource(Res.string.providers_copy),
                    onClick = { scope.launch { clipboard.copySensitive(field.displayValue) } },
                    enabled = resumed,
                    modifier = Modifier.testTag("kp-field-copy-${field.name}"),
                )
                NativeFieldActionGroup(
                    actions = listOfNotNull(revealAction, copyAction),
                    mobileIconSize = 18.dp,
                    mobileIconTint = colors.onSurfaceVariant,
                )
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
