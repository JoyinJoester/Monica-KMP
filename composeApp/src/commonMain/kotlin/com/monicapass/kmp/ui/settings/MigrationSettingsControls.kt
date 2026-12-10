package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.MonicaSlider as Slider

import com.monicapass.kmp.ui.AdaptiveModalPanel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
private fun interfaceScaleSystemDensity(state: VaultAppState): Density {
    val appDensity = LocalDensity.current
    // Keep the controls at system density while applying the new app scale.
    return remember(appDensity, state.interfaceScalePercent) {
        Density(appDensity.density * 100f / state.interfaceScalePercent, appDensity.fontScale)
    }
}

@Composable
internal fun SettingsInterfaceScalePage(state: VaultAppState) {
    val density = interfaceScaleSystemDensity(state)
    CompositionLocalProvider(LocalDensity provides density) {
        SettingsInterfaceScaleControls(state, density)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsInterfaceScaleSheet(state: VaultAppState, onDismiss: () -> Unit) {
    val density = interfaceScaleSystemDensity(state)
    CompositionLocalProvider(LocalDensity provides density) {
        AdaptiveModalPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            SettingsInterfaceScaleControls(state, density, onDismiss)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsInterfaceScaleControls(state: VaultAppState, density: Density, onDismiss: (() -> Unit)? = null) {
    val inline = onDismiss == null
    var draft by remember(state.interfaceScalePercent) { mutableIntStateOf(state.interfaceScalePercent) }
    val effectiveDpi = (density.density * 160f * draft / 100f).roundToInt()
    val scrolling = if (inline) Modifier else Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())
    val colors = MaterialTheme.colorScheme
    Column(Modifier.widthIn(max = if (inline) 580.dp else androidx.compose.ui.unit.Dp.Infinity).fillMaxWidth()
        .then(scrolling).padding(start = if (inline) 4.dp else 24.dp, end = if (inline) 4.dp else 24.dp, bottom = 24.dp)
        .testTag("interface-scale-controls")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (!inline) {
                    Text(stringResource(Res.string.migration_settings_scale), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                }
                Text(stringResource(Res.string.migration_settings_scale_desc), style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant)
            }
            if (onDismiss != null) IconButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.cancel)) }
        }
        Spacer(Modifier.height(if (inline) 16.dp else 24.dp))
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (inline && isDesktopUi) Modifier.desktopHeroContainer(DesktopExpressive.identity) else Modifier),
            color = when {
                inline && isDesktopUi -> androidx.compose.ui.graphics.Color.Transparent
                inline -> colors.surfaceContainerLow
                else -> colors.primaryContainer
            },
            shape = if (inline && isDesktopUi) DesktopExpressive.identity else RoundedCornerShape(24.dp),
            border = if (inline && !isDesktopUi) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f)) else null,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "$draft%",
                        Modifier.testTag("interface-scale-value"),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (inline) colors.primary else colors.onPrimaryContainer,
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (inline) colors.secondaryContainer else colors.surface.copy(alpha = 0.72f),
                        contentColor = if (inline) colors.onSecondaryContainer else colors.onSurface,
                    ) {
                        Text(
                            "$effectiveDpi DPI",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                Slider(
                    value = draft.toFloat(),
                    onValueChange = { draft = it.roundToInt().coerceIn(80, 120) },
                    onValueChangeFinished = { if (draft != state.interfaceScalePercent) state.updateInterfaceScalePercent(draft) },
                    valueRange = 80f..120f,
                    steps = 39,
                    modifier = Modifier.fillMaxWidth().testTag("interface-scale-slider")
                        .semantics { stateDescription = "$draft%, $effectiveDpi DPI" },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("80%", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text("100%", style = MaterialTheme.typography.labelMedium, color = if (draft == 100) colors.primary else colors.onSurfaceVariant)
                    Text("120%", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        FilledTonalButton(
            onClick = { draft = 100; state.updateInterfaceScalePercent(100) },
            enabled = draft != 100,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.align(Alignment.End).testTag("interface-scale-reset"),
        ) {
            Icon(MonicaIcons.Action.refresh, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.migration_settings_scale_reset))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsChangeMasterPasswordDialog(state:VaultAppState,onDismiss:()->Unit) {
    var old by remember{mutableStateOf("")};var next by remember{mutableStateOf("")};var confirmation by remember{mutableStateOf("")}
    val mismatch=confirmation.isNotEmpty()&&next!=confirmation
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    val fieldShape = RoundedCornerShape(16.dp)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.reset_master_password)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(old, { old = it.filterNot(Char::isISOControl) }, enabled = !busy, shape = fieldShape, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.current_password)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                OutlinedTextField(next, { next = it.filterNot(Char::isISOControl) }, enabled = !busy, shape = fieldShape, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.new_password)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    supportingText = { Text(stringResource(Res.string.password_min_6_digits)) })
                OutlinedTextField(confirmation, { confirmation = it.filterNot(Char::isISOControl) }, enabled = !busy, shape = fieldShape, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.confirm_new_password)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    isError = mismatch, supportingText = { if (mismatch) Text(stringResource(Res.string.error_passwords_not_match)) })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                onClick = { busy = true; scope.launch { try { if (state.changeMasterPasswordConfirmed(old, next, confirmation)) { old = ""; next = ""; confirmation = ""; onDismiss() } else error = state.operationError } finally { busy = false } } },
                enabled = !busy && old.isNotEmpty() && next.length >= 3 && confirmation == next,
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) } },
    )
}
