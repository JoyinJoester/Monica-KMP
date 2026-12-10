package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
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
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private fun folderLabel(action: MdbxFolderAction) = when (action) {
    MdbxFolderAction.SAVE -> Res.string.providers_rename
    MdbxFolderAction.MOVE -> Res.string.move_folder_title
    MdbxFolderAction.TRASH -> Res.string.delete
    MdbxFolderAction.RESTORE -> Res.string.providers_restore
}

private fun folderIcon(action: MdbxFolderAction) = when (action) {
    MdbxFolderAction.SAVE -> MonicaIcons.Action.edit
    MdbxFolderAction.MOVE -> MonicaIcons.Action.folder
    MdbxFolderAction.TRASH -> MonicaIcons.Action.delete
    MdbxFolderAction.RESTORE -> MonicaIcons.Action.refresh
}

@Composable
internal fun MdbxFolderActions(state: MdbxWorkspaceState, folder: MdbxFolder) {
    var menu by remember(folder) { mutableStateOf(false) }
    Box {
        DesktopTooltip(stringResource(Res.string.field_action_more)) {
            IconButton(
                onClick = { menu = true },
                enabled = state.canWrite && !state.busy,
                modifier = Modifier.testTag("mdbx-folder-menu-" + folder.id),
            ) {
                Icon(MonicaIcons.Action.more, stringResource(Res.string.field_action_more))
            }
        }
        MonicaDropdownMenu(menu, { menu = false }) {
            val actions = if (folder.deleted) listOf(MdbxFolderAction.RESTORE)
                else listOf(MdbxFolderAction.SAVE, MdbxFolderAction.MOVE, MdbxFolderAction.TRASH)
            for (action in actions) MonicaDropdownMenuItem(
                text = { Text(stringResource(folderLabel(action))) },
                leadingIcon = { Icon(folderIcon(action), null) },
                destructive = action == MdbxFolderAction.TRASH,
                onClick = {
                    menu = false; state.reviewFolder(folder, action)
                },
                modifier = Modifier.testTag("mdbx-folder-action-" + action.name),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxFolderReviewDialog(state: MdbxWorkspaceState, review: MdbxWorkspaceState.FolderReview) {
    var name by remember(review) { mutableStateOf(review.folder.title) }
    var parent by remember(review) { mutableStateOf(review.folder.parentId?.takeIf { id -> review.options.any { it.id == id } }) }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = state::dismissFolderReview,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(folderLabel(review.action))) },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(review.folder.title, style = MaterialTheme.typography.titleMedium)
                state.problem?.let { MdbxError(it) }
                when (review.action) {
                    MdbxFolderAction.SAVE -> OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(Res.string.providers_name)) },
                        singleLine = true,
                        enabled = !state.busy,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("mdbx-folder-edit-name"),
                    )
                    MdbxFolderAction.TRASH -> Text(stringResource(Res.string.mdbx_pc_change_review, review.folder.title), style = MaterialTheme.typography.bodyMedium)
                    MdbxFolderAction.MOVE, MdbxFolderAction.RESTORE -> {
                        Text(stringResource(Res.string.move_folder_destination_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val folderIndex = remember(review) { MdbxFolderIndex(review.options) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(parent == null, { parent = null }, enabled = !state.busy, label = { Text(stringResource(Res.string.move_folder_database_root_target)) })
                            for (target in review.options) FilterChip(
                                selected = parent == target.id,
                                onClick = { parent = target.id },
                                enabled = !state.busy,
                                label = { Text(folderIndex.ancestors(target.id).joinToString(" / ") { it.title }) },
                            )
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(state::dismissFolderReview, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = {
            Button(
                onClick = { state.confirmFolder(review, name, parent) },
                enabled = !state.busy &&
                    (review.action != MdbxFolderAction.SAVE || name.isNotBlank() && name.length <= 512) &&
                    (review.action != MdbxFolderAction.MOVE || review.folder.parentId != parent),
                shapes = ButtonDefaults.shapes(),
                colors = if (review.action == MdbxFolderAction.TRASH) {
                    ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                } else ButtonDefaults.buttonColors(),
                modifier = Modifier.testTag("mdbx-folder-confirm-" + review.action.name),
            ) { Text(stringResource(folderLabel(review.action))) }
        },
    )
}
