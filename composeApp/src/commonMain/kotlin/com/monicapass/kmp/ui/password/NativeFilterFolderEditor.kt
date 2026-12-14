package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.MdbxFolderAction
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal class NativeFolderEdit(val source: NativeLoginSource, val folder: NativePasswordFolder?,
    val folders: List<NativePasswordFolder>, val parent: String?)

@Composable
internal fun NativeFilterFolderEditor(app: VaultAppState, request: NativeFolderEdit, onDismiss: () -> Unit) {
    val p = app.providers
    var name by remember(request) { mutableStateOf(request.folder?.folder?.name.orEmpty()) }
    var action by remember(request) { mutableStateOf(MdbxFolderAction.SAVE) }
    var parent by remember(request) { mutableStateOf(request.folder?.folder?.parentId ?: request.parent) }
    var failure by remember(request) { mutableStateOf(false) }
    val source = request.source
    val busy = p.busy || p.mdbx.busy
    fun current() = source.current() && (source.kind == ProviderSearchKind.MDBX || source.sourceKey == p.activeSourceKey)
    val live = current()
    val isRoot = source.kind == ProviderSearchKind.KEEPASS && request.folder?.folder?.id == p.keepassWorkspace?.rootGroupId
    val writable = when (source.kind) {
        ProviderSearchKind.KEEPASS -> p.keepassWorkspace?.writable == true && !p.writeFrozen
        ProviderSearchKind.BITWARDEN -> !p.writeFrozen
        ProviderSearchKind.MDBX -> if (request.folder == null) p.mdbx.canCreate else p.mdbx.canWrite
        else -> false
    }
    val title = if (request.folder == null) Res.string.providers_new_folder else when (action) {
        MdbxFolderAction.MOVE -> Res.string.move_folder_title
        MdbxFolderAction.TRASH -> Res.string.delete
        else -> Res.string.providers_rename
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(title)) },
        text = { Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(source.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            if (!live && !busy || failure || p.problem != null || p.mdbx.problem != null)
                Text(stringResource(Res.string.kmp_filter_source_changed), color = MaterialTheme.colorScheme.error)
            if (action == MdbxFolderAction.TRASH) Text(stringResource(Res.string.kmp_filter_native_delete))
            else if (action == MdbxFolderAction.MOVE) {
                Text(stringResource(Res.string.move_folder_destination_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                val root = if (source.kind == ProviderSearchKind.KEEPASS) p.keepassWorkspace?.rootGroupId else null
                FilterChip(parent == root, { parent = root }, enabled = !busy, border = null, shape = androidx.compose.foundation.shape.CircleShape,
                    label = { Text(stringResource(Res.string.move_folder_database_root_target)) })
                request.folders.filter { it.source.sourceKey == source.sourceKey && it.folder.id !in request.folder!!.descendants && it.folder.id != root }.forEach { target ->
                    FilterChip(parent == target.folder.id, { parent = target.folder.id }, enabled = !busy, border = null, shape = androidx.compose.foundation.shape.CircleShape, label = { Text(target.path) })
                }
            } else {
                TextField(
                    name,
                    { name = it },
                    singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    label = { Text(stringResource(Res.string.providers_name)) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("filter_native_name"),
                )
                if (request.folder != null && !isRoot) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (source.kind != ProviderSearchKind.BITWARDEN) TextButton(onClick = { action = MdbxFolderAction.MOVE }, enabled = !busy) { Text(stringResource(Res.string.move_folder_title)) }
                        TextButton(onClick = { action = MdbxFolderAction.TRASH }, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.testTag("filter_native_delete")) { Text(stringResource(Res.string.delete)) }
                    }
                }
            }
        } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            Button(
                enabled = live && !busy && writable && !isRoot &&
                    (action != MdbxFolderAction.SAVE || name.isNotBlank() && name.length <= 512),
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = if (action == MdbxFolderAction.TRASH) ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ) else ButtonDefaults.buttonColors(),
                modifier = Modifier.testTag("filter_native_save"),
                onClick = {
                    failure = false
                    if (!current()) { failure = true; return@Button }
                    val id = request.folder?.folder?.id
                    when (source.kind) {
                        ProviderSearchKind.KEEPASS -> {
                            val view = p.keepassWorkspace ?: return@Button
                            val old = id?.let { key -> view.groups.singleOrNull { it.id == key } }
                            p.mutateKeePass({ native ->
                                native.validateRevision(view.revision)
                                when {
                                    id == null -> native.createGroup(parent ?: view.rootGroupId, name.trim())
                                    action == MdbxFolderAction.TRASH -> native.trashGroup(id)
                                    action == MdbxFolderAction.MOVE -> native.moveGroup(id, parent ?: view.rootGroupId)
                                    else -> native.updateGroup(id, name.trim(), checkNotNull(old).notes)
                                }
                            }, onSaved = onDismiss)
                        }
                        ProviderSearchKind.BITWARDEN -> p.mutateBitwarden({ service, account ->
                            if (action == MdbxFolderAction.TRASH) service.deleteFolder(account, checkNotNull(id))
                            else service.saveFolder(account, name.trim(), id)
                        }, onDismiss)
                        ProviderSearchKind.MDBX -> p.mdbx.changeFilterFolder(source, id, name.trim(), parent, action, onDismiss)
                        else -> failure = true
                    }
                },
            ) { Text(stringResource(if (action == MdbxFolderAction.TRASH) Res.string.delete else Res.string.save)) }
        },
    )
}
