package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxPasskeyPicker(state: MdbxWorkspaceState, sources: List<VaultPasskey>) {
    var selected by remember(sources) { mutableStateOf<VaultPasskey?>(null) }
    var move by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = state::dismissPasskeys,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.passkey)) },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NativeBadgePill(
                    label = listOfNotNull(state.connection?.name, state.folder?.title).joinToString(" / "),
                    icon = MonicaIcons.Action.folder,
                )
                if (sources.isEmpty()) Text(stringResource(Res.string.no_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (key in sources) FilterChip(
                        selected = selected == key,
                        onClick = { selected = key },
                        enabled = !state.busy,
                        label = { Text(listOf(key.displayTitle(), key.rpId, key.userName).distinct().joinToString(" · ")) },
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!move, { move = false }, enabled = !state.busy, label = { Text(stringResource(Res.string.providers_copy)) })
                    FilterChip(move, { move = true }, enabled = !state.busy, label = { Text(stringResource(Res.string.move)) })
                }
                state.problem?.let { MdbxError(it) }
            }
        },
        dismissButton = { TextButton(state::dismissPasskeys, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = {
            Button(
                onClick = { selected?.let { state.transferPasskey(it, move) } },
                enabled = !state.busy && selected != null,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("mdbx-passkey-confirm"),
            ) { Text(stringResource(if (move) Res.string.move else Res.string.providers_copy)) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxPasskeyRecovery(state: MdbxWorkspaceState) {
    val plan = state.passkeyIntent ?: return
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        border = if (isDesktopUi) BorderStroke(1.dp, colors.tertiary.copy(alpha = 0.28f)) else null,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(MonicaIcons.Navigation.passkey, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(Res.string.passkey) + " · " + plan.original.displayTitle(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(
                stringResource(if (plan.move) Res.string.move else Res.string.providers_copy) + " → " + (state.saved.firstOrNull { it.location == plan.location }?.name ?: "MDBX"),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (plan.complete) {
                    if (plan.move) OutlinedButton({ state.finishPasskeyReview(true) }, enabled = !state.busy, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(Res.string.desktop_note_undo))
                    }
                    FilledTonalButton({ state.finishPasskeyReview(false) }, enabled = !state.busy && (!plan.move || state.connection?.location == plan.location), shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(Res.string.providers_close))
                    }
                } else {
                    FilledTonalButton(state::resumePasskeyTransfer, enabled = !state.busy && state.connection?.location == plan.location, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(Res.string.continue_action))
                    }
                    TextButton(state::withdrawPasskeyPlan, enabled = !state.busy) {
                        Text(stringResource(Res.string.providers_cancel))
                    }
                }
            }
        }
    }
}
