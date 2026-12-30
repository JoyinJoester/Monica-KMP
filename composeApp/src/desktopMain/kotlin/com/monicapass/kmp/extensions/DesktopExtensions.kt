package com.monicapass.kmp.extensions

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Extension
import com.monicapass.kmp.ui.settings.SecondarySettingsEmpty
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.platform.PointerMenuPreview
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

internal class DesktopExtensions(
    directory: File,
    private val files: ExchangeFileGateway,
    private val runner: ScriptRunner = ScriptRunner(System.getProperty("compose.application.resources.dir")?.let(::File)),
) : ExtensionHost {
    private val store = ExtensionStore(directory)

    suspend fun wheelContent(): WheelContent = withContext(Dispatchers.IO) {
        try {
            val items = store.read()
            WheelContent(
                tools = items.filter { it.canRun && it.manifest.wheel != null }.take(3),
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

    private fun LocalExtension.matches(keyword: String): Boolean =
        manifest.name.contains(keyword, ignoreCase = true) || manifest.id.contains(keyword, ignoreCase = true)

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
        var tools by remember { mutableStateOf<List<LocalExtension>?>(null) }
        var failed by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf<LocalExtension?>(null) }
        val scroll = rememberScrollState()
        LaunchedEffect(store) {
            try {
                tools = withContext(Dispatchers.IO) {
                    store.read().filter { it.canRun && !it.manifest.declarative }.sortedBy { it.manifest.name.lowercase() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        selected?.let { tool ->
            RunDialog(state, tool, fromToolbox = true) { selected = null }
            return
        }
        val keyword = query.trim()
        val matches = tools.orEmpty().filter { it.matches(keyword) }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(Res.string.plugin_toolbox)) },
            text = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        failed -> Text(stringResource(Res.string.plugin_invalid), color = MaterialTheme.colorScheme.error)
                        tools == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        tools.orEmpty().isEmpty() -> Text(stringResource(Res.string.plugin_tools_empty))
                        else -> {
                            ExtensionSearch(query) { query = it }
                            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (matches.isEmpty()) Text(stringResource(Res.string.no_results))
                                matches.forEachIndexed { index, item ->
                                    val manifest = item.manifest
                                    Surface(onClick = { selected = item },
                                        shape = connectedRowShape(index == 0, index == matches.lastIndex),
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Icon(MonicaIcons.Action.code, null, tint = MaterialTheme.colorScheme.primary)
                                            Column(Modifier.weight(1f)) {
                                                Text(manifest.name, style = MaterialTheme.typography.titleMedium)
                                                Text(manifest.id, style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Icon(MonicaIcons.Navigation.forward, null, tint = MaterialTheme.colorScheme.primary)
                                        }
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
        val scope = rememberCoroutineScope()
        var query by remember { mutableStateOf("") }
        var installed by remember { mutableStateOf<List<LocalExtension>?>(null) }
        var busy by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var pending by remember { mutableStateOf<LocalExtension?>(null) }
        var previewTheme by remember { mutableStateOf<LocalExtension?>(null) }
        var removing by remember { mutableStateOf<LocalExtension?>(null) }
        var options by remember { mutableStateOf<LocalExtension?>(null) }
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
        fun update(previous: LocalExtension?, next: LocalExtension?, showInstalled: Boolean = false) = perform {
            installed = withContext(Dispatchers.IO) { store.update(previous, next) }
            if (showInstalled) query = ""
        }
        LaunchedEffect(store) { perform { installed = withContext(Dispatchers.IO) { store.read() } } }
        val ready = installed != null && !busy
        val extensions = installed.orEmpty()
        val keyword = query.trim()
        val visible = if (keyword.isEmpty()) extensions else extensions.filter { it.matches(keyword) }
        val installAction: @Composable () -> Unit = {
            Button(enabled = ready, shapes = ButtonDefaults.shapes(), onClick = {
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
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (extensions.size > 1 || query.isNotEmpty()) {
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
            } else installAction()
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) Text(stringResource(Res.string.plugin_invalid), color = MaterialTheme.colorScheme.error)
            if (installed?.isEmpty() == true) {
                SecondarySettingsEmpty(stringResource(Res.string.plugin_empty), icon = Icons.Default.Extension)
            } else if (installed != null && visible.isEmpty()) {
                SecondarySettingsEmpty(stringResource(Res.string.no_results), icon = MonicaIcons.Action.search)
            }
            visible.forEach { item ->
                val manifest = item.manifest
                key(manifest.id) {
                    ExtensionCard(
                        item = item,
                        ready = ready,
                        onEnabledChange = { enabled ->
                            update(item, item.copy(enabled = enabled, allowEntryPicker = false, themeApplied = false))
                        },
                        onRun = { tool = item },
                        onOptions = { options = item },
                        onPreview = { previewTheme = item },
                        onRemove = { removing = item },
                    )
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
                        update(item, item.copy(themeApplied = !item.themeApplied))
                        previewTheme = null
                    }) { Text(stringResource(if (item.themeApplied) Res.string.plugin_reset else Res.string.global_fill_apply)) }
                },
                dismissButton = { TextButton(onClick = { previewTheme = null }) { Text(stringResource(Res.string.cancel)) } },
            )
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
                            if (previous.allowEntryPicker || previous.defaults.isNotEmpty() || previous.themeApplied) {
                                Text(stringResource(Res.string.plugin_replace_reset), color = MaterialTheme.colorScheme.error)
                            }
                            val old = previous.manifest
                            Text(listOfNotNull(old.name, old.version, old.author).joinToString(" · ") + " →")
                        }
                        Text(candidate.manifest.name, style = MaterialTheme.typography.titleMedium)
                        Description(candidate.manifest)
                        if (pending != null) candidate.manifest.wheelTheme?.let { PointerMenuPreview(it) }
                        if (candidate.manifest.fields.isNotEmpty()) Text(candidate.manifest.fields.joinToString { it.label })
                        if (candidate.manifest.form.isNotEmpty()) Text(candidate.manifest.form.joinToString { it.label })
                        if (pending != null) Text(stringResource(Res.string.plugin_unverified))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        update(previous, pending?.copy(enabled = previous?.enabled ?: true), showInstalled = pending != null)
                        dismiss()
                    }) { Text(stringResource(Res.string.confirm)) }
                },
                dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } },
            )
        }
        options?.let { item ->
            ToolOptions(item, onSave = { next ->
                update(item, next)
                options = null
            }, close = { options = null })
        }
        tool?.let { item -> key(item.manifest.id) { RunDialog(state, item) { tool = null } } }
    }

    @Composable
    private fun ExtensionCard(
        item: LocalExtension,
        ready: Boolean,
        onEnabledChange: (Boolean) -> Unit,
        onRun: () -> Unit,
        onOptions: () -> Unit,
        onPreview: () -> Unit,
        onRemove: () -> Unit,
    ) {
        val manifest = item.manifest
        val colors = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Surface(shape = connectedRowShape(first = true, last = false),
                color = if (item.enabled) colors.secondaryContainer else colors.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MonicaMorphingMedallion(
                        icon = when {
                            manifest.type == "wheel.theme" -> MonicaIcons.Settings.palette
                            manifest.declarative -> MonicaIcons.Navigation.wallet
                            else -> MonicaIcons.Action.code
                        },
                        active = item.enabled, rotationDegrees = 0f, size = 42.dp, iconSize = 21.dp,
                        containerColor = if (item.enabled) colors.primary else colors.surface,
                        contentColor = if (item.enabled) colors.onPrimary else colors.onSurfaceVariant,
                    )
                    Text(manifest.name, Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Switch(item.enabled, onEnabledChange,
                        enabled = ready, modifier = Modifier.semantics { contentDescription = manifest.name })
                }
            }
            Surface(shape = connectedRowShape(first = false, last = true), color = colors.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Description(manifest)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (!manifest.declarative) {
                                FilledTonalButton(onClick = onRun, enabled = ready && item.canRun, shapes = ButtonDefaults.shapes()) {
                                    Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.plugin_run))
                                }
                                if (manifest.requestsEntry || manifest.form.any { it.configurable }) {
                                    OutlinedButton(onClick = onOptions, enabled = ready, shapes = ButtonDefaults.shapes(),
                                        modifier = Modifier.testTag("tool_options_" + manifest.id)) {
                                        Text(stringResource(Res.string.settings))
                                    }
                                }
                            }
                            if (manifest.wheelTheme != null) {
                                FilledTonalButton(onClick = onPreview, enabled = ready, shapes = ButtonDefaults.shapes()) {
                                    Icon(if (item.themeApplied) MonicaIcons.Action.check else MonicaIcons.Settings.palette, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(if (item.themeApplied) Res.string.wheel_theme_active else Res.string.wheel_theme_preview))
                                }
                            }
                        }
                        IconButton(onClick = onRemove, enabled = ready) {
                            Icon(Icons.Default.Delete, stringResource(Res.string.remove), tint = colors.error)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Description(manifest: ExtensionManifest) {
        val runtime = when (manifest.runtime) {
            "lua54" -> "Lua 5.4"
            "luau" -> "Luau"
            else -> stringResource(if (manifest.type == "wheel.theme") Res.string.wheel_theme
                else Res.string.migration_wallet_wallet_membership_card)
        }
        Text(listOfNotNull(runtime, manifest.version, manifest.author, manifest.id).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        manifest.wheel?.let { Text(stringResource(Res.string.pointer_menu) + " · " + it.label) }
        if (manifest.type == "wheel.theme") return
        if (manifest.wheelTheme != null) Text(stringResource(Res.string.wheel_theme))
        val access = when {
            manifest.declarative -> Res.string.plugin_preset
            manifest.requestsEntry -> Res.string.plugin_entry_access
            else -> Res.string.plugin_access
        }
        Text(stringResource(access),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        Text(stringResource(Res.string.plugin_result), style = MaterialTheme.typography.labelLarge)
                        SelectionContainer { Text(text) }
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
