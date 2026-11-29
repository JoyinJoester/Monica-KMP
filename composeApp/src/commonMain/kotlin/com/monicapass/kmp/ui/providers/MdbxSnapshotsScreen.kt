package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Android SnapshotStructurePreviewPage uses independent columns and a 16dp gap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MdbxSnapshotsScreen(state: MdbxWorkspaceState, reduceAnimations: Boolean = false) {
    var create by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<MdbxSnapshot, MdbxSnapshotAction>?>(null) }
    val preview = state.snapshotPreview
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(Res.string.mdbx_pc_snapshots)) }, navigationIcon = {
        IconButton(onClick = { if (preview != null) state.closeSnapshotPreview() else state.closeSnapshots() },
            enabled = !state.busy, modifier = Modifier.testTag("mdbx-snapshots-back")) {
            Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
        }
    }, actions = {
        if (preview == null) TextButton(onClick = { create = true }, enabled = !state.busy && state.canCreate,
            modifier = Modifier.testTag("mdbx-snapshot-new")) { Text(stringResource(Res.string.mdbx_pc_snapshot_new)) }
    }) }, bottomBar = {
        if (preview != null) Box(Modifier.fillMaxWidth().padding(12.dp)) {
            val snapshot = state.snapshots.orEmpty().singleOrNull { it.id == preview.id }
            Button(onClick = { snapshot?.let { confirm = it to MdbxSnapshotAction.RESTORE } },
                enabled = !state.busy && state.canCreate && snapshot?.intact == true,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("mdbx-snapshot-restore")) {
                Text(stringResource(Res.string.mdbx_pc_snapshot_restore))
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.problem?.let { MdbxError(it) }
            if (state.recoveryPath != null) Text(stringResource(Res.string.mdbx_pc_recovery_saved), style = MaterialTheme.typography.bodySmall)
            if (preview == null) {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                    if (state.snapshots.orEmpty().isEmpty()) item { Text(stringResource(Res.string.mdbx_pc_snapshot_empty)) }
                    items(state.snapshots.orEmpty(), key = { it.id }) { snapshot ->
                        Surface(onClick = { state.inspectSnapshot(snapshot) }, enabled = !state.busy && snapshot.intact,
                            shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().testTag("mdbx-snapshot-${snapshot.id}")) {
                            ListItem(headlineContent = { Text(snapshot.name) }, supportingContent = {
                                Column {
                                    Text(snapshotTime(snapshot.time))
                                    Text(stringResource(if (snapshot.intact) Res.string.mdbx_pc_snapshot_intact else Res.string.mdbx_pc_snapshot_corrupt))
                                }
                            }, trailingContent = {
                                IconButton(onClick = { confirm = snapshot to MdbxSnapshotAction.DELETE }, enabled = !state.busy && state.canWrite,
                                    modifier = Modifier.testTag("mdbx-snapshot-delete-${snapshot.id}")) {
                                    Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete))
                                }
                            }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow))
                        }
                    }
                    if (state.hasMoreSnapshots) item { TextButton(onClick = { state.showSnapshots(true) }, enabled = !state.busy) {
                        Text(stringResource(Res.string.mdbx_pc_more))
                    } }
                }
            } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                if (maxWidth >= 540.dp) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    SnapshotPane(preview.current, true, Modifier.weight(1f), reduceAnimations)
                    SnapshotPane(preview.saved, false, Modifier.weight(1f), reduceAnimations)
                } else {
                    var current by remember(preview.id) { mutableStateOf(false) }
                    Column {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(current, { current = true }, label = { Text(stringResource(Res.string.mdbx_pc_snapshot_current)) })
                            FilterChip(!current, { current = false }, label = { Text(stringResource(Res.string.mdbx_pc_snapshot_saved)) })
                        }
                        SnapshotPane(if (current) preview.current else preview.saved, current, Modifier.weight(1f), reduceAnimations)
                    }
                }
            }
        }
    }
    if (create) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!state.busy) create = false }, title = { Text(stringResource(Res.string.mdbx_pc_snapshot_new)) },
            text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.providers_name)) }, enabled = !state.busy,
                    shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.testTag("mdbx-snapshot-name"))
                state.problem?.let { MdbxError(it) }
            } }, confirmButton = { TextButton(onClick = { state.changeSnapshot(MdbxSnapshotAction.CREATE, name) { create = false } },
                enabled = !state.busy && name.isNotBlank() && name.encodeToByteArray().size <= 256,
                modifier = Modifier.testTag("mdbx-snapshot-confirm")) { Text(stringResource(Res.string.providers_save)) } },
            dismissButton = { TextButton(onClick = { create = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
    }
    confirm?.let { (snapshot, action) ->
        AlertDialog(onDismissRequest = { if (!state.busy) confirm = null },
            title = { Text(stringResource(if (action == MdbxSnapshotAction.RESTORE) Res.string.mdbx_pc_snapshot_restore else Res.string.delete)) },
            text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(snapshot.name); Text(snapshotTime(snapshot.time))
                Text(stringResource(if (action == MdbxSnapshotAction.RESTORE) Res.string.mdbx_pc_snapshot_restore_review else Res.string.mdbx_pc_snapshot_delete_review))
                state.problem?.let { MdbxError(it) }
            } }, confirmButton = { TextButton(onClick = { state.changeSnapshot(action, snapshot.id) { confirm = null } },
                enabled = !state.busy, modifier = Modifier.testTag("mdbx-snapshot-confirm")) {
                Text(stringResource(if (action == MdbxSnapshotAction.RESTORE) Res.string.providers_restore else Res.string.delete))
            } }, dismissButton = { TextButton(onClick = { confirm = null }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
    }
}

@Composable
private fun SnapshotPane(nodes: List<MdbxSnapshotNode>, current: Boolean, modifier: Modifier, reduceAnimations: Boolean) {
    val folders = remember(nodes) { MdbxFolderIndex(nodes.filter { it.type == "folder" }.map { MdbxFolder(it.id, it.name, it.parentId, false) }) }
    var folder by remember(nodes) { mutableStateOf<String?>(null) }
    val folderIds = remember(nodes) { nodes.filter { it.type == "folder" }.map { it.id }.toSet() }
    val children = folders.children(folder).map { it.id }.toSet()
    val displayed = nodes.filter { if (it.type == "folder") it.id in children else it.parentId.takeIf { id -> id in folderIds } == folder }
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(if (current) Res.string.mdbx_pc_snapshot_current else Res.string.mdbx_pc_snapshot_saved), style = MaterialTheme.typography.titleMedium)
        Box(Modifier.fillMaxWidth().then(if (reduceAnimations) Modifier else Modifier.animateContentSize())) {
            if (folder != null) TextButton(onClick = { folder = folders.parent(folder!!)?.id },
                modifier = Modifier.testTag(if (current) "mdbx-snapshot-current-back" else "mdbx-snapshot-saved-back")) {
                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                Text(folders.ancestors(folder).joinToString(" / ") { it.title })
            }
        }
        LazyColumn(Modifier.weight(1f).testTag(if (current) "mdbx-snapshot-current" else "mdbx-snapshot-saved"),
            verticalArrangement = Arrangement.spacedBy(3.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(displayed, key = { "${it.type}:${it.id}" }) { node ->
                Surface(onClick = { if (node.type == "folder") folder = node.id }, enabled = node.type == "folder",
                    modifier = Modifier.testTag("mdbx-snapshot-${if (current) "current" else "saved"}-node-${node.id}"),
                    shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (node.type == "folder") Icon(MonicaIcons.Action.folder, null, Modifier.size(20.dp))
                        Text(node.name, style = MaterialTheme.typography.titleSmall)
                        Text(node.path, style = MaterialTheme.typography.bodySmall)
                        if (node.status != "unchanged") Text(stringResource(when(node.status) {
                            "added" -> Res.string.mdbx_pc_snapshot_added
                            "removed" -> Res.string.mdbx_pc_snapshot_removed
                            else -> Res.string.mdbx_pc_snapshot_modified
                        }), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

private fun snapshotTime(value: String) = runCatching {
    java.time.OffsetDateTime.parse(value).atZoneSameInstant(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
}.getOrDefault(value)
