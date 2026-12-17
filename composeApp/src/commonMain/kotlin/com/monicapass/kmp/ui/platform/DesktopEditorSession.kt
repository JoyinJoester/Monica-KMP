package com.monicapass.kmp.ui.platform

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.DesktopWorkspaceState
import monica_kmp.composeapp.generated.resources.*

val LocalDesktopWorkspace = staticCompositionLocalOf<DesktopWorkspaceState?> { null }
/** Independent document slots inside one authenticated desktop workspace. */
val LocalDesktopEditorNamespace = staticCompositionLocalOf { "" }

@Composable
fun <T> rememberDesktopEditorValue(slot: String, vararg keys: Any?, initial: () -> T): T {
    val workspace = LocalDesktopWorkspace.current
    val namespace = LocalDesktopEditorNamespace.current
    val scopedSlot = if (namespace.isEmpty()) slot else "$namespace/$slot"
    val value = remember(workspace, scopedSlot, *keys) { workspace?.retain(scopedSlot, keys.toList(), initial) ?: initial() }
    DisposableEffect(workspace, scopedSlot, *keys) {
        onDispose { workspace?.releaseValue(scopedSlot, keys.toList(), value) }
    }
    return value
}

@Composable
fun TrackDesktopEditorChanges(owner: String, dirty: Boolean) {
    val workspace = LocalDesktopWorkspace.current
    val token = remember(workspace, owner) { Any() }
    SideEffect { workspace?.track(owner, dirty, token) }
    DisposableEffect(workspace, owner, token) { onDispose { workspace?.release(owner, token) } }
}

@Composable
fun rememberDesktopLeave(action: () -> Unit): () -> Unit {
    val workspace = LocalDesktopWorkspace.current
    val current by rememberUpdatedState(action)
    return remember(workspace) { { workspace?.requestLeave { current() } ?: current() } }
}

@Composable
fun DesktopLeaveConfirmation(workspace: DesktopWorkspaceState) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = workspace::cancelLeave,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(monica_kmp.composeapp.generated.resources.Res.string.desktop_discard_title)) },
        text = { androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(monica_kmp.composeapp.generated.resources.Res.string.desktop_discard_message)) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = workspace::discardAndLeave) {
            androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(monica_kmp.composeapp.generated.resources.Res.string.desktop_discard_action))
        } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = workspace::cancelLeave) {
            androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(monica_kmp.composeapp.generated.resources.Res.string.cancel))
        } },
    )
}
