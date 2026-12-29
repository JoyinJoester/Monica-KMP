package com.monicapass.kmp.extensions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.ExtensionHost
import com.monicapass.kmp.ui.WalletPreset
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import java.io.File

internal class DesktopExtensions(
    directory: File,
    private val files: ExchangeFileGateway,
    private val runner: ScriptRunner = ScriptRunner(System.getProperty("compose.application.resources.dir")?.let(::File)),
) : ExtensionHost {
    private val store = ExtensionStore(directory)

    @Composable
    override fun WalletMenu(onApply: (WalletPreset) -> Unit) {
        var presets by remember { mutableStateOf(emptyList<WalletPreset>()) }
        LaunchedEffect(store) {
            presets = withContext(Dispatchers.IO) {
                try {
                    store.read().filter { it.enabled && it.manifest.declarative }.map { it.manifest.preset() }
                } catch (_: Exception) {
                    emptyList() // A broken catalog must leave the built-in card types available.
                }
            }
        }
        if (presets.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(Res.string.extensions_title), Modifier.padding(12.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            presets.forEach { preset ->
                MonicaDropdownMenuItem(text = { Text(preset.name) }, onClick = { onApply(preset) })
            }
        }
    }

    @Composable
    override fun Settings(state: VaultAppState) {
        if (state.isUnlocked) key(state.desktopSessionVersion) { Manager(state) }
    }

    @Composable
    private fun Manager(state: VaultAppState) {
        val scope = rememberCoroutineScope()
        var installed by remember { mutableStateOf<List<LocalExtension>?>(null) }
        var busy by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var pending by remember { mutableStateOf<LocalExtension?>(null) }
        var removing by remember { mutableStateOf<LocalExtension?>(null) }
        var tool by remember { mutableStateOf<LocalExtension?>(null) }
        val install = stringResource(Res.string.plugin_install)
        val remove = stringResource(Res.string.remove)

        fun perform(action: suspend () -> Unit) {
            if (busy) return
            busy = true
            failed = false
            scope.launch {
                try {
                    action()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                } finally {
                    busy = false
                }
            }
        }
        fun update(previous: LocalExtension?, next: LocalExtension?) = perform {
            installed = withContext(Dispatchers.IO) { store.update(previous, next) }
        }
        LaunchedEffect(store) { perform { installed = withContext(Dispatchers.IO) { store.read() } } }
        val ready = installed != null && !busy
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = ready, onClick = {
                perform {
                    val types = listOf(ExchangeFileType(install, listOf("monicaplugin", "json")))
                    val file = files.openBounded(types, PACKAGE_LIMIT) ?: return@perform
                    pending = withContext(Dispatchers.IO) { parseExtension(file.bytes) }
                }
            }) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(6.dp))
                Text(install)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) Text(stringResource(Res.string.plugin_invalid), color = MaterialTheme.colorScheme.error)
            if (installed?.isEmpty() == true) Text(stringResource(Res.string.plugin_empty))
            installed.orEmpty().forEach { item ->
                val manifest = item.manifest
                key(manifest.id) {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(manifest.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Switch(item.enabled, { update(item, item.copy(enabled = it)) }, enabled = ready,
                                    modifier = Modifier.semantics { contentDescription = manifest.name })
                                IconButton(onClick = { removing = item }, enabled = ready) {
                                    Icon(Icons.Default.Delete, remove)
                                }
                            }
                            Description(manifest)
                            if (!manifest.declarative) {
                                FilledTonalButton(onClick = { tool = item }, enabled = ready && item.enabled) {
                                    Text(stringResource(Res.string.plugin_run))
                                }
                            }
                        }
                    }
                }
            }
        }
        val candidate = pending ?: removing
        if (candidate != null) {
            val previous = installed?.find { it.manifest.id == candidate.manifest.id }
            val heading = when {
                removing != null -> remove
                previous != null -> stringResource(Res.string.plugin_replace)
                else -> install
            }
            val dismiss = { pending = null; removing = null }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(heading) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (previous != null && pending != null) {
                            val old = previous.manifest
                            Text(listOfNotNull(old.name, old.version, old.author).joinToString(" · ") + " →")
                        }
                        Text(candidate.manifest.name, style = MaterialTheme.typography.titleMedium)
                        Description(candidate.manifest)
                        if (candidate.manifest.declarative) Text(candidate.manifest.fields.joinToString { it.label })
                        if (pending != null) Text(stringResource(Res.string.plugin_unverified))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        update(previous, pending?.copy(enabled = previous?.enabled ?: true))
                        dismiss()
                    }) { Text(stringResource(Res.string.confirm)) }
                },
                dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } },
            )
        }
        tool?.let { item -> key(item.manifest.id) { RunDialog(state, item) { tool = null } } }
    }

    @Composable
    private fun Description(manifest: ExtensionManifest) {
        val runtime = when (manifest.runtime) {
            "lua54" -> "Lua 5.4"
            "luau" -> "Luau"
            else -> stringResource(Res.string.migration_wallet_wallet_membership_card)
        }
        Text(listOfNotNull(runtime, manifest.version, manifest.author, manifest.id).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(if (manifest.declarative) Res.string.plugin_preset else Res.string.plugin_access),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    @Composable
    private fun RunDialog(state: VaultAppState, item: LocalExtension, close: () -> Unit) {
        val session = state.desktopSessionVersion
        var input by remember { mutableStateOf("") }
        var tooLong by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf<String?>(null) }
        var failed by remember { mutableStateOf(false) }
        var running by remember { mutableStateOf<Job?>(null) }
        DisposableEffect(Unit) { onDispose { running?.cancel() } }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(item.manifest.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.plugin_access))
                    OutlinedTextField(input, {
                        tooLong = it.length > TEXT_LIMIT || it.encodeToByteArray().size > TEXT_LIMIT
                        if (!tooLong) input = it
                        result = null
                        failed = false
                    }, label = { Text(stringResource(Res.string.plugin_input)) }, maxLines = 5,
                        supportingText = {
                            if (tooLong) Text(stringResource(Res.string.plugin_input_limit, TEXT_LIMIT))
                            else Text("${input.encodeToByteArray().size} / $TEXT_LIMIT B")
                        },
                        isError = tooLong, enabled = running == null, modifier = Modifier.fillMaxWidth())
                    if (running != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(stringResource(Res.string.plugin_failed), color = MaterialTheme.colorScheme.error)
                    result?.let { text ->
                        Text(stringResource(Res.string.plugin_result), style = MaterialTheme.typography.labelLarge)
                        SelectionContainer { Text(text) }
                    }
                }
            },
            confirmButton = {
                Button(enabled = running == null && !tooLong, onClick = {
                    if (running != null || !state.isUnlocked || session != state.desktopSessionVersion) return@Button
                    failed = false
                    result = null
                    val text = input
                    val job = state.launchInSession {
                        try {
                            check(withContext(Dispatchers.IO) { item in store.read() })
                            val output = runner.run(item, text)
                            if (state.isUnlocked && session == state.desktopSessionVersion) result = output
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            running = null
                        }
                    }
                    running = job.takeIf { it.isActive }
                }) { Text(stringResource(Res.string.plugin_run)) }
            },
            dismissButton = { TextButton(onClick = close) { Text(stringResource(Res.string.close)) } },
        )
    }
}
