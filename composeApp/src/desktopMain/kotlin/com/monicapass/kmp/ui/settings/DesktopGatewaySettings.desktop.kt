package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.DesktopCredentialGateway
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun DesktopGatewaySettings() {
    val binary = remember { DesktopCredentialGateway.executable() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var name by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    SettingsSectionCard("Monica CLI / MCP", stringResource(Res.string.desktop_source_help)) {
        if (binary == null) {
            Text(stringResource(Res.string.gateway_unavailable))
            return@SettingsSectionCard
        }
        DesktopSourceSettings(binary)
        HorizontalDivider()
        Text("MDBX · Issue MCP", style = MaterialTheme.typography.titleSmall)
        Text(stringResource(Res.string.gateway_summary))
        SelectionContainer { Text(binary.absolutePath, style = MaterialTheme.typography.bodySmall) }
        OutlinedButton(onClick = {
            error = runCatching { DesktopCredentialGateway.launchTerminal(binary) }.isFailure
        }) { Text(stringResource(Res.string.gateway_terminal)) }
        OutlinedTextField(name, { name = it.take(64); result = ""; error = false }, singleLine = true,
            enabled = !busy, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.gateway_grant)) })
        Button(enabled = !busy && DesktopCredentialGateway.grantName.matches(name), onClick = {
            val selected = name
            result = ""; error = false; busy = true
            scope.launch {
                try { result = runInterruptible(Dispatchers.IO) { DesktopCredentialGateway.preview(binary, selected) } }
                catch (c: CancellationException) { throw c }
                catch (_: Exception) { error = true }
                finally { busy = false }
            }
        }) { Text(stringResource(Res.string.gateway_preview)) }
        if (error) Text(stringResource(Res.string.gateway_error), color = MaterialTheme.colorScheme.error)
        if (result.isNotEmpty()) {
            SelectionContainer { Text(result, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = { clipboard.setText(AnnotatedString(result)) }) { Text(stringResource(Res.string.copy)) }
        }
    }
}
