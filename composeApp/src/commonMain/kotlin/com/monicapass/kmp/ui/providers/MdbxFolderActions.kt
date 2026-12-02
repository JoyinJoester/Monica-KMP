package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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

private fun folderLabel(action: MdbxFolderAction) = when (action) {
    MdbxFolderAction.SAVE -> Res.string.providers_rename
    MdbxFolderAction.MOVE -> Res.string.move_folder_title
    MdbxFolderAction.TRASH -> Res.string.delete
    MdbxFolderAction.RESTORE -> Res.string.providers_restore
}
@Composable
internal fun MdbxFolderActions(state: MdbxWorkspaceState, folder: MdbxFolder) {
    var menu by remember(folder) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }, enabled = state.canWrite && !state.busy, modifier = Modifier.testTag("mdbx-folder-menu-" + folder.id)) {
            Icon(MonicaIcons.Action.more, stringResource(Res.string.field_action_more))
        }
        DropdownMenu(menu, { menu = false }) {
            val actions = if (folder.deleted) listOf(MdbxFolderAction.RESTORE)
                else listOf(MdbxFolderAction.SAVE, MdbxFolderAction.MOVE, MdbxFolderAction.TRASH)
            for (action in actions) MonicaDropdownMenuItem(text = { Text(stringResource(folderLabel(action))) }, onClick = {
                menu = false; state.reviewFolder(folder, action)
            }, modifier = Modifier.testTag("mdbx-folder-action-" + action.name))
        }
    }
}
@Composable
internal fun MdbxFolderReviewDialog(state: MdbxWorkspaceState, review: MdbxWorkspaceState.FolderReview) {
    var name by remember(review) { mutableStateOf(review.folder.title) }
    var parent by remember(review) { mutableStateOf(review.folder.parentId?.takeIf { id -> review.options.any { it.id == id } }) }
    AlertDialog(onDismissRequest = state::dismissFolderReview, title = { Text(stringResource(folderLabel(review.action))) },
        text = { Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
            Text(review.folder.title, style = MaterialTheme.typography.titleMedium)
            state.problem?.let { MdbxError(it) }
            when (review.action) {
                MdbxFolderAction.SAVE -> OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.providers_name)) },
                    singleLine = true, enabled = !state.busy, modifier = Modifier.testTag("mdbx-folder-edit-name"))
                MdbxFolderAction.TRASH -> Text(stringResource(Res.string.mdbx_pc_change_review, review.folder.title))
                MdbxFolderAction.MOVE, MdbxFolderAction.RESTORE -> {
                    Text(stringResource(Res.string.move_folder_destination_hint))
                    val folderIndex = remember(review) { MdbxFolderIndex(review.options) }
                    FilterChip(parent == null, { parent = null }, enabled = !state.busy, label = { Text(stringResource(Res.string.move_folder_database_root_target)) })
                    for (target in review.options) FilterChip(parent == target.id, { parent = target.id }, enabled = !state.busy,
                        label = { Text(folderIndex.ancestors(target.id).joinToString(" / ") { it.title }) })
                }
            }
        } },
        dismissButton = { TextButton(state::dismissFolderReview, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = { TextButton(onClick = { state.confirmFolder(review, name, parent) }, enabled = !state.busy &&
            (review.action != MdbxFolderAction.SAVE || name.isNotBlank() && name.length <= 512) &&
            (review.action != MdbxFolderAction.MOVE || review.folder.parentId != parent),
            modifier = Modifier.testTag("mdbx-folder-confirm-" + review.action.name)) { Text(stringResource(folderLabel(review.action))) } })
}
