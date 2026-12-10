package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxTreeTransferActions(state: MdbxWorkspaceState) {
    val pending = state.treeIntent
    val options = state.saved.filter { it.location != state.connection?.location && (pending == null || pending.target == it.location) }
    var open by remember(state.connection, state.folder) { mutableStateOf(false) }
    val review = state.treeReview
    NativeToolChip(
        label = if (pending != null) stringResource(Res.string.continue_action) + " · " + pending.title
            else stringResource(Res.string.providers_copy) + " / " + stringResource(Res.string.move_folder_title),
        onClick = { open = true },
        icon = MonicaIcons.Navigation.forward,
        enabled = !state.busy && options.isNotEmpty() && (pending == null || pending.source == state.connection?.location),
        modifier = Modifier.testTag("mdbx-tree-open"),
    )
    val colors = MaterialTheme.colorScheme
    if (review != null) {
        AlertDialog(
            onDismissRequest = { state.closeTreeReview(); open = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(if (review.move) Res.string.move_folder_title else Res.string.providers_copy)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        listOf(state.connection?.name.orEmpty(), review.title).joinToString(" / ") + " → " +
                            state.saved.singleOrNull { it.location == review.target }?.name.orEmpty() + " / " + stringResource(Res.string.move_folder_database_root_target),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(stringResource(Res.string.providers_folder) + ": " + review.info.folders, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(Res.string.vault_batch_delete_item_type) + ": " + review.info.items, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(Res.string.providers_attachments) + ": " + review.info.files + " (" + review.info.bytes + " B)", style = MaterialTheme.typography.bodyMedium)
                    state.problem?.let { MdbxError(it) }
                }
            },
            dismissButton = { TextButton({ state.closeTreeReview(); open = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { open = false; state.confirmTree(review) },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-tree-confirm"),
                ) { Text(stringResource(if (review.move) Res.string.move else Res.string.providers_copy)) }
            },
        )
    } else if (open) {
        var target by remember(options) { mutableStateOf(options.firstOrNull()) }
        var password by remember(target) { mutableStateOf("") }
        var key by remember(target) { mutableStateOf<ByteArray?>(null) }
        DisposableEffect(target) { onDispose { key?.fill(0) } }
        var move by remember(pending) { mutableStateOf(pending?.move ?: false) }
        AlertDialog(
            onDismissRequest = { if (!state.busy) open = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.move_folder_destination_hint)) },
            text = {
                Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (option in options) FilterChip(target == option, { target = option }, enabled = !state.busy, label = { Text(option.name) })
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(Res.string.providers_password)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().testTag("mdbx-tree-password"),
                    )
                    TextButton({ state.chooseKey { key?.fill(0); key = it } }, enabled = !state.busy) {
                        Text(stringResource(if (key == null) Res.string.providers_key_file else Res.string.mdbx_pc_key_selected))
                    }
                    if (pending == null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(!move, { move = false }, enabled = !state.busy, label = { Text(stringResource(Res.string.providers_copy)) })
                            FilterChip(move, { move = true }, enabled = !state.busy, label = { Text(stringResource(Res.string.move)) })
                        }
                    }
                    state.problem?.let { MdbxError(it) }
                }
            },
            dismissButton = { TextButton({ open = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { target?.let { state.prepareTree(it, password, key, move) } },
                    enabled = !state.busy && target != null && (password.isNotEmpty() || key != null),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-tree-preview"),
                ) { Text(stringResource(Res.string.continue_action)) }
            },
        )
    }
}
