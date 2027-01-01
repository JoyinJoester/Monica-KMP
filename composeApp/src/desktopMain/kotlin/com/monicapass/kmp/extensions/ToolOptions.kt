package com.monicapass.kmp.extensions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ToolOptions(item: LocalExtension, catalog: ExtensionCatalog, close: () -> Unit) {
    var submitted by remember(item) { mutableStateOf(false) }
    val fields = remember(item) { item.manifest.form.filter { it.configurable } }
    var defaults by remember(item) { mutableStateOf(item.defaults) }
    var allowed by remember(item) { mutableStateOf(item.allowEntryPicker) }
    AlertDialog(
        onDismissRequest = { if (!catalog.busy) close() },
        title = { Text(item.manifest.name) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(item.manifest.id, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                if (item.manifest.requestsEntry) {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth().testTag("tool_permission")
                                .toggleable(allowed, item.enabled && !catalog.busy, Role.Switch) { allowed = it },
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(Res.string.plugin_allow_picker), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Switch(allowed, onCheckedChange = null, enabled = item.enabled && !catalog.busy)
                            }
                            Text(stringResource(Res.string.plugin_entry_access), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(Res.string.plugin_risk_excluded), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (fields.isNotEmpty()) {
                    Text(stringResource(Res.string.plugin_defaults), style = MaterialTheme.typography.titleSmall)
                    fields.forEach { field ->
                        ToolControl(field, defaults[field.id] ?: field.initialValue, enabled = !catalog.busy, rejected = false) { value ->
                            defaults = if (value == field.initialValue) defaults - field.id else defaults + (field.id to value)
                        }
                    }
                    TextButton(onClick = { defaults = emptyMap() }, enabled = defaults.isNotEmpty() && !catalog.busy) {
                        Text(stringResource(Res.string.plugin_reset))
                    }
                }
                if (catalog.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (submitted && catalog.problem != null) {
                    Text(stringResource(Res.string.plugin_save_failed), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(enabled = catalog.ready, onClick = {
                submitted = true
                catalog.update(item, item.copy(defaults = defaults, allowEntryPicker = allowed), saved = close)
            }) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !catalog.busy) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun EntryPicker(state: VaultAppState, onPick: (EntryPreview) -> Unit, close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val choices by remember(state) { derivedStateOf { state.entries.mapNotNull { EntryPreview.from(it) } } }
    val matches = remember(choices, query) {
        val term = query.trim()
        choices.filter { it.title.contains(term, ignoreCase = true) || it.host.contains(term, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(Res.string.plugin_pick_entry)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(query, { query = it.take(128) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(Res.string.search)) }, shape = MaterialTheme.shapes.extraLarge)
                if (matches.isEmpty()) Text(stringResource(Res.string.no_results))
                LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(matches) { entry ->
                        Surface(onClick = { onPick(entry) }, shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            PreviewFields(entry)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun PreviewFields(entry: EntryPreview) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(entry.title, style = MaterialTheme.typography.titleMedium)
        if (entry.host.isNotEmpty()) Text(entry.host, style = MaterialTheme.typography.bodyMedium)
    }
}
