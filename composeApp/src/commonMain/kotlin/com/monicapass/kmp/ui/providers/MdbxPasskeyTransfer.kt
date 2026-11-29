package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MdbxPasskeyPicker(state: MdbxWorkspaceState, sources: List<VaultPasskey>) {
    var selected by remember(sources) { mutableStateOf<VaultPasskey?>(null) }
    var move by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = state::dismissPasskeys, title = { Text(stringResource(Res.string.passkey)) },
        text = { Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
            Text(listOfNotNull(state.connection?.name, state.folder?.title).joinToString(" / "))
            if (sources.isEmpty()) Text(stringResource(Res.string.no_results))
            for (key in sources) FilterChip(selected == key, { selected = key }, enabled = !state.busy,
                label = { Text(listOf(key.displayTitle(), key.rpId, key.userName).distinct().joinToString(" · ")) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!move, { move = false }, enabled = !state.busy, label = { Text(stringResource(Res.string.providers_copy)) })
                FilterChip(move, { move = true }, enabled = !state.busy, label = { Text(stringResource(Res.string.move)) })
            }
            state.problem?.let { MdbxError(it) }
        } },
        dismissButton = { TextButton(state::dismissPasskeys, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = { TextButton({ selected?.let { state.transferPasskey(it, move) } }, enabled = !state.busy && selected != null,
            modifier = Modifier.testTag("mdbx-passkey-confirm")) { Text(stringResource(if (move) Res.string.move else Res.string.providers_copy)) } })
}
@Composable
internal fun MdbxPasskeyRecovery(state: MdbxWorkspaceState) {
    val plan = state.passkeyIntent ?: return
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(Res.string.passkey) + " · " + plan.original.displayTitle())
            Text(stringResource(if (plan.move) Res.string.move else Res.string.providers_copy) + " → " + (state.saved.firstOrNull { it.location == plan.location }?.name ?: "MDBX"))
            if (plan.complete) {
                if (plan.move) TextButton({ state.finishPasskeyReview(true) }, enabled = !state.busy) { Text(stringResource(Res.string.desktop_note_undo)) }
                TextButton({ state.finishPasskeyReview(false) }, enabled = !state.busy && (!plan.move || state.connection?.location == plan.location)) { Text(stringResource(Res.string.providers_close)) }
            } else {
                TextButton(state::resumePasskeyTransfer, enabled = !state.busy && state.connection?.location == plan.location) { Text(stringResource(Res.string.continue_action)) }
                TextButton(state::withdrawPasskeyPlan, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) }
            }
        }
    }
}
