package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal class KeePassPropertyDialogs {
    var security by mutableStateOf(false)
    var db by mutableStateOf(false)
    var folder by mutableStateOf(false)
}

@Composable
internal fun rememberKeePassProperties(state: ProviderWorkspaceState): KeePassPropertyDialogs? {
    val ws = state.keepassWorkspace ?: return null
    val group = ws.groups.singleOrNull { it.id == (state.selectedGroup ?: ws.rootGroupId) && !it.recycled } ?: return null
    if (!ws.writable || state.writeFrozen || state.trash) return null
    return remember(state.activeKey, ws.revision, group.id) { KeePassPropertyDialogs() }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun KeePassWorkspaceProperties(state: ProviderWorkspaceState, dialogs: KeePassPropertyDialogs) {
    val ws = state.keepassWorkspace ?: return
    val group = ws.groups.singleOrNull { it.id == (state.selectedGroup ?: ws.rootGroupId) && !it.recycled } ?: return
    var db by dialogs::db
    var folder by dialogs::folder
    if (!isDesktopUi) {
        NativeToolChip(
            label = stringResource(Res.string.keepass_native_group_properties),
            onClick = { folder = true },
            icon = MonicaIcons.Action.folder,
            enabled = !state.busy,
        )
        NativeToolChip(
            label = stringResource(Res.string.keepass_native_metadata),
            onClick = { db = true },
            icon = MonicaIcons.Navigation.settings,
            enabled = !state.busy,
        )
    }
    if (dialogs.security && ws.security != null) {
        KeePassSecurityDialog(state, ws) { dialogs.security = false }
    }
    if (folder) {
        var name by remember { mutableStateOf(group.name) }
        var notes by remember { mutableStateOf(group.notes) }
        var options by remember { mutableStateOf(group.options) }
        var tags by remember { mutableStateOf(options.tags.joinToString("; ")) }
        val oldTags = group.options.tags.joinToString("; ")
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { if (!state.busy) folder = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.keepass_native_group_properties)) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EntryOptionText(stringResource(Res.string.folder_name), name) { name = it }
                    EntryOptionText(stringResource(Res.string.notes), notes) { notes = it }
                    if (ws.supportsGroupTags) EntryOptionText(stringResource(Res.string.desktop_note_tags), tags) { tags = it }
                    EntryOptionText(stringResource(Res.string.keepass_native_default_auto_type_sequence), options.defaultSequence.orEmpty()) {
                        options = options.copy(defaultSequence = it.ifEmpty { null })
                    }
                    val choices = listOf(
                        NativeKeePassPolicy.INHERIT.name to stringResource(Res.string.keepass_native_policy_inherit),
                        NativeKeePassPolicy.ENABLED.name to stringResource(Res.string.yes),
                        NativeKeePassPolicy.DISABLED.name to stringResource(Res.string.no),
                    )
                    EntryOptionMenu(stringResource(Res.string.keepass_native_auto_type_policy, "").trimEnd(' ', ':', '：'), choices.single { it.first == options.autoType.name }.second, choices) {
                        options = options.copy(autoType = NativeKeePassPolicy.valueOf(it))
                    }
                    EntryOptionMenu(stringResource(Res.string.keepass_native_search_policy, "").trimEnd(' ', ':', '：'), choices.single { it.first == options.searching.name }.second, choices) {
                        options = options.copy(searching = NativeKeePassPolicy.valueOf(it))
                    }
                    EntryOptionSwitch(stringResource(Res.string.gpg_expiry), options.expires) { options = options.copy(expires = it) }
                    if (options.expires) EntryOptionText(stringResource(Res.string.expiry_date_label) + " (UTC: YYYY-MM-DDThh:mm:ssZ)", options.expiryUtc.orEmpty()) {
                        options = options.copy(expiryUtc = it.ifBlank { null })
                    }
                    if (state.problem != null) Text(stringResource(Res.string.providers_error_failed), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(
                    enabled = !state.busy && name.isNotBlank() && (!options.expires || !options.expiryUtc.isNullOrBlank()) &&
                        (name != group.name || notes != group.notes || options != group.options || tags != oldTags),
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        val patch = if (tags == oldTags) options else options.copy(tags = tags.split(',', ';').map { it.trim() }.filter(String::isNotBlank).distinct())
                        state.mutateKeePass({ it.updateGroupOptions(group.id, name, notes, patch, ws.revision) }, onSaved = { folder = false })
                    },
                ) { Text(stringResource(Res.string.providers_save)) }
            },
            dismissButton = { TextButton(onClick = { folder = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
    if (db) {
        val before = ws.databaseOptions
        var opt by remember { mutableStateOf(before) }
        var count by remember { mutableStateOf(before.historyMaxItems.toString()) }
        var size by remember { mutableStateOf(before.historyMaxBytes.toString()) }
        val maxCount = count.toIntOrNull()?.takeIf { it >= -1 }; val maxSize = size.toIntOrNull()?.takeIf { it >= -1 }
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { if (!state.busy) db = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.keepass_native_metadata)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EntryOptionText(stringResource(Res.string.database_name), opt.name) { opt = opt.copy(name = it) }
                    EntryOptionText(stringResource(Res.string.description), opt.description) { opt = opt.copy(description = it) }
                    EntryOptionText("DefaultUserName", opt.defaultUser) { opt = opt.copy(defaultUser = it) }
                    EntryOptionText("HistoryMaxItems", count) { count = it }
                    EntryOptionText("HistoryMaxSize (bytes)", size) { size = it }
                    EntryOptionSwitch(stringResource(Res.string.providers_trash), opt.recycleBinEnabled) { opt = opt.copy(recycleBinEnabled = it) }
                    if (state.problem != null) Text(stringResource(Res.string.providers_error_failed), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(
                    enabled = !state.busy && maxCount != null && maxSize != null &&
                        (opt != before || maxCount != before.historyMaxItems || maxSize != before.historyMaxBytes),
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        val patch = opt.copy(historyMaxItems = requireNotNull(maxCount), historyMaxBytes = requireNotNull(maxSize))
                        state.mutateKeePass({ it.updateDatabaseOptions(patch, ws.revision) }, onSaved = { db = false })
                    },
                    modifier = Modifier.testTag("keepass-database-properties-save"),
                ) { Text(stringResource(Res.string.providers_save)) }
            },
            dismissButton = { TextButton(enabled = !state.busy, onClick = { db = false }) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
}
