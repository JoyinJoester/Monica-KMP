package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.screens.MasterPasswordInput
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import com.monicapass.kmp.ui.providers.BitwardenSensitiveFocusEffect
import com.monicapass.kmp.providers.bitwarden.BitwardenSteamReplacementPhase
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeSteamSessionDialogs(state: VaultAppState) {
    val review = state.steamNativeSessionReview
    if (review != null) {
        var input by remember(review) { mutableStateOf(TextFieldValue()) }
        var reveal by remember(review) { mutableStateOf(false) }
        val policy = remember(review) { VaultPasswordEnterPolicy() }
        fun submit() {
            if (!state.steamAuthBusy && (!review.requiresPassword || input.text.isNotBlank() && input.composition == null)) {
                val password = input.text.takeIf { review.requiresPassword }
                input = TextFieldValue(); reveal = false; state.confirmNativeSteamSession(review, password)
            }
        }
        AlertDialog(onDismissRequest = state::cancelSteamAuthentication, modifier = Modifier.testTag("steam_session_review"),
            shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(Res.string.pc_steam_session_review_title)) },
            text = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SteamDialogBody(Modifier.weight(1f, fill = false).testTag("steam_session_summary"),
                    maxHeight = if (review.requiresPassword) 400.dp else 520.dp,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(review.sourceName, style = MaterialTheme.typography.labelLarge)
                Text(review.title, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(Res.string.account_name), style = MaterialTheme.typography.labelLarge)
                Text(review.accountName)
                Text(stringResource(Res.string.steam_id_label), style = MaterialTheme.typography.labelLarge)
                Text(review.steamId)
                Text(stringResource(Res.string.pc_steam_session_review_message))
                if (review.requiresPassword) {
                    Text(stringResource(Res.string.pc_steam_online_write_password))
                }
                }
                if (review.requiresPassword) {
                    BitwardenSensitiveFocusEffect { input = TextFieldValue(); reveal = false; state.cancelSteamAuthentication() }
                    MasterPasswordInput(input, { value, _ -> input = value }, stringResource(Res.string.providers_bitwarden_master_password),
                        !state.steamAuthBusy, reveal, { reveal = !reveal }, ::submit, policy, Modifier.testTag("steam_session_password"))
                }
            } },
            confirmButton = {
                Button(
                    onClick = ::submit,
                    enabled = !state.steamAuthBusy && (!review.requiresPassword || input.text.isNotBlank() && input.composition == null),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("steam_session_confirm"),
                ) { Text(stringResource(Res.string.pc_steam_session_confirm)) }
            },
            dismissButton = { TextButton(onClick = state::cancelSteamAuthentication, modifier = Modifier.testTag("steam_session_cancel")) {
                Text(stringResource(Res.string.cancel)) } })
    } else if (state.steamNativeSessionWritePending) {
        val phase = state.providers.connections.pendingBitwardenSteamReplacements[state.providers.activeKey]?.phase
        AlertDialog(onDismissRequest = state::cancelSteamAuthentication, modifier = Modifier.testTag("steam_session_progress"),
            shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(Res.string.pc_steam_session_progress_title)) },
            text = { SteamDialogBody(Modifier.fillMaxWidth(), maxHeight = 520.dp,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(when (phase) {
                    null -> Res.string.pc_steam_session_preparing
                    BitwardenSteamReplacementPhase.UPLOADING -> Res.string.pc_steam_session_uploading
                    BitwardenSteamReplacementPhase.READY_TO_REMOVE -> Res.string.pc_steam_session_ready
                    BitwardenSteamReplacementPhase.REMOVING -> Res.string.pc_steam_session_removing
                    BitwardenSteamReplacementPhase.REMOVED, BitwardenSteamReplacementPhase.VERIFIED -> Res.string.pc_steam_session_verifying
                }))
                Text(stringResource(Res.string.pc_steam_session_interruption_message), style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(onClick = state::cancelSteamAuthentication, modifier = Modifier.testTag("steam_session_keep_progress")) {
                Text(stringResource(Res.string.pc_steam_session_keep_progress)) } })
    }
}
