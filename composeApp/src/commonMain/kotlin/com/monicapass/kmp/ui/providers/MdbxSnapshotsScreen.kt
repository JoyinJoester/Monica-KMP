package com.monicapass.kmp.ui.providers

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.components.DesktopEmptyDetailPane
import com.monicapass.kmp.ui.components.DesktopToolbarAdd
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxSnapshotsScreen(state: MdbxWorkspaceState, reduceAnimations: Boolean = false) {
    var create by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<MdbxSnapshot, MdbxSnapshotAction>?>(null) }
    val preview = state.snapshotPreview
    val colors = MaterialTheme.colorScheme

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            NativeWorkspaceHeaderBar(
                title = stringResource(Res.string.mdbx_pc_snapshots),
                subtitle = state.connection?.name,
                badge = "MDBX",
                icon = MonicaIcons.Action.history,
                navigationIcon = {
                    DesktopTooltip(stringResource(Res.string.back)) {
                        IconButton(
                            onClick = { if (preview != null) state.closeSnapshotPreview() else state.closeSnapshots() },
                            enabled = !state.busy,
                            modifier = Modifier.testTag("mdbx-snapshots-back"),
                        ) {
                            if (isDesktopUi && state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                        }
                    }
                },
                actions = if (preview == null) {
                    {
                        if (isDesktopUi) DesktopToolbarAdd(
                            label = stringResource(Res.string.mdbx_pc_snapshot_new),
                            enabled = !state.busy && state.canCreate,
                            modifier = Modifier.testTag("mdbx-snapshot-new"),
                            onClick = { create = true },
                        ) else FilledTonalButton(
                            onClick = { create = true },
                            enabled = !state.busy && state.canCreate,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("mdbx-snapshot-new"),
                        ) {
                            Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.mdbx_pc_snapshot_new))
                        }
                    }
                } else null,
            )
        },
        bottomBar = {
            if (preview != null) {
                Surface(color = colors.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                        Box(Modifier.fillMaxWidth().padding(horizontal = if (isDesktopUi) 24.dp else 12.dp, vertical = 12.dp), contentAlignment = Alignment.CenterEnd) {
                            val snapshot = state.snapshots.orEmpty().singleOrNull { it.id == preview.id }
                            Button(
                                onClick = { snapshot?.let { confirm = it to MdbxSnapshotAction.RESTORE } },
                                enabled = !state.busy && state.canCreate && snapshot?.intact == true,
                                shapes = ButtonDefaults.shapes(),
                                modifier = (if (isDesktopUi) Modifier.heightIn(min = 44.dp) else Modifier.fillMaxWidth().heightIn(min = 52.dp))
                                    .testTag("mdbx-snapshot-restore"),
                            ) {
                                Icon(MonicaIcons.Action.refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.mdbx_pc_snapshot_restore))
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = if (isDesktopUi) 24.dp else 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!isDesktopUi && state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.problem?.let { MdbxError(it) }
            if (!isDesktopUi && state.recoveryPath != null) {
                NativeStatusBanner(stringResource(Res.string.mdbx_pc_recovery_saved), tone = NativeBannerTone.INFO, icon = MonicaIcons.Field.security)
            }
            if (preview == null) {
                val snapshots = state.snapshots.orEmpty()
                if (snapshots.isEmpty()) {
                    DesktopEmptyDetailPane(
                        icon = MonicaIcons.Action.history,
                        title = stringResource(Res.string.mdbx_pc_snapshot_empty),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    val listState = rememberLazyListState()
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.widthIn(max = 860.dp).fillMaxSize().padding(end = if (isDesktopUi) 10.dp else 0.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            items(snapshots, key = { it.id }) { snapshot ->
                                NativeSelectableRow(
                                    title = snapshot.name,
                                    subtitle = snapshotTime(snapshot.time),
                                    icon = MonicaIcons.Action.history,
                                    selected = false,
                                    enabled = !state.busy && snapshot.intact,
                                    badge = stringResource(if (snapshot.intact) Res.string.mdbx_pc_snapshot_intact else Res.string.mdbx_pc_snapshot_corrupt),
                                    onClick = { state.inspectSnapshot(snapshot) },
                                    modifier = Modifier.testTag("mdbx-snapshot-${snapshot.id}"),
                                    trailing = {
                                        DesktopTooltip(stringResource(Res.string.delete)) {
                                            IconButton(
                                                onClick = { confirm = snapshot to MdbxSnapshotAction.DELETE },
                                                enabled = !state.busy && state.canWrite,
                                                modifier = Modifier.testTag("mdbx-snapshot-delete-${snapshot.id}"),
                                            ) {
                                                Icon(
                                                    MonicaIcons.Action.delete,
                                                    stringResource(Res.string.delete),
                                                    tint = if (!state.busy && state.canWrite) colors.error else colors.onSurface.copy(alpha = 0.38f),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            if (state.hasMoreSnapshots) {
                                item {
                                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                        FilledTonalButton(onClick = { state.showSnapshots(true) }, enabled = !state.busy, shapes = ButtonDefaults.shapes()) {
                                            Text(stringResource(Res.string.mdbx_pc_more))
                                        }
                                    }
                                }
                            }
                        }
                        if (isDesktopUi) {
                            DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    if (maxWidth >= 540.dp) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            SnapshotPane(preview.current, true, Modifier.weight(1f), reduceAnimations)
                            SnapshotPane(preview.saved, false, Modifier.weight(1f), reduceAnimations)
                        }
                    } else {
                        var current by remember(preview.id) { mutableStateOf(false) }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    }
    if (create) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!state.busy) create = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.mdbx_pc_snapshot_new)) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        name, { name = it }, label = { Text(stringResource(Res.string.providers_name)) }, enabled = !state.busy,
                        shape = RoundedCornerShape(16.dp), singleLine = true, modifier = Modifier.fillMaxWidth().testTag("mdbx-snapshot-name"),
                    )
                    state.problem?.let { MdbxError(it) }
                }
            },
            confirmButton = {
                Button(
                    onClick = { state.changeSnapshot(MdbxSnapshotAction.CREATE, name) { create = false } },
                    enabled = !state.busy && name.isNotBlank() && name.encodeToByteArray().size <= 256,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-snapshot-confirm"),
                ) { Text(stringResource(Res.string.providers_save)) }
            },
            dismissButton = { TextButton(onClick = { create = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
    confirm?.let { (snapshot, action) ->
        AlertDialog(
            onDismissRequest = { if (!state.busy) confirm = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(if (action == MdbxSnapshotAction.RESTORE) Res.string.mdbx_pc_snapshot_restore else Res.string.delete)) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(snapshot.name, style = MaterialTheme.typography.titleMedium)
                    Text(snapshotTime(snapshot.time), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(stringResource(if (action == MdbxSnapshotAction.RESTORE) Res.string.mdbx_pc_snapshot_restore_review else Res.string.mdbx_pc_snapshot_delete_review))
                    state.problem?.let { MdbxError(it) }
                }
            },
            confirmButton = {
                Button(
                    onClick = { state.changeSnapshot(action, snapshot.id) { confirm = null } },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    colors = if (action == MdbxSnapshotAction.DELETE) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError) else ButtonDefaults.buttonColors(),
                    modifier = Modifier.testTag("mdbx-snapshot-confirm"),
                ) { Text(stringResource(if (action == MdbxSnapshotAction.RESTORE) Res.string.providers_restore else Res.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
}

@Composable
private fun SnapshotPane(nodes: List<MdbxSnapshotNode>, current: Boolean, modifier: Modifier, reduceAnimations: Boolean) {
    val folders = remember(nodes) { MdbxFolderIndex(nodes.filter { it.type == "folder" }.map { MdbxFolder(it.id, it.name, it.parentId, false) }) }
    var folder by remember(nodes) { mutableStateOf<String?>(null) }
    val folderIds = remember(nodes) { nodes.filter { it.type == "folder" }.map { it.id }.toSet() }
    val children = folders.children(folder).map { it.id }.toSet()
    val displayed = nodes.filter { if (it.type == "folder") it.id in children else it.parentId.takeIf { id -> id in folderIds } == folder }
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()

    Surface(
        modifier = modifier.fillMaxHeight(),
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(if (current) Res.string.mdbx_pc_snapshot_current else Res.string.mdbx_pc_snapshot_saved),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
            )
            Box(Modifier.fillMaxWidth().then(if (reduceAnimations || !desktopMotionEnabled()) Modifier else Modifier.animateContentSize())) {
                if (folder != null) {
                    TextButton(
                        onClick = { folder = folders.parent(folder!!)?.id },
                        modifier = Modifier.testTag(if (current) "mdbx-snapshot-current-back" else "mdbx-snapshot-saved-back"),
                    ) {
                        Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(folders.ancestors(folder).joinToString(" / ") { it.title })
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = if (isDesktopUi) 10.dp else 0.dp)
                        .testTag(if (current) "mdbx-snapshot-current" else "mdbx-snapshot-saved"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(displayed, key = { "${it.type}:${it.id}" }) { node ->
                        Surface(
                            onClick = { if (node.type == "folder") folder = node.id },
                            enabled = node.type == "folder",
                            modifier = Modifier.testTag("mdbx-snapshot-${if (current) "current" else "saved"}-node-${node.id}"),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceContainer,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    if (node.type == "folder") MonicaIcons.Action.folder else mdbxTypeIcon(node.type),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = colors.primary,
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(node.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(node.path, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (node.status != "unchanged") {
                                    val statusContainer = when (node.status) {
                                        "added" -> colors.secondaryContainer
                                        "removed" -> colors.errorContainer
                                        else -> colors.tertiaryContainer
                                    }
                                    val statusContent = when (node.status) {
                                        "added" -> colors.onSecondaryContainer
                                        "removed" -> colors.onErrorContainer
                                        else -> colors.onTertiaryContainer
                                    }
                                    NativeBadgePill(
                                        label = stringResource(when (node.status) {
                                            "added" -> Res.string.mdbx_pc_snapshot_added
                                            "removed" -> Res.string.mdbx_pc_snapshot_removed
                                            else -> Res.string.mdbx_pc_snapshot_modified
                                        }),
                                        containerColor = statusContainer,
                                        contentColor = statusContent,
                                    )
                                }
                            }
                        }
                    }
                }
                if (isDesktopUi) {
                    DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
    }
}

private fun snapshotTime(value: String) = runCatching {
    java.time.OffsetDateTime.parse(value).atZoneSameInstant(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
}.getOrDefault(value)
