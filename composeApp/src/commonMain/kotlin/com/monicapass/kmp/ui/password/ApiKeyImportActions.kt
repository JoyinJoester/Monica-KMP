package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ApiKeyImportActions(provider: String, url: String, secret: String, isCurrent: () -> Boolean) {
    val launch = LocalApiKeyLauncher.current ?: return
    if (secret.isBlank() || !isCurrent()) return
    var selected by remember(provider, url, secret) { mutableStateOf<ApiKeyTarget?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ApiKeyTarget.entries.forEach { target ->
            FilledTonalButton(
                onClick = { if (isCurrent()) selected = target },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("api_import_${target.name}"),
            ) {
                Icon(MonicaIcons.Navigation.forward, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.api_import_into, target.label))
            }
        }
    }
    val target = selected ?: return
    key(target, provider, url, secret) {
        ApiImportDialog(target, provider, url, onDismiss = { selected = null }) { protocol, name, address, model ->
            if (!isCurrent() || selected != target) return@ApiImportDialog false
            val opened = try {
                launch(apiImportUri(target, protocol, name, address, model, secret))
            } catch (_: Exception) {
                // Desktop exceptions can include the entire URL, including the key.
                false
            }
            if (opened) selected = null
            opened
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ApiImportDialog(
    target: ApiKeyTarget, provider: String, url: String, onDismiss: () -> Unit,
    onImport: (ModelProtocol, String, String, String) -> Boolean,
) {
    var protocol by remember { mutableStateOf(suggestedProtocol(target, url, provider)) }
    var name by remember { mutableStateOf(provider) }
    var address by remember { mutableStateOf(suggestedApiBase(url, target, protocol)) }
    var model by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    val validAddress = remember(address) { validApiBase(address.trim()) }
    val ccSwitch = target == ApiKeyTarget.CC_SWITCH
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.api_import_into, target.label)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.api_import_disclosure, target.label))
                Text(stringResource(Res.string.px_protocol), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    maxItemsInEachRow = if (ccSwitch) 3 else 2,
                ) {
                    ModelProtocol.entries.filter { !ccSwitch || it.ccApp != null }.forEach { option ->
                        FilterChip(
                            selected = option == protocol,
                            onClick = {
                                if (address == suggestedApiBase(url, target, protocol)) {
                                    address = suggestedApiBase(url, target, option)
                                }
                                protocol = option
                            },
                            label = { Text(if (ccSwitch) option.ccApp.orEmpty().replaceFirstChar { it.uppercase() } else option.label) },
                            modifier = Modifier.testTag("api_protocol_${option.name}"),
                        )
                    }
                }
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(Res.string.migration_content_block_provider)) })
                OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().testTag("api_import_base"),
                    label = { Text(stringResource(Res.string.mdbx_pc_token_endpoint)) },
                    isError = !validAddress && address.isNotBlank(), singleLine = true)
                if (!validAddress) {
                    Text(stringResource(Res.string.api_import_url_error), style = MaterialTheme.typography.bodySmall,
                        color = if (address.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth().testTag("api_import_model"), singleLine = true,
                    label = { Text(stringResource(Res.string.api_import_model)) })
                if (failed) Text(stringResource(Res.string.api_import_unavailable, target.label),
                    Modifier.testTag("api_import_error"), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = { failed = !onImport(protocol, name.trim(), address.trim(), model.trim()) },
                enabled = validAddress && name.isNotBlank(), shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("api_import_confirm")) {
                Text(stringResource(Res.string.import_data_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("api_import_cancel")) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
