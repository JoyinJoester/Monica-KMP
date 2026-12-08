package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import com.monicapass.kmp.ui.components.MonicaSlider as Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordGeneratorPolicy

import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordGeneratorDialog(
    policy: PasswordGeneratorPolicy,
    onPolicyChange: (PasswordGeneratorPolicy) -> Unit,
    onDismiss: () -> Unit,
    onGenerate: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.generate_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.length, policy.length))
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
        confirmButton = { Button(onClick = onGenerate) { Text(stringResource(Res.string.generator_generate_current)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun GeneratorOption(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label)
    }
}

