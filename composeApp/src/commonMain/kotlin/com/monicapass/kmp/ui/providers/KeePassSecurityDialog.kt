package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.FormChoiceRow
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.OptionsDisclosure
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.ProviderProblem
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
private fun SecurityPassword(label: String, tag: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    ExpressiveFormField(value, change, Modifier.fillMaxWidth().testTag(tag), enabled = enabled,
        label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(16.dp),
        visualTransformation = PasswordVisualTransformation())
}

@Composable
private fun KeyFileButton(state: ProviderWorkspaceState, key: ByteArray?, select: (ByteArray) -> Unit) {
    FilledTonalButton(onClick = { state.chooseKeyFile { select(it.bytes) } }, enabled = !state.busy) {
        Text(stringResource(if (key == null) Res.string.local_keepass_select_key_file else Res.string.db_compare_key_selected))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun KeePassSecurityDialog(state: ProviderWorkspaceState, ws: NativeKeePassWorkspace, close: () -> Unit) {
    val original = ws.security ?: return
    var password by remember { mutableStateOf("") }
    var currentFile by remember { mutableStateOf<ByteArray?>(null) }
    var changeKey by remember { mutableStateOf(false) }
    var newPassword by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var useFile by remember { mutableStateOf(original.hasKeyFile) }
    var newFile by remember { mutableStateOf<ByteArray?>(null) }
    DisposableEffect(currentFile) { val bytes = currentFile; onDispose { bytes?.fill(0) } }
    DisposableEffect(newFile) { val bytes = newFile; onDispose { bytes?.fill(0) } }
    var cipher by remember { mutableStateOf(original.cipher) }
    var kdf by remember { mutableStateOf(original.kdf) }
    var rounds by remember(kdf) { mutableStateOf(when {
        kdf == original.kdf -> original.rounds.toString()
        kdf == KeePassKdf.AES -> "1000000"
        else -> "3"
    }) }
    val originalMemory = (original.memoryBytes / 1048576.0).toString().removeSuffix(".0")
    var memory by remember { mutableStateOf(if (original.memoryBytes == 0L) "64" else originalMemory) }
    var lanes by remember { mutableStateOf(if (original.parallelism == 0) "2" else original.parallelism.toString()) }
    val argon = kdf != KeePassKdf.AES
    val bytes = if (memory == originalMemory) original.memoryBytes else (memory.toIntOrNull() ?: 0) * 1048576L
    val settings = original.copy(cipher = cipher, kdf = kdf, rounds = rounds.toIntOrNull() ?: 0,
        memoryBytes = if (argon) bytes else 0L, parallelism = if (argon) lanes.toIntOrNull() ?: 0 else 0)
    val validKey = !changeKey || newPassword == repeated && (newPassword.isNotEmpty() || useFile) &&
        (!useFile || newFile?.size in 1..1048576)
    val ready = !state.busy && (!original.hasKeyFile || currentFile?.size in 1..1048576) && validKey &&
        settings.valid && (settings != original || changeKey)
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!state.busy) close() }, shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerLow,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MonicaMorphingMedallion(
                    icon = MonicaIcons.Field.security, active = changeKey,
                    idlePolygon = MaterialShapes.Cookie9Sided, activePolygon = MaterialShapes.Circle,
                    containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                    size = 52.dp, iconSize = 24.dp, rotationDegrees = 0f,
                )
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.local_keepass_security_options), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold)
                    Text(state.activeName + " · KDBX " + original.version, style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, maxLines = 2)
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 550.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (original.hasPassword) SecurityPassword(stringResource(Res.string.current_password), "kp-current", password, !state.busy) { password = it }
                if (original.hasKeyFile) KeyFileButton(state, currentFile) { currentFile = it }
                Surface(shape = RoundedCornerShape(22.dp), color = colors.surfaceContainerLowest) {
                    Column(Modifier.monicaContentSizeMotion().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        EntryOptionSwitch(stringResource(Res.string.kp_replace_key), changeKey) { changeKey = it }
                        if (changeKey) {
                            ConnectedFieldGroup({
                                SecurityPassword(stringResource(Res.string.new_password), "kp-new", newPassword, !state.busy) { newPassword = it }
                            }, {
                                SecurityPassword(stringResource(Res.string.confirm_new_password), "kp-repeat", repeated, !state.busy) { repeated = it }
                            })
                            if (repeated.isNotEmpty() && repeated != newPassword) Text(stringResource(Res.string.db_compare_password_mismatch), color = colors.error)
                            EntryOptionSwitch(stringResource(Res.string.local_keepass_use_key_file), useFile) { useFile = it }
                            if (useFile) KeyFileButton(state, newFile) { newFile = it }
                            Text(stringResource(Res.string.kp_replace_note), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OptionsDisclosure(
                    title = stringResource(Res.string.local_keepass_advanced_crypto_options),
                    icon = MonicaIcons.Settings.tune,
                    modifier = Modifier.testTag("kp-crypto-options"),
                    summary = cipher.label + " · " + kdf.label,
                    hasError = !settings.valid,
                ) {
                    ConnectedFieldGroup({
                        FormChoiceRow(stringResource(Res.string.local_keepass_cipher_algorithm),
                            KeePassCipher.entries.map { it.name to it.label }, cipher.name) { cipher = KeePassCipher.valueOf(it) }
                    }, {
                        if (original.version == 4) {
                            FormChoiceRow(stringResource(Res.string.local_keepass_kdf_algorithm),
                                KeePassKdf.entries.map { it.name to it.label }, kdf.name) { kdf = KeePassKdf.valueOf(it) }
                        } else Text(kdf.label)
                    })
                    val range = if (argon) " (1–32)" else " (1–20000000)"
                    val roundsField: @Composable () -> Unit = {
                        EntryOptionText(stringResource(Res.string.local_keepass_transform_rounds) + range, rounds) { rounds = it }
                    }
                    if (argon) {
                        ConnectedFieldGroup(roundsField, {
                            EntryOptionText(stringResource(Res.string.local_keepass_kdf_memory_mb) + " (1–256)", memory) { memory = it }
                        }, {
                            EntryOptionText(stringResource(Res.string.local_keepass_kdf_parallelism) + " (1–16)", lanes) { lanes = it }
                        })
                    } else roundsField()
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.problem?.let { Text(stringResource(when (it) {
                    ProviderProblem.AUTHENTICATION -> Res.string.providers_error_auth
                    ProviderProblem.CONFLICT -> Res.string.db_compare_problem_changed
                    ProviderProblem.UNCERTAIN -> Res.string.providers_error_uncertain
                    else -> Res.string.providers_error_failed
                }), color = colors.error) }
            }
        },
        confirmButton = {
            Button(enabled = ready, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("kp-security-save"), onClick = {
                val current = KdbxCredentials(password.takeIf { original.hasPassword }, currentFile?.copyOf())
                val replacement = if (!changeKey) null else KdbxCredentials(newPassword.ifEmpty { null }, newFile?.takeIf { useFile }?.copyOf())
                state.mutateKeePass({ session ->
                    try { session.updateSecurity(ws.revision, current, replacement, settings) }
                    finally { current.keyFileBytes?.fill(0); replacement?.keyFileBytes?.fill(0) }
                }, onSaved = close)
            }) { Text(stringResource(Res.string.providers_save)) }
        },
        dismissButton = { TextButton(enabled = !state.busy, onClick = close) { Text(stringResource(Res.string.providers_cancel)) } },
    )
}
