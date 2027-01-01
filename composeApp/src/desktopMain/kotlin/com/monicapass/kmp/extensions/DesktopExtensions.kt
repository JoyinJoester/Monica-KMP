package com.monicapass.kmp.extensions

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.settings.SecondarySettingsEmpty
import com.monicapass.kmp.ui.components.connectedRowShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.platform.PointerMenuPreview
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.ExtensionHost
import com.monicapass.kmp.ui.WalletPreset
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import java.io.File

private data class Installation(val item: LocalExtension, val bundled: Boolean)

internal class DesktopExtensions(
    directory: File,
    private val files: ExchangeFileGateway,
    private val runner: ScriptRunner = ScriptRunner(System.getProperty("compose.application.resources.dir")?.let(::File)),
) : ExtensionHost {
    private val store = ExtensionStore(directory)

    suspend fun wheelContent(): WheelContent = withContext(Dispatchers.IO) {
        try {
            val items = store.read()
            val runtimes = runner.availableRuntimes()
            WheelContent(
                tools = items.wheelTools(runtimes),
                theme = items.singleOrNull { it.themeApplied }?.manifest?.wheelTheme ?: WheelTheme(),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            WheelContent()
        }
    }

    @Composable
    fun WheelTool(state: VaultAppState, item: LocalExtension, close: () -> Unit) {
        if (state.isUnlocked && item.canRun && item.manifest.wheel != null) {
            key(state.desktopSessionVersion, item) { RunDialog(state, item, close = close) }
        }
    }

    @Composable
    override fun WalletMenu(onApply: (WalletPreset) -> Unit) {
        var presets by remember { mutableStateOf(emptyList<WalletPreset>()) }
        LaunchedEffect(store) {
            presets = withContext(Dispatchers.IO) {
                try {
                    store.read().filter { it.enabled && it.manifest.type == "wallet.template" }.map { it.manifest.preset() }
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
    private fun ExtensionSearch(query: String, onChange: (String) -> Unit) {
        TextField(
            value = query,
            onValueChange = { onChange(it.take(64)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = com.monicapass.kmp.ui.desktop.desktopFilledTextFieldColors(),
            leadingIcon = { Icon(MonicaIcons.Action.search, null) },
            placeholder = { Text(stringResource(Res.string.search)) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { onChange("") }) {
                    Icon(MonicaIcons.Action.clear, stringResource(Res.string.clear_search))
                }
            }),
        )
    }

    @Composable
    override fun Toolbox(state: VaultAppState, onManage: () -> Unit, onClose: () -> Unit) {
        val catalog = rememberExtensionCatalog(store, runner)
        var query by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf<LocalExtension?>(null) }
        var configure by remember { mutableStateOf<LocalExtension?>(null) }
        val scroll = rememberScrollState()
        selected?.let { tool ->
            RunDialog(state, tool, fromToolbox = true) {
                selected = null
                catalog.reload()
            }
            return
        }
        configure?.let { item ->
            ToolOptions(item, catalog) { configure = null }
            return
        }
        val tools = remember(catalog.items) {
            catalog.items.orEmpty().filter { it.enabled && !it.manifest.declarative }.sortedBy { it.manifest.name.lowercase() }
        }
        val matches = tools.filter { it.matches(query.trim()) }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(Res.string.plugin_toolbox)) },
            text = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CatalogStatus(catalog)
                    if (catalog.items != null && tools.isEmpty()) {
                        Text(stringResource(Res.string.plugin_tools_empty))
                    }
                    if (tools.isNotEmpty()) {
                        ExtensionSearch(query) { query = it }
                        Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (matches.isEmpty()) Text(stringResource(Res.string.no_results))
                            matches.forEachIndexed { index, item ->
                                val manifest = item.manifest
                                val supported = catalog.supports(manifest)
                                Surface(onClick = { if (item.canRun) selected = item else configure = item },
                                    enabled = catalog.ready && supported,
                                    shape = connectedRowShape(index == 0, index == matches.lastIndex),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        ExtensionMark(manifest.kind, item.canRun && supported)
                                        Column(Modifier.weight(1f)) {
                                            Text(manifest.name, style = MaterialTheme.typography.titleMedium)
                                            Text(manifest.id, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            RunBlocker(item, supported)
                                        }
                                        if (supported) Icon(if (item.canRun) MonicaIcons.Navigation.forward else MonicaIcons.Settings.tune,
                                            null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { FilledTonalButton(onClick = onManage) { Text(stringResource(Res.string.plugin_manage)) } },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(Res.string.close)) } },
        )
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun Manager(state: VaultAppState) {
        val catalog = rememberExtensionCatalog(store, runner)
        var query by remember { mutableStateOf("") }
        var filter by remember { mutableStateOf<Boolean?>(null) }
        var showIncluded by remember { mutableStateOf(false) }
        var pending by remember { mutableStateOf<Installation?>(null) }
        var reveal by remember { mutableStateOf<String?>(null) }
        val installedRow = remember { BringIntoViewRequester() }
        // The installed row can be new, or move when leaving a filtered list. Wait for its final layout.
        var placed by remember(reveal) { mutableStateOf(false) }
        LaunchedEffect(reveal, placed) {
            if (placed) {
                installedRow.bringIntoView()
                reveal = null
            }
        }
        var previewTheme by remember { mutableStateOf<LocalExtension?>(null) }
        var removing by remember { mutableStateOf<LocalExtension?>(null) }
        var options by remember { mutableStateOf<LocalExtension?>(null) }
        var tool by remember { mutableStateOf<LocalExtension?>(null) }
        val install = stringResource(Res.string.plugin_install)
        val remove = stringResource(Res.string.remove)
        val ready = catalog.ready
        val extensions = catalog.items.orEmpty()
        val suggestions = includedExtensions().filter { example -> extensions.none { it.manifest.id == example.id } }
        val keyword = query.trim()
        val visible = extensions.filter { (filter == null || filter == it.enabled) && it.matches(keyword) }
        fun chooseFile() = catalog.perform(Res.string.plugin_invalid) {
            val types = listOf(ExchangeFileType(install, listOf("monicaplugin", "json")))
            val file = files.openBounded(types, PACKAGE_LIMIT) ?: return@perform
            pending = Installation(withContext(Dispatchers.IO) { parseExtension(file.bytes) }, bundled = false)
        }
        val installAction: @Composable () -> Unit = {
            Button(enabled = ready, shapes = ButtonDefaults.shapes(), onClick = ::chooseFile) {
                Icon(Icons.Default.Add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(install)
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (extensions.isEmpty()) {
                if (catalog.items != null) {
                    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ExtensionMark(ExtensionKind.Tools, active = true)
                            Text(stringResource(Res.string.plugin_empty), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(Res.string.plugin_summary) + " · .monicaplugin / .json",
                                style = MaterialTheme.typography.bodyMedium)
                            installAction()
                        }
                    }
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= 480.dp * LocalDensity.current.fontScale) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.weight(1f)) { ExtensionSearch(query) { query = it } }
                            installAction()
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            installAction()
                            ExtensionSearch(query) { query = it }
                        }
                    }
                }
                val enabledCount = extensions.count { it.enabled }
                val filters: @Composable () -> Unit = {
                    StatusFilter(extensions.size, enabledCount, filter) { filter = it }
                }
                val catalogActions: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (suggestions.isNotEmpty()) {
                            TextButton(onClick = { showIncluded = !showIncluded }, modifier = Modifier.weight(1f, fill = false)) {
                                Text(stringResource(Res.string.plugin_included), Modifier.weight(1f, fill = false))
                                Icon(if (showIncluded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
                            }
                        }
                        IconButton(onClick = catalog::reload, enabled = ready) {
                            Icon(MonicaIcons.Action.refresh, stringResource(Res.string.refresh))
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= 550.dp * LocalDensity.current.fontScale) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.weight(1f)) { filters() }
                            Box(Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * .36f)) { catalogActions() }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                            filters()
                            catalogActions()
                        }
                    }
                }
            }
            CatalogStatus(catalog)
            if (catalog.items != null && (extensions.isEmpty() || showIncluded)) {
                IncludedList(suggestions, ready) { example ->
                    catalog.perform(Res.string.plugin_invalid) {
                        pending = Installation(withContext(Dispatchers.IO) { example.load() }, bundled = true)
                    }
                }
            }
            if (extensions.isNotEmpty() && visible.isEmpty()) {
                SecondarySettingsEmpty(stringResource(Res.string.no_results), icon = MonicaIcons.Action.search)
                TextButton(onClick = { query = ""; filter = null }) { Text(stringResource(Res.string.clear_search)) }
            }
            val shortcuts = extensions.wheelTools(catalog.runtimes)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                visible.forEachIndexed { index, item ->
                    key(item.manifest.id) {
                        ExtensionCard(
                            item = item,
                            modifier = if (reveal == item.manifest.id) {
                                Modifier.bringIntoViewRequester(installedRow).onGloballyPositioned { placed = true }
                            } else Modifier,
                            ready = ready,
                            supported = catalog.supports(item.manifest),
                            shortcut = item in shortcuts,
                            first = index == 0,
                            last = index == visible.lastIndex,
                            onEnabledChange = { enabled ->
                                catalog.update(item, item.copy(enabled = enabled, allowEntryPicker = false, themeApplied = false))
                            },
                            onRun = { tool = item },
                            onOptions = { options = item },
                            onRevoke = { catalog.update(item, item.copy(allowEntryPicker = false)) },
                            onPreview = { previewTheme = item },
                            onRemove = { removing = item },
                        )
                    }
                }
            }
        }
        previewTheme?.let { item ->
            AlertDialog(
                onDismissRequest = { previewTheme = null },
                title = { Text(item.manifest.name) },
                text = { PointerMenuPreview(requireNotNull(item.manifest.wheelTheme)) },
                confirmButton = {
                    Button(enabled = ready && item.enabled, onClick = {
                        catalog.update(item, item.copy(themeApplied = !item.themeApplied))
                        previewTheme = null
                    }) { Text(stringResource(if (item.themeApplied) Res.string.plugin_reset else Res.string.global_fill_apply)) }
                },
                dismissButton = { TextButton(onClick = { previewTheme = null }) { Text(stringResource(Res.string.cancel)) } },
            )
        }
        val installation = pending
        val candidate = installation?.item ?: removing
        if (candidate != null) {
            val previous = extensions.find { it.manifest.id == candidate.manifest.id }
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
                            if (previous.allowEntryPicker || previous.defaults.isNotEmpty() || previous.themeApplied) {
                                Text(stringResource(Res.string.plugin_replace_reset), color = MaterialTheme.colorScheme.error)
                            }
                            val old = previous.manifest
                            Text(listOfNotNull(old.name, old.version, old.author).joinToString(" · ") + " →")
                        }
                        Text(candidate.manifest.name, style = MaterialTheme.typography.titleMedium)
                        val manifest = candidate.manifest
                        Text(listOfNotNull(manifest.typeLabel(), manifest.version, manifest.author, manifest.id).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (installation != null) {
                            ExtensionPermissions(candidate, installing = true, previous = previous)
                        }
                        if (pending != null) candidate.manifest.wheelTheme?.let { PointerMenuPreview(it) }
                        if (candidate.manifest.fields.isNotEmpty()) Text(candidate.manifest.fields.joinToString { it.label })
                        if (candidate.manifest.form.isNotEmpty()) Text(candidate.manifest.form.joinToString { it.label })
                        if (installation != null) {
                            if (!catalog.supports(candidate.manifest)) RunBlocker(candidate, supported = false)
                            if (installation.bundled) {
                                Text(stringResource(Res.string.plugin_included), color = MaterialTheme.colorScheme.primary)
                            } else {
                                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer) {
                                    Text(stringResource(Res.string.plugin_unverified), Modifier.padding(14.dp),
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(enabled = ready, onClick = {
                        catalog.update(previous, installation?.item?.copy(enabled = previous?.enabled ?: true)) {
                            if (installation != null) {
                                reveal = candidate.manifest.id
                                query = ""
                                filter = null
                                showIncluded = false
                            }
                        }
                        dismiss()
                    }) { Text(stringResource(Res.string.confirm)) }
                },
                dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } },
            )
        }
        options?.let { item ->
            ToolOptions(item, catalog) { options = null }
        }
        tool?.let { item -> key(item.manifest.id) { RunDialog(state, item) { tool = null } } }
    }

    @Composable
    private fun ToolResult(text: String, state: VaultAppState, session: Long, current: () -> Boolean) {
        val clipboard = LocalSensitiveClipboard.current
        val scope = rememberCoroutineScope()
        var copied by remember(text) { mutableStateOf<Boolean?>(null) }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.plugin_result), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    if (text.isNotEmpty()) IconButton(onClick = {
                        scope.launch {
                            copied = try {
                                clipboard.copySensitiveIfCurrent(text) {
                                    state.isUnlocked && state.desktopSessionVersion == session && current()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) { false }
                        }
                    }) { Icon(if (copied == true) MonicaIcons.Action.check else MonicaIcons.Action.copy, stringResource(Res.string.copy)) }
                }
                if (text.isEmpty()) Text(stringResource(Res.string.plugin_no_output))
                else SelectionContainer { Text(text) }
                if (copied == false) Text(stringResource(Res.string.plugin_copy_failed), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    @Composable
    private fun RunDialog(state: VaultAppState, item: LocalExtension, fromToolbox: Boolean = false, close: () -> Unit) {
        val session = state.desktopSessionVersion
        val needsEntry = item.manifest.requestsEntry
        val legacy = item.manifest.form.isEmpty() && !needsEntry
        var picking by remember { mutableStateOf(false) }
        var preview by remember { mutableStateOf<EntryPreview?>(null) }
        val fields = if (legacy) listOf(ToolField("input", stringResource(Res.string.plugin_input))) else item.manifest.form
        var values by remember { mutableStateOf(if (legacy) mapOf("input" to "") else item.initialValues()) }
        val bytes = fields.inputBytes(values, preview)
        var rejectedFields by remember { mutableStateOf(emptySet<String>()) }
        val tooLong = rejectedFields.isNotEmpty() || bytes > TEXT_LIMIT
        val incomplete = (needsEntry && preview == null) || fields.any { !it.accepts(values.getValue(it.id)) }
        val scroll = rememberScrollState()
        var result by remember { mutableStateOf<String?>(null) }
        var failed by remember { mutableStateOf(false) }
        var running by remember { mutableStateOf<Job?>(null) }
        DisposableEffect(Unit) { onDispose { running?.cancel() } }
        LaunchedEffect(result, failed, scroll.maxValue) {
            if (result != null || failed) scroll.scrollTo(scroll.maxValue)
        }
        if (picking) {
            EntryPicker(state, onPick = {
                preview = it
                result = null
                failed = false
                picking = false
            }, close = { picking = false })
            return
        }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(item.manifest.name) },
            text = {
                Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!needsEntry) {
                        Text(stringResource(Res.string.plugin_access), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    fields.forEach { field ->
                        ToolControl(field, values.getValue(field.id), running == null, field.id in rejectedFields) { value ->
                            // Losing focus can re-emit the old text after a rejected paste.
                            if (value == values.getValue(field.id)) return@ToolControl
                            // Reject huge pastes atomically. Never run a truncated prefix or a stale value.
                            if (value.length > TEXT_LIMIT) {
                                rejectedFields = rejectedFields + field.id
                            } else {
                                if (field.id in rejectedFields) rejectedFields = rejectedFields - field.id
                                values = values + (field.id to value)
                            }
                            result = null
                            failed = false
                        }
                    }
                    if (needsEntry) {
                        HorizontalDivider()
                        Text(item.manifest.id, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(Res.string.plugin_entry_access), style = MaterialTheme.typography.bodyMedium)
                        preview?.let {
                            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                                PreviewFields(it)
                            }
                        }
                        OutlinedButton(onClick = { picking = true }, enabled = running == null, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(Res.string.plugin_pick_entry))
                        }
                    }
                    if (tooLong) {
                        Text(stringResource(Res.string.plugin_input_limit, TEXT_LIMIT), color = MaterialTheme.colorScheme.error)
                    } else {
                        Text("$bytes / $TEXT_LIMIT B", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (running != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(stringResource(Res.string.plugin_failed), color = MaterialTheme.colorScheme.error)
                    result?.let { text ->
                        ToolResult(text, state, session) { result == text }
                    }
                }
            },
            confirmButton = {
                Button(enabled = running == null && !tooLong && !incomplete, onClick = {
                    if (running != null || !state.isUnlocked || session != state.desktopSessionVersion) return@Button
                    failed = false
                    result = null
                    val submitted = values
                    val selection = preview
                    preview = null
                    val job = state.launchInSession {
                        try {
                            suspend fun checkAccess() {
                                check(withContext(Dispatchers.IO) { item in store.read() })
                                check(state.isUnlocked && session == state.desktopSessionVersion)
                                check(selection == null || selection.isCurrent(state.entries))
                            }
                            checkAccess()
                            val output = if (legacy) {
                                runner.run(item, submitted.getValue("input"))
                            } else {
                                runner.run(item, values = submitted, preview = selection)
                            }
                            checkAccess()
                            result = output
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            running = null
                        }
                    }
                    running = job.takeIf { it.isActive }
                }) { Text(stringResource(if (needsEntry) Res.string.plugin_share_once else Res.string.plugin_run)) }
            },
            dismissButton = {
                TextButton(onClick = close) { Text(stringResource(if (fromToolbox) Res.string.back else Res.string.close)) }
            },
        )
    }
}
