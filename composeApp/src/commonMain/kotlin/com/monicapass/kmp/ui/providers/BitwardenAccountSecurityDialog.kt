package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.ui.screens.MasterPasswordInput
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.delay

@Composable
internal fun BitwardenAccountSecurityDialog(state: ProviderWorkspaceState, kind: BitwardenAccountSecurityKind, onDismiss: () -> Unit) {
    var current by remember { mutableStateOf(TextFieldValue()) }
    var next by remember { mutableStateOf(TextFieldValue()) }
    var confirmation by remember { mutableStateOf(TextFieldValue()) }
    var currentVisible by remember { mutableStateOf(false) }
    var nextVisible by remember { mutableStateOf(false) }
    var confirmationVisible by remember { mutableStateOf(false) }
    var typedEmail by remember { mutableStateOf("") }
    var reviewed by remember { mutableStateOf(false) }
    var type by remember { mutableIntStateOf(state.bitwardenView?.account?.passwordVerification?.kdf ?: 0) }
    var iterations by remember { mutableStateOf(if (type == 0) "600000" else "3") }
    var memory by remember { mutableStateOf("64") }
    var parallelism by remember { mutableStateOf("4") }
    var strong by remember { mutableStateOf(false) }
    LaunchedEffect(next.text) { strong = false; delay(150); strong = bitwardenNewPasswordAllowed(next.text) }
    val kdf = BitwardenKdfSettings(type, iterations.toIntOrNull() ?: 0, if (type == 1) memory.toIntOrNull() else null, if (type == 1) parallelism.toIntOrNull() else null)
    val kdfValid = if (type == 0) kdf.iterations in 600_000..2_000_000 else kdf.iterations in 2..10 && kdf.memoryMiB in 16..64 && kdf.parallelism in 1..16
    val permitted = state.accountSecurityAvailable && !state.busy && reviewed && current.text.isNotBlank() && current.composition == null && when (kind) {
        BitwardenAccountSecurityKind.PASSWORD -> strong && next.text == confirmation.text && next.text != current.text && next.composition == null && confirmation.composition == null
        BitwardenAccountSecurityKind.KDF -> kdfValid
        BitwardenAccountSecurityKind.DELETE -> typedEmail == state.bitwardenView?.account?.email
    }
    fun clear() { current = TextFieldValue(); next = TextFieldValue(); confirmation = TextFieldValue(); currentVisible = false; nextVisible = false; confirmationVisible = false }
    fun dismiss() { clear(); state.cancelProtectedOperation(); onDismiss() }
    fun submit() {
        if (!permitted) return
        val password = current.text
        val action = when (kind) {
            BitwardenAccountSecurityKind.PASSWORD -> BitwardenAccountSecurityAction.Password(next.text, confirmation.text)
            BitwardenAccountSecurityKind.KDF -> BitwardenAccountSecurityAction.Kdf(kdf)
            BitwardenAccountSecurityKind.DELETE -> BitwardenAccountSecurityAction.Delete(typedEmail)
        }
        clear(); reviewed = false
        state.changeBitwardenAccountSecurity(password, action, onDismiss)
    }
    DisposableEffect(Unit) { onDispose { clear() } }
    LaunchedEffect(state.busy, state.writeFrozen) { if (!state.busy && state.writeFrozen) { clear(); onDismiss() } }
    val policy = remember { VaultPasswordEnterPolicy() }
    AlertDialog(
        onDismissRequest = ::dismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(when (kind) {
            BitwardenAccountSecurityKind.PASSWORD -> Res.string.providers_account_password
            BitwardenAccountSecurityKind.KDF -> Res.string.providers_account_kdf
            BitwardenAccountSecurityKind.DELETE -> Res.string.providers_account_delete
        })) },
        text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BitwardenSensitiveFocusEffect(::dismiss)
            Text(state.bitwardenView?.account?.email.orEmpty(), style = MaterialTheme.typography.titleSmall)
            Text(state.bitwardenView?.account?.vaultUrl.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(Res.string.providers_account_recovery_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (kind == BitwardenAccountSecurityKind.DELETE) Text(stringResource(Res.string.providers_account_delete_note), color = MaterialTheme.colorScheme.error)
            MasterPasswordInput(current, { value, _ -> current = value }, stringResource(Res.string.providers_bitwarden_master_password), !state.busy,
                currentVisible, { currentVisible = !currentVisible }, ::submit, policy, Modifier.testTag("provider-account-current-password"))
            if (kind == BitwardenAccountSecurityKind.PASSWORD) {
                MasterPasswordInput(next, { value, _ -> next = value }, stringResource(Res.string.providers_account_new_password), !state.busy,
                    nextVisible, { nextVisible = !nextVisible }, ::submit, policy, Modifier.testTag("provider-account-new-password"))
                MasterPasswordInput(confirmation, { value, _ -> confirmation = value }, stringResource(Res.string.providers_account_confirm_password), !state.busy,
                    confirmationVisible, { confirmationVisible = !confirmationVisible }, ::submit, policy, Modifier.testTag("provider-account-confirm-password"))
                Text(stringResource(Res.string.providers_account_password_strength), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (kind == BitwardenAccountSecurityKind.KDF) {
                Text(stringResource(Res.string.providers_account_algorithm), style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { RadioButton(type == 0, { type = 0; iterations = "600000" }, enabled = !state.busy); Text("PBKDF2-SHA256") }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { RadioButton(type == 1, { type = 1; iterations = "3" }, enabled = !state.busy); Text("Argon2id") }
                OutlinedTextField(iterations, { value -> iterations = value.take(7).filter(Char::isDigit) }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, enabled = !state.busy, label = { Text(stringResource(Res.string.providers_account_iterations)) })
                if (type == 1) {
                    OutlinedTextField(memory, { value -> memory = value.take(3).filter(Char::isDigit) }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, enabled = !state.busy, label = { Text(stringResource(Res.string.providers_account_memory)) })
                    OutlinedTextField(parallelism, { value -> parallelism = value.take(2).filter(Char::isDigit) }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, enabled = !state.busy, label = { Text(stringResource(Res.string.providers_account_parallelism)) })
                }
            }
            if (kind == BitwardenAccountSecurityKind.DELETE) OutlinedTextField(typedEmail, { typedEmail = it }, Modifier.fillMaxWidth().testTag("provider-account-delete-email"), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, enabled = !state.busy,
                label = { Text(stringResource(Res.string.providers_account_delete_identity)) })
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(reviewed, { reviewed = it }, enabled = !state.busy, modifier = Modifier.testTag("provider-account-reviewed"))
                Text(stringResource(Res.string.providers_account_review), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.problem != null) Text(stringResource(Res.string.providers_error_failed), color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = {
            Button(
                onClick = ::submit,
                enabled = permitted,
                colors = if (kind == BitwardenAccountSecurityKind.DELETE) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
                modifier = Modifier.testTag("provider-account-submit"),
            ) { Text(stringResource(Res.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = ::dismiss, modifier = Modifier.testTag("provider-account-cancel")) { Text(stringResource(Res.string.providers_cancel)) } },
    )
}
