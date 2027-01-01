package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.ChoiceMenu
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class Tool { ORGANIZE, ICONS, MAINTENANCE, BACKUP }

@Composable
internal fun KeePassToolsDialog(state: ProviderWorkspaceState, ws: NativeKeePassWorkspace, initial: String,
    close: () -> Unit, open: (NativeKeePassEntry) -> Unit) {
    val firstRevision = remember { ws.revision }
    var tab by remember { mutableStateOf(Tool.ORGANIZE) }
    var report by remember(ws.revision) { mutableStateOf<KeePassInspection?>(null) }
    val colors = MaterialTheme.colorScheme
    val writable = ws.writable && !state.writeFrozen && !state.busy
    val tabs = buildList {
        add(Tool.ORGANIZE to Res.string.kp_tools_organize)
        add(Tool.ICONS to Res.string.kp_tools_icons)
        add(Tool.MAINTENANCE to Res.string.kp_tools_maintenance)
        if (state.supportsKeePassBackup) add(Tool.BACKUP to Res.string.quick_action_backup)
    }
    val inspect = { state.inspectKeePass(ws.revision) { report = it } }
    val change = { action: KeePassChange -> state.mutateKeePass({ it.applyChange(ws.revision, action) }, clearDetail = true) }
    LaunchedEffect(tab, ws.revision) {
        if (tab in listOf(Tool.ICONS, Tool.MAINTENANCE) && report == null) inspect()
    }
    Dialog(onDismissRequest = { if (!state.busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 920.dp).heightIn(max = 680.dp).fillMaxSize(),
            shape = DesktopExpressive.dialog, color = colors.surfaceContainerLow) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.sync_backup_keepass_tools), style = MaterialTheme.typography.headlineSmall)
                    Text(ws.name, Modifier.weight(1f).padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
                    IconButton(close, enabled = !state.busy) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.close)) }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val labels = tabs.map { stringResource(it.second) }
                    val current = tabs.indexOfFirst { it.first == tab }
                    if (maxWidth < 560.dp * LocalDensity.current.fontScale) {
                        ChoiceMenu(labels, current, enabled = !state.busy) { tab = tabs[it].first }
                    } else {
                        ConnectedChoiceGroup(labels, current, enabled = { !state.busy }, prominent = true,
                            itemModifier = { Modifier.testTag("kp-tools-" + tabs[it].first.name) }) { tab = tabs[it].first }
                    }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                ProviderIssueBanner(state, false)
                when (tab) {
                    Tool.ORGANIZE -> key(ws.revision) {
                        Organize(ws, initial.takeIf { ws.revision == firstRevision }.orEmpty(), writable, open, change)
                    }
                    Tool.BACKUP -> BackupOptions(state)
                    else -> {
                        val result = report
                        if (result == null) {
                            if (!state.busy) Button(inspect) { Text(stringResource(Res.string.refresh)) }
                        } else if (tab == Tool.ICONS) IconManager(state, ws, result, writable, change)
                        else Maintenance(ws, result, writable, inspect, change)
                    }
                }
            }
        }
    }
}

private fun String.tags() = split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
private fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

@Composable
private fun Organize(ws: NativeKeePassWorkspace, initial: String, writable: Boolean, open: (NativeKeePassEntry) -> Unit,
    change: (KeePassChange) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val groups = remember(ws) { ws.groups.filterNot { it.recycled } }
    val byId = remember(ws) { groups.associateBy { it.id } }
    val depths = remember(ws) {
        val values = mutableMapOf<String, Int>()
        for (group in groups) values[group.id] = (values[group.parentId] ?: -1) + 1
        values
    }
    val paths = remember(ws) {
        val names = mutableMapOf<String, String>()
        groups.forEach { group -> names[group.id] = (names[group.parentId]?.let { "$it / " } ?: "") + group.name }
        names
    }
    var filter by remember { mutableStateOf(KeePassFilter()) }
    var tagQuery by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf(if (initial.isBlank()) emptySet() else setOf(initial)) }
    var folders by remember { mutableStateOf(emptySet<String>()) }
    var pending by remember { mutableStateOf<KeePassChange.Transfer?>(null) }
    var editingTags by remember { mutableStateOf(false) }
    var hover by remember { mutableStateOf<String?>(null) }
    val bounds = remember { mutableMapOf<String, Rect>() }
    val selectionSize = entries.size + folders.size
    val results by produceState<List<NativeKeePassEntry>?>(emptyList(), filter, source) {
        val scope = source
        val query = filter
        value = emptyList()
        value = withContext(Dispatchers.Default) {
            val visible = if (scope == null) ws.entries else ws.entries.filter { it.groupId == scope }
            if (query == KeePassFilter()) visible.filterNot { it.recycled } else filterKeePassEntries(visible, query)
        }
    }
    fun transfer(destination: String, copy: Boolean, selected: Set<String> = entries, selectedGroups: Set<String> = folders) {
        if (!writable) return
        pending = KeePassChange.Transfer(selected, selectedGroups, destination, copy)
    }
    fun drop(id: String, group: Boolean, destination: String) {
        when {
            id in (if (group) folders else entries) -> transfer(destination, false)
            group -> transfer(destination, false, emptySet(), setOf(id))
            else -> transfer(destination, false, setOf(id), emptySet())
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExpressiveFormField(filter.query, { filter = filter.copy(query = it) }, Modifier.weight(1f).testTag("kp-query"),
                label = { Text(stringResource(Res.string.search)) }, singleLine = true, isError = results == null,
                leadingIcon = { Icon(MonicaIcons.Action.search, null) }, shape = RoundedCornerShape(20.dp))
            FilledTonalButton({ advanced = !advanced }, Modifier.testTag("kp-advanced")) {
                Icon(MonicaIcons.Action.filter, null)
                Text(stringResource(Res.string.kp_tools_advanced))
            }
        }
        if (advanced) {
            val fields = listOf(Res.string.filter_all, Res.string.title, Res.string.username, Res.string.password_field_customization_type_url)
                .mapIndexed { index, label -> index.toString() to stringResource(label) }
            val expirations = listOf(Res.string.filter_all, Res.string.wallet_expired, Res.string.kp_tools_active, Res.string.gpg_no_expiry)
                .mapIndexed { index, label -> index.toString() to stringResource(label) }
            FlowRow(Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryOptionMenu(stringResource(Res.string.search), fields[filter.field.ordinal].second, fields) {
                    filter = filter.copy(field = KeePassFieldFilter.entries[it.toInt()])
                }
                EntryOptionMenu(stringResource(Res.string.gpg_expiry), expirations[filter.expiry.ordinal].second, expirations) {
                    filter = filter.copy(expiry = KeePassExpiry.entries[it.toInt()])
                }
                ExpressiveFilterChip(filter.regex, { filter = filter.copy(regex = !filter.regex) }, { Text(stringResource(Res.string.autofill_domain_strategy_regex)) })
                ExpressiveFilterChip(filter.allTags, { filter = filter.copy(allTags = !filter.allTags) }, { Text(stringResource(Res.string.kp_tools_all_tags)) })
                ExpressiveFormField(tagQuery, { tagQuery = it; filter = filter.copy(tags = it.tags()) }, Modifier.width(170.dp),
                    label = { Text(stringResource(Res.string.note_tags) + "  ;") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                TextButton({ tagQuery = ""; filter = KeePassFilter() }) { Text(stringResource(Res.string.clear)) }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(Modifier.weight(0.38f).fillMaxHeight(), RoundedCornerShape(22.dp), color = colors.secondaryContainer.copy(alpha = 0.56f)) {
                LazyColumn(contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    item { TextButton({ source = null; target = null }) { Text(stringResource(Res.string.filter_all)) } }
                    items(groups, key = { it.id }) { group ->
                        val id = group.id
                        val root = id == ws.rootGroupId
                        val indent = (depths.getValue(id) - 1).coerceIn(0, 5) * 12
                        DisposableEffect(id) { onDispose { bounds.remove(id) } }
                        val background = when (id) {
                            hover -> colors.tertiaryContainer
                            target -> colors.primaryContainer
                            else -> colors.surface.copy(alpha = 0.46f)
                        }
                        Surface(Modifier.fillMaxWidth().padding(start = indent.dp).onGloballyPositioned { bounds[id] = it.boundsInRoot() }
                            .testTag("kp-group-$id"), RoundedCornerShape(14.dp), color = background) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!root && writable) Checkbox(id in folders, { folders = folders.toggle(id) })
                                Row(Modifier.weight(1f).clickable { target = id; if (selectionSize == 0) source = id }
                                    .padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(MonicaIcons.Action.folder, null, Modifier.size(18.dp), tint = colors.secondary)
                                    Text(group.name, Modifier.padding(start = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.titleSmall)
                                }
                                if (!root && writable) DragGrip(id, bounds, { hover = it }) { drop(id, true, it) }
                            }
                        }
                    }
                }
            }
            Surface(Modifier.weight(0.62f).fillMaxHeight(), RoundedCornerShape(22.dp), color = colors.surface) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text((paths[source] ?: stringResource(Res.string.filter_all)) + " · " + results.orEmpty().size,
                            Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (writable) TextButton({ entries = entries + results.orEmpty().map { it.id } }, Modifier.testTag("kp-all")) {
                            Text(stringResource(Res.string.select_all))
                        }
                    }
                    if (results.isNullOrEmpty()) Text(stringResource(if (results == null) Res.string.kp_tools_invalid_regex else Res.string.passkey_no_search_results),
                        Modifier.padding(12.dp), color = if (results == null) colors.error else colors.onSurfaceVariant)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(results.orEmpty(), key = { it.id }) { item ->
                            val id = item.id
                            Surface(shape = RoundedCornerShape(14.dp), color = if (id in entries) colors.tertiaryContainer else colors.surfaceContainerLow) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    if (writable) Checkbox(id in entries, { entries = entries.toggle(id) }, Modifier.testTag("kp-pick-$id"))
                                    Column(Modifier.weight(1f).clickable { open(item) }.padding(10.dp)) {
                                        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                        Text(listOf(item.userName, byId[item.groupId]?.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    if (writable) DragGrip(id, bounds, { hover = it }) { drop(id, false, it) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (writable) {
            Text(paths[hover ?: target]?.let { stringResource(Res.string.kp_tools_destination) + " · " + it }
                ?: stringResource(Res.string.kp_tools_drag), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth().monicaContentSizeMotion()) {
                if (selectionSize > 0) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Button({ target?.let { transfer(it, false) } }, enabled = target != null) {
                            Text(stringResource(Res.string.providers_move))
                        }
                        FilledTonalButton({ target?.let { transfer(it, true) } }, Modifier.testTag("kp-batch-copy"), enabled = target != null) {
                            Text(stringResource(Res.string.providers_copy))
                        }
                        if (entries.isNotEmpty() && folders.isEmpty()) {
                            TextButton({ editingTags = true }) { Text(stringResource(Res.string.note_tags)) }
                        }
                        TextButton({ entries = emptySet(); folders = emptySet() }) {
                            Text(stringResource(Res.string.dedup_engine_clear_selection) + " · $selectionSize")
                        }
                    }
                }
            }
        }
    }
    pending?.let { action ->
        val label = stringResource(if (action.copy) Res.string.providers_copy else Res.string.providers_move)
        ConfirmOperation(label, (action.entries.size + action.groups.size).toString() + " → " + paths[action.destination],
            { pending = null }) { pending = null; change(action) }
    }
    if (editingTags) {
        var value by remember { mutableStateOf("") }
        var remove by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { editingTags = false }, title = { Text(stringResource(Res.string.note_tags) + " · " + entries.size) },
            text = { Column {
                EntryOptionText(stringResource(Res.string.note_tags) + "  ;", value) { value = it }
                EntryOptionSwitch(stringResource(Res.string.migration_notes_remove), remove) { remove = it }
            } }, confirmButton = { Button({ editingTags = false; change(KeePassChange.Tags(entries, value.tags(), remove)) }, enabled = value.tags().isNotEmpty()) {
                Text(stringResource(if (remove) Res.string.migration_notes_remove else Res.string.add))
            } }, dismissButton = { TextButton({ editingTags = false }) { Text(stringResource(Res.string.cancel)) } })
    }
}

@Composable
private fun DragGrip(id: String, bounds: Map<String, Rect>, hover: (String?) -> Unit, drop: (String) -> Unit) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val submit by rememberUpdatedState(drop)
    Icon(MonicaIcons.Action.menu, stringResource(Res.string.providers_move), Modifier.size(40.dp).testTag("kp-drag-$id")
        .onGloballyPositioned { origin = it.boundsInRoot().topLeft }.pointerInput(id) {
            var target: String? = null
            detectDragGestures(onDragStart = { target = null }, onDragCancel = { hover(null) }, onDragEnd = {
                hover(null)
                target?.let(submit)
            }) { event, _ ->
                event.consume()
                target = bounds.entries.firstOrNull { it.value.contains(origin + event.position) }?.key
                hover(target)
            }
        }.padding(10.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ConfirmOperation(title: String, detail: String, close: () -> Unit, accept: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(detail) },
        confirmButton = { Button(accept, Modifier.testTag("kp-tools-confirm")) { Text(stringResource(Res.string.confirm)) } },
        dismissButton = { TextButton(close) { Text(stringResource(Res.string.cancel)) } })
}

@Composable
private fun IconManager(state: ProviderWorkspaceState, ws: NativeKeePassWorkspace, report: KeePassInspection,
    writable: Boolean, change: (KeePassChange) -> Unit) {
    val unused = remember(report) { report.iconReferences.filterValues { it == 0 }.keys }
    var removing by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ state.importKeePassIcon(ws.revision, null) }, enabled = writable) { Text(stringResource(Res.string.import_button) + " PNG") }
            FilledTonalButton({ removing = true }, enabled = writable && unused.isNotEmpty() && report.valid) {
                Text(stringResource(Res.string.kp_tools_unused) + " · " + unused.size)
            }
        }
        if (ws.customIcons.isEmpty()) Text(stringResource(Res.string.keepass_native_custom_icon_none), color = colors.onSurfaceVariant)
        val icons = remember(ws) { ws.customIcons.keys.toList() }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(icons, key = { it }) { id ->
                val bitmap by produceState<ImageBitmap?>(null, id, ws.revision) {
                    val data = try { state.keePassIcon(ws.revision, id) } catch (_: KeePassProviderException) { null }
                    if (data != null) try { value = withContext(Dispatchers.Default) { decodeImageBitmap(data) } } finally { data.fill(0) }
                }
                Surface(shape = RoundedCornerShape(18.dp), color = colors.surface) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val image = bitmap
                        if (image != null) Image(image, null, Modifier.size(40.dp)) else Icon(MonicaIcons.Action.image, null, Modifier.size(40.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ws.customIcons.getValue(id), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(Res.string.kp_tools_refs) + " · " + report.iconReferences[id], style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton({ replacing = id }, enabled = writable) { Text(stringResource(Res.string.desktop_note_replace)) }
                    }
                }
            }
        }
    }
    if (removing) ConfirmOperation(stringResource(Res.string.kp_tools_unused), unused.size.toString(), { removing = false }) {
        removing = false
        change(KeePassChange.RemoveIcons(unused))
    }
    replacing?.let { id ->
        ConfirmOperation(stringResource(Res.string.desktop_note_replace), ws.customIcons[id] + " · " + stringResource(Res.string.kp_tools_refs) +
            " " + report.iconReferences[id], { replacing = null }) {
            replacing = null
            state.importKeePassIcon(ws.revision, id)
        }
    }
}

@Composable
private fun Maintenance(ws: NativeKeePassWorkspace, report: KeePassInspection, writable: Boolean, inspect: () -> Unit,
    change: (KeePassChange) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var limit by remember { mutableStateOf("10") }
    val keep = limit.toIntOrNull()?.takeIf { it >= 0 }
    val count = remember(ws, keep) { if (keep == null) 0 else ws.entries.sumOf { (it.historyCount - keep).coerceAtLeast(0) } }
    var confirm by remember { mutableStateOf(false) }
    val total = remember(report) { report.attachments.sumOf { it.bytes } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Surface(shape = RoundedCornerShape(22.dp), color = if (report.valid) colors.primaryContainer else colors.errorContainer) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (report.valid) MonicaIcons.Action.check else MonicaIcons.Field.security, null, Modifier.padding(end = 12.dp))
                    Text(stringResource(Res.string.kp_tools_integrity) + " · " + stringResource(if (report.valid) Res.string.mdbx_health_ok_short else Res.string.sync_status_failed_badge),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(inspect) { Icon(MonicaIcons.Action.refresh, stringResource(Res.string.refresh)) }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(22.dp), color = colors.surface) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(Res.string.providers_history) + " · " + remember(ws) { ws.entries.sumOf { it.historyCount } }, style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExpressiveFormField(limit, { if (it.length <= 9 && it.all(Char::isDigit)) limit = it }, Modifier.weight(1f).testTag("kp-keep"),
                            singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text(stringResource(Res.string.kp_tools_keep)) })
                        FilledTonalButton({ confirm = true }, Modifier.testTag("kp-trim"), enabled = writable && report.valid && count > 0,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer)) {
                            Text(stringResource(Res.string.delete) + " · $count")
                        }
                    }
                }
            }
        }
        item {
            Text(stringResource(Res.string.providers_attachments) + " · " + report.attachments.size + "     " +
                stringResource(Res.string.kp_tools_stored) + " · " + formatWebDavSize(total), Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium)
        }
        items(report.attachments) { file ->
            Surface(shape = RoundedCornerShape(14.dp), color = colors.surface) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(file.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(Res.string.kp_tools_refs) + " · " + file.references, style = MaterialTheme.typography.bodySmall)
                        Text(formatWebDavSize(file.bytes), style = MaterialTheme.typography.labelLarge)
                    }
                    LinearProgressIndicator({ file.bytes.toFloat() / total.coerceAtLeast(1) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (confirm && keep != null) ConfirmOperation(stringResource(Res.string.delete) + " · $count", stringResource(Res.string.kp_tools_trim),
        { confirm = false }) { confirm = false; change(KeePassChange.TrimHistory(keep)) }
}

@Composable
private fun BackupOptions(state: ProviderWorkspaceState) {
    val config = state.localConnection?.backup
    var backedUp by remember(config) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = RoundedCornerShape(22.dp), color = colors.secondaryContainer) {
            Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.kp_tools_backup_dir), style = MaterialTheme.typography.titleMedium)
                    if (config != null) Text(config.directory, style = MaterialTheme.typography.bodyMedium)
                }
                FilledTonalButton({ state.configureKeePassBackup(config, chooseFolder = true) }, Modifier.testTag("kp-backup-folder"), enabled = !state.busy) {
                    Text(stringResource(Res.string.select_location))
                }
            }
        }
        if (config != null) {
            Surface(shape = RoundedCornerShape(22.dp), color = colors.surface) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    EntryOptionSwitch(stringResource(Res.string.kp_tools_on_open), config.onOpen) {
                        state.configureKeePassBackup(config.copy(onOpen = it))
                    }
                    EntryOptionSwitch(stringResource(Res.string.kp_tools_before_save), config.beforeWrite) {
                        state.configureKeePassBackup(config.copy(beforeWrite = it))
                    }
                    Text(stringResource(Res.string.kp_tools_backup_fail), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({ backedUp = false; state.backupKeePassNow { backedUp = true } }, Modifier.testTag("kp-backup-now"), enabled = !state.busy) { Text(stringResource(Res.string.kp_tools_now)) }
                TextButton({ state.configureKeePassBackup(null) }, enabled = !state.busy) { Text(stringResource(Res.string.clear)) }
                if (backedUp) Text(stringResource(Res.string.webdav_backup_success), color = colors.primary)
            }
        }
    }
}
