package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.AndroidBackupFormat
import com.monicapass.kmp.exchange.TransferFormat
import com.monicapass.kmp.exchange.TransferFormat.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TransferPasswordDialog(
    state: VaultAppState, format: TransferFormat, title: String, protection: AndroidBackupFormat?,
    onDismiss: () -> Unit, onConfirm: (String, Boolean) -> Unit,
) {
    val exporting = format in TransferFormat.exports
    val kdbx = format == KDBX || format == EXPORT_KDBX
    val filePassword = !exporting || kdbx || format == BITWARDEN_JSON_ENCRYPTED || format == ZIP_BACKUP && protection != null
    var master by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var useKey by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val mismatch = exporting && filePassword && confirmation != password
    val valid = if (exporting) master.isNotEmpty() && (!filePassword || (!mismatch && (password.isNotBlank() || useKey)))
        else !kdbx || password.isNotEmpty() || useKey
    AlertDialog(
        modifier = Modifier.testTag("transfer-password"), onDismissRequest = onDismiss, shape = DesktopExpressive.dialog,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (exporting) {
                    OutlinedTextField(master, { master = it; failed = false }, enabled = !verifying, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("transfer-master"), visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(Res.string.master_password)) }, isError = failed)
                    if (failed) Text(stringResource(Res.string.ime_unlock_error), color = MaterialTheme.colorScheme.error)
                }
                if (filePassword) {
                    OutlinedTextField(password, { password = it }, enabled = !verifying, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("transfer-file-password"), visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(if (exporting || kdbx) Res.string.bw_json_file_password else Res.string.webdav_password_optional)) })
                    if (exporting) {
                        OutlinedTextField(confirmation, { confirmation = it }, enabled = !verifying, singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("transfer-file-confirm"), visualTransformation = PasswordVisualTransformation(),
                            label = { Text(stringResource(Res.string.zip_backup_password_confirm_label)) }, isError = mismatch && confirmation.isNotEmpty())
                        if (mismatch && confirmation.isNotEmpty()) Text(stringResource(Res.string.password_mismatch), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (format == KDBX) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(useKey, enabled = !verifying, role = Role.Checkbox) { useKey = it },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Checkbox(useKey, null)
                        Text(stringResource(Res.string.db_compare_key_file))
                    }
                }
            }
        },
        confirmButton = {
            Button(modifier = Modifier.testTag("transfer-continue"), enabled = valid && !verifying, onClick = {
                verifying = true
                scope.launch {
                    try {
                        val verified = !exporting || state.verifyOperationPassword(master)
                        currentCoroutineContext().ensureActive()
                        if (verified && state.isUnlocked) onConfirm(password, useKey) else failed = true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally { verifying = false }
                }
            }) { Text(stringResource(Res.string.continue_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun GoogleTransferDialog(pages: List<String>, onDismiss: () -> Unit) {
    var index by remember(pages) { mutableIntStateOf(0) }
    var image by remember(index) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(index) { mutableStateOf(false) }
    LaunchedEffect(index) {
        try {
            image = withContext(Dispatchers.Default) {
                val bytes = renderQrCodePng(pages[index], 800)
                try { requireNotNull(decodeImageBitmap(bytes)) } finally { bytes.fill(0) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { failed = true }
    }
    AlertDialog(onDismissRequest = onDismiss, shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.google_otp_qr)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                    val current = image
                    when {
                        current != null -> Image(current, null, Modifier.fillMaxSize())
                        failed -> Text(stringResource(Res.string.export_data_error))
                        else -> CircularProgressIndicator()
                    }
                }
                if (pages.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ index-- }, enabled = index > 0) { Text(stringResource(Res.string.previous)) }
                    Text((index + 1).toString() + " / " + pages.size)
                    TextButton({ index++ }, enabled = index < pages.lastIndex) { Text(stringResource(Res.string.next)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
