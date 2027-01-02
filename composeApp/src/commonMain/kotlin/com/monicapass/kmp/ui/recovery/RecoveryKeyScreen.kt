package com.monicapass.kmp.ui.recovery

import org.jetbrains.compose.resources.StringResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.platform.LocalAppResumed
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun RecoveryKeySetupScreen(state: VaultAppState, onBack: () -> Unit, modifier: Modifier) {
    if (!state.isUnlocked || !LocalAppResumed.current) return
    val pending = remember(state) { state.generateRecoveryKey() } ?: return
    var confirmation by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<StringResource?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val title = if (state.hasRecoveryKey) Res.string.local_recovery_key_replace else Res.string.local_recovery_key_setup
    RecoveryPage(stringResource(title), busy, onBack, modifier) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(Res.string.local_recovery_key_hint), style = MaterialTheme.typography.bodyLarge)
                SelectionContainer {
                    Text(pending.code, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        SecretField(confirmation, stringResource(Res.string.local_recovery_key_input), !busy) { confirmation = it; failure = null }
        SecretField(password, stringResource(Res.string.master_password), !busy) { password = it; failure = null }
        failure?.let { RecoveryError(stringResource(it)) }
        Button(onClick = {
            busy = true
            scope.launch {
                try {
                    failure = state.activateRecoveryKey(pending, confirmation, password)
                    if (failure == null) onBack()
                } finally {
                    password = ""
                    busy = false
                }
            }
        }, enabled = !busy && password.isNotEmpty() && confirmation.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(Res.string.save))
        }
    }
}

@Composable
internal fun RecoveryKeyVerificationScreen(state: VaultAppState, onBack: () -> Unit, onVerified: (String) -> Unit, modifier: Modifier) {
    var code by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    RecoveryPage(stringResource(Res.string.local_recovery_key), busy, onBack, modifier) {
        SecretField(code, stringResource(Res.string.local_recovery_key_input), !busy) { code = it; failed = false }
        if (failed) RecoveryError(stringResource(Res.string.local_recovery_key_invalid))
        Button(onClick = {
            busy = true
            scope.launch {
                try {
                    if (state.verifyRecoveryAnswers(code, null)) onVerified(code) else failed = true
                } finally { busy = false }
            }
        }, enabled = !busy && code.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(Res.string.verify_identity))
        }
    }
}

@Composable
private fun SecretField(value: String, label: String, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) }, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(18.dp))
}
