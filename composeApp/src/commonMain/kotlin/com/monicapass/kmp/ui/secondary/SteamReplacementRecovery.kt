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
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.ui.providers.BitwardenProtectedConfirmation
import com.monicapass.kmp.ui.providers.BitwardenSensitiveFocusEffect
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun steamRecoveryPhase(phase: BitwardenSteamReplacementPhase): StringResource = when (phase) {
    BitwardenSteamReplacementPhase.UPLOADING -> Res.string.pc_steam_recovery_uploading
    BitwardenSteamReplacementPhase.READY_TO_REMOVE -> Res.string.pc_steam_recovery_ready
    BitwardenSteamReplacementPhase.REMOVING -> Res.string.pc_steam_recovery_removing
    BitwardenSteamReplacementPhase.REMOVED -> Res.string.pc_steam_recovery_removed
    BitwardenSteamReplacementPhase.VERIFIED -> Res.string.pc_steam_recovery_verified
}

@Composable
internal fun SteamReplacementRecoveryEntries(state: ProviderWorkspaceState, modifier: Modifier = Modifier, activeOnly: Boolean = false) {
    val keys = state.steamReplacementRecoveryKeys.filter { !activeOnly || it == state.activeKey }
    if (keys.isEmpty()) return
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.pc_steam_recovery_title), style = MaterialTheme.typography.titleMedium)
            keys.forEach { key ->
                val record = state.connections.pendingBitwardenSteamReplacements.getValue(key)
                val account = state.connections.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == key }.account
                Text(account.email, style = MaterialTheme.typography.labelLarge)
                Text(stringResource(steamRecoveryPhase(record.phase)), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { state.openSteamReplacementRecovery(key) }, enabled = !state.busy && !state.steamReplacementRecoveryBusy,
                    modifier = Modifier.testTag("steam_session_recovery_open")) { Text(stringResource(Res.string.pc_steam_recovery_open)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SteamReplacementRecoveryDialogs(state: ProviderWorkspaceState, onVerified: () -> Unit = {}) {
    val review = state.steamReplacementRecoveryReview
    var sawReview by remember(state) { mutableStateOf(false) }
    SideEffect { if (review != null) sawReview = true }
    LaunchedEffect(state.message, state.busy, review) {
        if (sawReview && !state.busy && review == null) {
            sawReview = false
            if (state.message) onVerified()
        }
    }
    if (review == null) return
    var passwordAction by remember(review) { mutableStateOf<Boolean?>(null) }
    DisposableEffect(state) { onDispose { state.cancelSteamReplacementRecovery() } }
    fun reconcile(remove: Boolean) {
        if (review.requiresPassword) passwordAction = remove
        else state.recoverSteamReplacement(review, remove)
    }
    if (passwordAction != null) {
        BitwardenProtectedConfirmation(state, operationLabel = stringResource(if (passwordAction == true)
            Res.string.pc_steam_recovery_continue else Res.string.pc_steam_recovery_reconcile),
            title = stringResource(Res.string.pc_steam_recovery_title),
            operationNote = stringResource(Res.string.pc_steam_recovery_message),
            onConfirm = { password ->
                val remove = passwordAction == true; passwordAction = null
                state.recoverSteamReplacement(review, remove, password)
            }, onDismiss = { passwordAction = null; state.cancelSteamReplacementRecovery() })
        return
    }
    AlertDialog(onDismissRequest = state::cancelSteamReplacementRecovery,
        modifier = Modifier.testTag("steam_session_recovery_dialog"), shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.pc_steam_recovery_title)) },
        text = { SteamDialogBody(Modifier.fillMaxWidth(), maxHeight = 520.dp,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BitwardenSensitiveFocusEffect(state::cancelSteamReplacementRecovery)
            Text(review.sourceName, style = MaterialTheme.typography.labelLarge)
            Text(review.title, style = MaterialTheme.typography.titleMedium)
            val phase = state.connections.pendingBitwardenSteamReplacements[review.key]?.phase ?: review.phase
            Text(stringResource(steamRecoveryPhase(phase)), modifier = Modifier.testTag("steam_session_recovery_phase"))
            if (state.steamReplacementRecoveryBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(Res.string.pc_steam_recovery_message))
            if (state.problem != null) Text(stringResource(Res.string.pc_steam_recovery_unresolved),
                Modifier.testTag("steam_session_recovery_unresolved"), color = MaterialTheme.colorScheme.error)
            if (review.view.account.requiresReauthentication) Text(stringResource(Res.string.providers_bitwarden_reauthenticate))
            if (phase == BitwardenSteamReplacementPhase.READY_TO_REMOVE) {
                Text(stringResource(Res.string.pc_steam_recovery_continue_message))
                OutlinedButton(onClick = { reconcile(true) }, enabled = review.canContinue && !state.busy,
                    modifier = Modifier.fillMaxWidth().testTag("steam_session_recovery_continue")) {
                    Text(stringResource(Res.string.pc_steam_recovery_continue))
                }
            }
        } },
        confirmButton = {
            Button(
                onClick = { reconcile(false) },
                enabled = !state.busy && !review.view.account.requiresReauthentication,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("steam_session_recovery_reconcile"),
            ) { Text(stringResource(Res.string.pc_steam_recovery_reconcile)) }
        },
        dismissButton = { TextButton(onClick = state::cancelSteamReplacementRecovery,
            modifier = Modifier.testTag("steam_session_recovery_close")) {
            Text(stringResource(if (state.steamReplacementRecoveryBusy) Res.string.pc_steam_session_keep_progress else Res.string.close))
        } })
}
