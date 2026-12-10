package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.ProviderProblem
import com.monicapass.kmp.ui.providers.BitwardenSensitiveFocusEffect
import com.monicapass.kmp.ui.screens.MasterPasswordInput
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProtectedSteamOnlineDialogs(state: VaultAppState) {
    val review = state.protectedSteamOnlineReview ?: return
    var input by remember(review) { mutableStateOf(TextFieldValue()) }
    var reveal by remember(review) { mutableStateOf(false) }
    val policy = remember(review) { VaultPasswordEnterPolicy() }
    fun submit() {
        if (!state.protectedSteamOnlineBusy && input.text.isNotBlank() && input.composition == null) {
            val password = input.text; input = TextFieldValue(); reveal = false
            state.confirmProtectedSteamOnline(review, password)
        }
    }
    LaunchedEffect(review) { while (state.protectedSteamOnlineReview === review) { state.expireProtectedSteamOnline(); delay(100) } }
    DisposableEffect(review) { onDispose { input = TextFieldValue(); reveal = false; state.cancelProtectedSteamOnline() } }
    AlertDialog(onDismissRequest = state::cancelProtectedSteamOnline,
        modifier = Modifier.testTag("steam_protected_online_review"), shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.pc_steam_online_read_title)) },
        text = { SteamDialogBody(Modifier.fillMaxWidth(), maxHeight = 520.dp,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BitwardenSensitiveFocusEffect { input = TextFieldValue(); reveal = false; state.cancelProtectedSteamOnline() }
            Text(review.sourceName, style = MaterialTheme.typography.labelLarge)
            Text(review.title, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.pc_steam_online_read_scope))
            Text(stringResource(Res.string.pc_steam_online_write_password))
            MasterPasswordInput(input, { value, _ -> input = value }, stringResource(Res.string.providers_bitwarden_master_password),
                !state.protectedSteamOnlineBusy, reveal, { reveal = !reveal }, ::submit, policy, Modifier.testTag("steam_protected_online_password"))
            if (state.protectedSteamOnlineBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.providers.problem?.let { problem -> Text(stringResource(if (problem == ProviderProblem.AUTHENTICATION)
                Res.string.providers_error_auth else Res.string.providers_error_failed), color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = {
            Button(
                onClick = ::submit,
                enabled = !state.protectedSteamOnlineBusy && input.text.isNotBlank() && input.composition == null,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("steam_protected_online_confirm"),
            ) { Text(stringResource(Res.string.pc_steam_online_read_open)) }
        },
        dismissButton = { TextButton(onClick = state::cancelProtectedSteamOnline,
            modifier = Modifier.testTag("steam_protected_online_cancel")) { Text(stringResource(Res.string.cancel)) } })
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProtectedSteamOnlineAccess(state: VaultAppState, nowEpochMillis: Long, modifier: Modifier = Modifier) {
    val source = state.steamNativeSource ?: return
    val expires = source.expiresAtEpochMillis ?: return
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    Surface(
        modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(24.dp),
        border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.pc_steam_online_read_remaining,
                ((expires - nowEpochMillis).coerceAtLeast(0) + 999) / 1000),
                modifier = Modifier.testTag("steam_protected_online_remaining"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(Res.string.pc_steam_online_write_password), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = state::clearSteamNativeSource, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("steam_protected_online_end")) {
                Text(stringResource(Res.string.pc_steam_online_read_end))
            }
        }
    }
}
