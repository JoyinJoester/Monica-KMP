package com.monicapass.kmp.ui.recovery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.isDesktopUi
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MasterPasswordResetScreen(state: VaultAppState, onBack: () -> Unit, modifier: Modifier = Modifier, recoveryAnswers: Pair<String, String>? = null) {
    val recovered = recoveryAnswers != null
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val short = stringResource(Res.string.password_too_short)
    val mismatch = stringResource(Res.string.passwords_do_not_match)
    val failed = stringResource(Res.string.local_recovery_save_failed)
    val unsupported = stringResource(Res.string.error_password_contains_unsupported_characters)
    fun submit() {
        if (busy || success || next.isEmpty() || confirmation.isEmpty() || (!recovered && current.isEmpty())) return
        when {
            next.length < 3 -> error = short
            next != confirmation -> error = mismatch
            else -> {
                busy = true; error = null
                val oldValue = current; val newValue = next; val confirmationValue = confirmation
                scope.launch {
                    try {
                        val saved = if (recoveryAnswers != null) state.resetPasswordWithRecovery(recoveryAnswers.first, recoveryAnswers.second, newValue, confirmationValue)
                            else state.changeMasterPasswordConfirmed(oldValue, newValue, confirmationValue)
                        if (saved) { current = ""; next = ""; confirmation = ""; success = true }
                        else error = (if (recovered) state.accessError else state.operationError) ?: failed
                    } finally { busy = false }
                }
            }
        }
    }
    RecoveryPage(stringResource(Res.string.reset_password_title), busy, onBack, modifier, centeredTitle = false) {
        val desktop = isDesktopUi
        val description = stringResource(if (recovered) Res.string.reset_password_verified_description else Res.string.reset_password_description)
        if (desktop) {
            DesktopInlineBanner(
                icon = Icons.Default.Info,
                message = description,
                tone = DesktopBannerTone.INFO,
            )
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .3f)),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(description, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
            color = if (desktop) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface,
            border = if (desktop) desktopCardBorder() else null,
        ) {
            Column(Modifier.fillMaxWidth().padding(if (desktop) 22.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!recovered) {
                    RecoveryPasswordField(current, { current = it; error = null }, stringResource(Res.string.current_password), !busy, false, false, {}, { error = unsupported })
                    HorizontalDivider(color = if (desktop) desktopHairlineColor() else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                RecoveryPasswordField(next, { next = it; error = null }, stringResource(Res.string.new_password), !busy, next.isNotEmpty() && next.length < 3, false, {}, { error = unsupported })
                if (next.isNotEmpty() && next.length < 3) Text(short, Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                RecoveryPasswordField(confirmation, { confirmation = it; error = null }, stringResource(Res.string.confirm_new_password), !busy, confirmation.isNotEmpty() && confirmation != next, true, ::submit, { error = unsupported })
                if (confirmation.isNotEmpty() && confirmation != next) Text(mismatch, Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        error?.let { RecoveryError(it) }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = ::submit,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            enabled = !busy && !success && (recovered || current.isNotEmpty()) && next.isNotEmpty() && confirmation.isNotEmpty(),
        ) {
            if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
            Text(stringResource(Res.string.reset_password))
        }
    }
    if (success) AlertDialog(
        onDismissRequest = onBack,
        shape = DesktopExpressive.dialog,
        icon = { Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(Res.string.password_reset_success)) },
        text = { Text(stringResource(Res.string.password_reset_success_message)) },
        confirmButton = {
            Button(onClick = onBack, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.ok))
            }
        },
    )
}

@Composable
private fun RecoveryPasswordField(value: String, change: (String) -> Unit, label: String, enabled: Boolean, error: Boolean, last: Boolean, submit: () -> Unit, unsupported: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    OutlinedTextField(value, { input -> val filtered = input.filterNot(Char::isISOControl); change(filtered); if (filtered != input) unsupported() },
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(if (isDesktopUi) 14.dp else 12.dp),
        label = { Text(label, maxLines = 2, style = MaterialTheme.typography.bodySmall) },
        enabled = enabled, isError = error, singleLine = true, leadingIcon = { Icon(Icons.Default.VpnKey, null) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = if (last) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }, onDone = { submit() }))
}
