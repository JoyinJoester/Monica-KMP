package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.monicapass.kmp.ui.components.MonicaSlider as Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.isDesktopUi

import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordGeneratorDialog(
    policy: PasswordGeneratorPolicy,
    onPolicyChange: (PasswordGeneratorPolicy) -> Unit,
    onDismiss: () -> Unit,
    onGenerate: () -> Unit,
) {
    val desktop = isDesktopUi
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.generate_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(if (desktop) 6.dp else 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(Res.string.length, policy.length), style = MaterialTheme.typography.labelLarge)
                    if (desktop) DesktopMetaPill(policy.length.toString(), containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Slider(
                    value = policy.length.toFloat(),
                    onValueChange = { onPolicyChange(policy.copy(length = it.toInt().coerceIn(8, 64))) },
                    valueRange = 8f..64f,
                    steps = 55,
                )
                GeneratorOption(stringResource(Res.string.uppercase_letters), policy.includeUppercase) { checked ->
                    if (checked || policy.includeLowercase || policy.includeDigits || policy.includeSymbols) {
                        onPolicyChange(policy.copy(includeUppercase = checked))
                    }
                }
                GeneratorOption(stringResource(Res.string.lowercase_letters), policy.includeLowercase) { checked ->
                    if (checked || policy.includeUppercase || policy.includeDigits || policy.includeSymbols) {
                        onPolicyChange(policy.copy(includeLowercase = checked))
                    }
                }
                GeneratorOption(stringResource(Res.string.numbers), policy.includeDigits) { checked ->
                    if (checked || policy.includeUppercase || policy.includeLowercase || policy.includeSymbols) {
                        onPolicyChange(policy.copy(includeDigits = checked))
                    }
                }
                GeneratorOption(stringResource(Res.string.symbols), policy.includeSymbols) { checked ->
                    if (checked || policy.includeUppercase || policy.includeLowercase || policy.includeDigits) {
                        onPolicyChange(policy.copy(includeSymbols = checked))
                    }
                }
                GeneratorOption(stringResource(Res.string.generator_exclude_ambiguous), policy.excludeAmbiguous) {
                    onPolicyChange(policy.copy(excludeAmbiguous = it))
                }
            }
        },
        confirmButton = {
            Button(onClick = onGenerate, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.generator_generate_current))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun GeneratorOption(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    if (isDesktopUi) {
        Surface(
            onClick = { onCheckedChange(!checked) },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = onCheckedChange)
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = checked, onCheckedChange = onCheckedChange)
            Text(label)
        }
    }
}

