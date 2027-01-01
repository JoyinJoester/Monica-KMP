package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun KeePassComparisonAction(state: ProviderWorkspaceState, showTrigger: Boolean = true) {
    if (showTrigger) NativeToolChip(
        label = stringResource(Res.string.db_compare_title),
        onClick = state::chooseKeePassComparison,
        icon = MonicaIcons.Action.sync,
        enabled = !state.busy && !state.writeFrozen,
        modifier = Modifier.testTag("keepass-compare"),
    )
    val other = state.comparisonTarget ?: return
    val plan = state.comparisonPlan
    val colors = MaterialTheme.colorScheme
    if (plan == null) {
        var password by remember(other) { mutableStateOf("") }
        var key by remember(other) { mutableStateOf<ByteArray?>(null) }
        DisposableEffect(key) { val owned = key; onDispose { owned?.fill(0) } }
        AlertDialog(
            onDismissRequest = { if (!state.busy) state.closeKeePassComparison() },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.db_compare_start)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(if (state.keepassWorkspace?.security != null) Res.string.kp_compare_intro else Res.string.db_compare_intro), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Text(other, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        password, { password = it },
                        modifier = Modifier.fillMaxWidth().testTag("keepass-compare-auth"),
                        singleLine = true, enabled = !state.busy, shape = RoundedCornerShape(16.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(Res.string.providers_password)) },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { state.chooseKeyFile { key = it.bytes } }, enabled = !state.busy, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(if (key == null) Res.string.db_compare_key_file else Res.string.db_compare_key_selected))
                        }
                        if (key != null) TextButton(onClick = { key = null }, enabled = !state.busy) { Text(stringResource(Res.string.db_compare_remove_key)) }
                    }
                    CompareError(state)
                }
            },
            confirmButton = {
                Button(
                    onClick = { state.reviewKeePassComparison(password, key?.copyOf()) },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("keepass-compare-start"),
                ) { Text(stringResource(Res.string.db_compare_start)) }
            },
            dismissButton = { TextButton(onClick = state::closeKeePassComparison, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
        return
    }
    var choices by remember(plan) { mutableStateOf(mapOf<String, CompareChoice>()) }
    var sync by remember(plan) { mutableStateOf(false) }
    var output by remember(plan) { mutableStateOf(false) }
    var filter by remember(plan) { mutableIntStateOf(1) }
    val pending = plan.rows.count { (choices[it.id] ?: it.defaultChoice) == null }
    if (sync) {
        AlertDialog(
            onDismissRequest = { if (!state.busy) sync = false }, shape = DesktopExpressive.dialog,
            containerColor = colors.surfaceContainerHigh,
            title = { Text(stringResource(Res.string.kp_sync)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(state.localConnection?.location ?: plan.leftName, style = MaterialTheme.typography.titleSmall)
                    Text(state.comparisonLocation ?: plan.rightName, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(Res.string.kp_sync_note))
                    val omitted = plan.rows.filter { row ->
                        val pick = choices[row.id] ?: row.defaultChoice
                        row.change == CompareChange.ONLY_LEFT && pick == CompareChoice.RIGHT ||
                            row.change == CompareChange.ONLY_RIGHT && pick == CompareChoice.LEFT
                    }
                    if (omitted.isNotEmpty()) {
                        Text(stringResource(Res.string.kp_sync_omit), color = colors.error)
                        omitted.forEach { Text(it.title, style = MaterialTheme.typography.bodyMedium) }
                    }
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (state.problem != null) Text(stringResource(Res.string.providers_error_failed), color = colors.error)
                }
            },
            confirmButton = {
                Button(onClick = { state.synchronizeKeePass(choices) }, enabled = !state.busy && state.canSyncKeePass,
                    modifier = Modifier.testTag("kp-sync-confirm"), shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.kp_sync))
                }
            },
            dismissButton = { TextButton(onClick = { sync = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
        return
    }
    if (output) {
        var password by remember { mutableStateOf("") }
        var repeated by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!state.busy) output = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.db_compare_output_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(Res.string.db_compare_output_info), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    listOf(false, true).forEach { repeat ->
                        OutlinedTextField(
                            if (repeat) repeated else password,
                            { if (repeat) repeated = it else password = it },
                            modifier = Modifier.fillMaxWidth().testTag(if (repeat) "keepass-compare-repeat" else "keepass-compare-password"),
                            enabled = !state.busy, singleLine = true, shape = RoundedCornerShape(16.dp),
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text(stringResource(if (repeat) Res.string.db_compare_repeat_password else Res.string.db_compare_output_password)) },
                        )
                    }
                    if (repeated.isNotEmpty() && repeated != password) Text(stringResource(Res.string.db_compare_password_mismatch), color = colors.error, style = MaterialTheme.typography.bodySmall)
                    CompareError(state)
                }
            },
            confirmButton = {
                Button(
                    onClick = { state.writeKeePassComparison(choices, password) },
                    modifier = Modifier.testTag("keepass-compare-write"),
                    shapes = ButtonDefaults.shapes(),
                    enabled = !state.busy && password.isNotEmpty() && repeated == password,
                ) { Text(stringResource(Res.string.db_compare_write)) }
            },
            dismissButton = { TextButton(onClick = { output = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { if (!state.busy) state.closeKeePassComparison() },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.db_compare_review)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plan.leftName + " / " + plan.rightName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(Res.string.db_compare_count, plan.rows.size, pending), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                for (problem in plan.blockers) Text(stringResource(when (problem) {
                    CompareProblem.IDENTITY_CONFLICT -> Res.string.db_compare_problem_identity
                    CompareProblem.UNRESOLVED_REFERENCE -> Res.string.db_compare_problem_reference
                    CompareProblem.HISTORY_INCOMPATIBLE -> Res.string.db_compare_problem_history
                    else -> Res.string.db_compare_problem_unsupported
                }), color = colors.error, style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Res.string.db_compare_all, Res.string.db_compare_differences, Res.string.db_compare_pending).forEachIndexed { i, label ->
                        FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(stringResource(label)) })
                    }
                }
                val rows = plan.rows.filter { when (filter) { 0 -> true; 1 -> it.change != CompareChange.UNCHANGED; else -> it.defaultChoice == null && it.id !in choices } }
                if (rows.isEmpty()) Text(stringResource(Res.string.db_compare_empty), color = colors.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(rows, key = { it.id }) { row ->
                        var expanded by remember(row.id) { mutableStateOf(false) }
                        var reveal by remember(row.id) { mutableStateOf(false) }
                        BitwardenSensitiveFocusEffect { reveal = false }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surfaceContainerLow,
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(row.title.ifBlank { row.kind }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                if (row.path.isNotBlank()) Text(row.path, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                Text(stringResource(when (row.change) {
                                    CompareChange.ONLY_LEFT -> Res.string.db_compare_only_left
                                    CompareChange.ONLY_RIGHT -> Res.string.db_compare_only_right
                                    CompareChange.CHANGED -> Res.string.db_compare_changed
                                    CompareChange.UNCHANGED -> Res.string.db_compare_unchanged
                                    CompareChange.DELETION -> Res.string.db_compare_deletion
                                    CompareChange.BLOCKED -> Res.string.db_compare_blocked
                                }), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                                if (row.change == CompareChange.ONLY_LEFT || row.change == CompareChange.ONLY_RIGHT)
                                    Text(stringResource(Res.string.db_compare_choice_omits), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    row.allowedChoices.forEach { pick ->
                                        FilterChip(
                                            selected = (choices[row.id] ?: row.defaultChoice) == pick,
                                            modifier = Modifier.testTag("keepass-compare-${row.id}-${pick.name}"),
                                            onClick = { choices = choices + (row.id to pick) },
                                            label = {
                                                Text(stringResource(when (pick) {
                                                    CompareChoice.LEFT -> Res.string.db_compare_use_left
                                                    CompareChoice.RIGHT -> Res.string.db_compare_use_right
                                                    CompareChoice.BOTH -> Res.string.db_compare_both
                                                }))
                                            },
                                        )
                                    }
                                }
                                if (row.fields.isNotEmpty()) TextButton(onClick = { expanded = !expanded; reveal = false }) {
                                    Text(stringResource(if (expanded) Res.string.db_compare_hide else Res.string.db_compare_differences))
                                }
                                if (expanded) {
                                    TextButton(onClick = { reveal = !reveal }) { Text(stringResource(if (reveal) Res.string.db_compare_hide else Res.string.db_compare_reveal)) }
                                    val missing = stringResource(Res.string.db_compare_absent)
                                    row.fields.forEach { f ->
                                        Text(listOfNotNull(f.historyIndex?.let { "#$it" }, f.name).joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                                        fun shown(v: String?): String = when { v == null -> missing; f.sensitive && !reveal -> "••••••••"; else -> v }
                                        Text(plan.leftName + ": " + shown(f.left), style = MaterialTheme.typography.bodySmall)
                                        Text(plan.rightName + ": " + shown(f.right), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val ready = !state.busy && pending == 0 && plan.blockers.isEmpty()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.canSyncKeePass) FilledTonalButton(
                    enabled = ready, modifier = Modifier.testTag("kp-sync"), onClick = { sync = true },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer),
                ) { Text(stringResource(Res.string.kp_sync)) }
                Button(
                    enabled = ready,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("keepass-compare-preview"),
                    onClick = { output = true },
                ) { Text(stringResource(Res.string.db_compare_preview)) }
            }
        },
        dismissButton = { TextButton(onClick = state::closeKeePassComparison, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
    )
}

@Composable
private fun CompareError(state: ProviderWorkspaceState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.problem != null) Text(stringResource(if (state.problem == com.monicapass.kmp.presentation.ProviderProblem.CONFLICT)
        Res.string.db_compare_problem_changed else Res.string.db_compare_failed), color = MaterialTheme.colorScheme.error)
}
