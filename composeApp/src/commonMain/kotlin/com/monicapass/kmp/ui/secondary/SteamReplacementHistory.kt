package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.ui.providers.BitwardenProtectedConfirmation
import com.monicapass.kmp.ui.providers.BitwardenSensitiveFocusEffect
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SteamReplacementHistoryEntries(state: ProviderWorkspaceState, modifier: Modifier = Modifier, activeOnly: Boolean = false) {
    val keys = state.steamReplacementHistoryKeys.filter { !activeOnly || it == state.activeKey }
    if (keys.isEmpty()) return
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.pc_steam_history_title), style = MaterialTheme.typography.titleMedium)
            keys.forEach { key ->
                val account = state.connections.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == key }.account
                Text(account.email, style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { state.openSteamReplacementHistory(key) }, enabled = !state.busy,
                    modifier = Modifier.testTag("steam_history_open")) { Text(stringResource(Res.string.pc_steam_history_open)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SteamReplacementHistoryDialogs(state: ProviderWorkspaceState, onVerified: () -> Unit = {}) {
    var sawBusy by remember(state) { mutableStateOf(false) }
    SideEffect { if (state.steamReplacementHistoryBusy) sawBusy = true }
    LaunchedEffect(state.busy, state.message, state.steamReplacementHistoryVisible) {
        if (sawBusy && !state.busy) {
            sawBusy = false
            if (state.message && !state.steamReplacementHistoryVisible) onVerified()
        }
    }
    if (!state.steamReplacementHistoryVisible) return
    DisposableEffect(state) { onDispose { state.cancelSteamReplacementHistory() } }
    val review = state.steamReplacementHistoryReview
    var passwordVisible by remember(review) { mutableStateOf(false) }
    if (review != null && passwordVisible) {
        BitwardenProtectedConfirmation(state, title = stringResource(Res.string.pc_steam_history_restore_title),
            operationLabel = stringResource(Res.string.pc_steam_history_confirm), operationNote = stringResource(Res.string.pc_steam_history_message),
            onConfirm = { password -> passwordVisible = false; state.restoreSteamReplacementHistory(review, password) },
            onDismiss = { passwordVisible = false; state.closeSteamReplacementHistoryReview() })
        return
    }
    AlertDialog(onDismissRequest = if (review == null) state::cancelSteamReplacementHistory else state::closeSteamReplacementHistoryReview,
        modifier = Modifier.testTag(if (review == null) "steam_history_dialog" else "steam_history_review"),
        shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(if (review == null) Res.string.pc_steam_history_title else Res.string.pc_steam_history_restore_title)) },
        text = { SteamDialogBody(Modifier.fillMaxWidth(), maxHeight = 520.dp,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BitwardenSensitiveFocusEffect(state::cancelSteamReplacementHistory)
            if (review == null) {
                Text(state.activeName, style = MaterialTheme.typography.labelLarge)
                Text(stringResource(Res.string.pc_steam_history_retained))
                state.connections.bitwardenSteamReplacementHistory[state.activeKey].orEmpty().asReversed().forEach { record ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(state.bitwardenView?.ciphers?.singleOrNull { it.id == record.cipherId }?.name?.takeIf(String::isNotBlank) ?: record.cipherId,
                                style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(Res.string.pc_steam_history_revision, record.originalRevision), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { state.reviewSteamReplacementHistory(record.id) }, enabled = !state.busy,
                                modifier = Modifier.testTag("steam_history_select_${record.id}")) { Text(stringResource(Res.string.pc_steam_history_review)) }
                        }
                    }
                }
            } else {
                Text(review.sourceName, style = MaterialTheme.typography.labelLarge)
                Text(review.title, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(Res.string.pc_steam_history_revision, review.originalRevision))
                Text(stringResource(Res.string.pc_steam_history_message))
                Text(stringResource(Res.string.pc_steam_history_retained))
                if (!review.canRestore && !state.steamReplacementHistoryBusy) Text(stringResource(Res.string.pc_steam_history_unavailable),
                    color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("steam_history_unavailable"))
                if (state.steamReplacementHistoryBusy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    val phase = state.connections.pendingBitwardenSteamReplacements[state.activeKey]?.phase
                    Text(stringResource(if (phase == null) Res.string.pc_steam_session_preparing else steamRecoveryPhase(phase)),
                        modifier = Modifier.testTag("steam_history_progress"))
                    Text(stringResource(Res.string.pc_steam_session_interruption_message))
                }
            }
            if (state.problem != null) Text(stringResource(Res.string.pc_steam_history_failed), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("steam_history_failed"))
        } },
        confirmButton = { if (review != null) Button(
            onClick = {
                if (review.requiresPassword) passwordVisible = true else state.restoreSteamReplacementHistory(review)
            },
            enabled = review.canRestore && !state.busy,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.testTag("steam_history_restore"),
        ) {
            Text(stringResource(Res.string.pc_steam_history_confirm))
        } },
        dismissButton = { TextButton(onClick = {
            if (review == null) state.cancelSteamReplacementHistory() else state.closeSteamReplacementHistoryReview()
        }, modifier = Modifier.testTag("steam_history_close")) {
            Text(stringResource(if (state.steamReplacementHistoryBusy) Res.string.pc_steam_session_keep_progress else Res.string.close))
        } })
}
