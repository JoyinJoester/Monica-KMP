package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.keepass.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeePassComparisonAction(state: ProviderWorkspaceState) {
    TextButton(onClick = state::chooseKeePassComparison, enabled = !state.busy && !state.writeFrozen,
        modifier = Modifier.padding(horizontal = 12.dp).testTag("keepass-compare")) {
        Text(stringResource(Res.string.db_compare_title))
    }
    val other = state.comparisonTarget ?: return
    val plan = state.comparisonPlan
    if (plan == null) {
        var password by remember(other) { mutableStateOf("") }
        var key by remember(other) { mutableStateOf<ByteArray?>(null) }
        DisposableEffect(key) { val owned = key; onDispose { owned?.fill(0) } }
        AlertDialog(onDismissRequest = { if (!state.busy) state.closeKeePassComparison() },
            title = { Text(stringResource(Res.string.db_compare_start)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.db_compare_intro))
                Text(other, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(password, { password = it }, modifier = Modifier.testTag("keepass-compare-auth"), singleLine = true, enabled = !state.busy,
                    visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(Res.string.providers_password)) })
                TextButton(onClick = { state.chooseKeyFile { key = it.bytes } }, enabled = !state.busy) {
                    Text(stringResource(if (key == null) Res.string.db_compare_key_file else Res.string.db_compare_key_selected))
                }
                if (key != null) TextButton(onClick = { key = null }, enabled = !state.busy) { Text(stringResource(Res.string.db_compare_remove_key)) }
                CompareError(state)
            } }, confirmButton = { Button(onClick = { state.reviewKeePassComparison(password, key?.copyOf()) },
                enabled = !state.busy, modifier = Modifier.testTag("keepass-compare-start")) { Text(stringResource(Res.string.db_compare_start)) } },
            dismissButton = { TextButton(onClick = state::closeKeePassComparison, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
        return
    }
    var choices by remember(plan) { mutableStateOf(mapOf<String, CompareChoice>()) }
    var output by remember(plan) { mutableStateOf(false) }
    var filter by remember(plan) { mutableIntStateOf(1) }
    val pending = plan.rows.count { (choices[it.id] ?: it.defaultChoice) == null }
    if (output) {
        var password by remember { mutableStateOf("") }
        var repeated by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!state.busy) output = false },
            title = { Text(stringResource(Res.string.db_compare_output_title)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.db_compare_output_info))
                listOf(false, true).forEach { repeat ->
                    OutlinedTextField(if (repeat) repeated else password, { if (repeat) repeated = it else password = it },
                        modifier = Modifier.testTag(if (repeat) "keepass-compare-repeat" else "keepass-compare-password"),
                        enabled = !state.busy, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(if (repeat) Res.string.db_compare_repeat_password else Res.string.db_compare_output_password)) })
                }
                if (repeated.isNotEmpty() && repeated != password) Text(stringResource(Res.string.db_compare_password_mismatch))
                CompareError(state)
            } }, confirmButton = { Button(onClick = { state.writeKeePassComparison(choices, password) },
                modifier = Modifier.testTag("keepass-compare-write"), enabled = !state.busy && password.isNotEmpty() && repeated == password) { Text(stringResource(Res.string.db_compare_write)) } },
            dismissButton = { TextButton(onClick = { output = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
        return
    }
    AlertDialog(onDismissRequest = { if (!state.busy) state.closeKeePassComparison() },
        title = { Text(stringResource(Res.string.db_compare_review)) },
        text = { Column(Modifier.fillMaxWidth()) {
            Text(plan.leftName + " / " + plan.rightName)
            Text(stringResource(Res.string.db_compare_count, plan.rows.size, pending))
            for (problem in plan.blockers) Text(stringResource(when (problem) {
                CompareProblem.IDENTITY_CONFLICT -> Res.string.db_compare_problem_identity
                CompareProblem.UNRESOLVED_REFERENCE -> Res.string.db_compare_problem_reference
                CompareProblem.HISTORY_INCOMPATIBLE -> Res.string.db_compare_problem_history
                else -> Res.string.db_compare_problem_unsupported
            }), color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Res.string.db_compare_all, Res.string.db_compare_differences, Res.string.db_compare_pending).forEachIndexed { i, label ->
                    FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(stringResource(label)) })
                }
            }
            val rows = plan.rows.filter { when (filter) { 0 -> true; 1 -> it.change != CompareChange.UNCHANGED; else -> it.defaultChoice == null && it.id !in choices } }
            if (rows.isEmpty()) Text(stringResource(Res.string.db_compare_empty))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.id }) { row ->
                    var expanded by remember(row.id) { mutableStateOf(false) }
                    var reveal by remember(row.id) { mutableStateOf(false) }
                    BitwardenSensitiveFocusEffect { reveal = false }
                    OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                        Text(row.title.ifBlank { row.kind }, style = MaterialTheme.typography.titleSmall)
                        if (row.path.isNotBlank()) Text(row.path)
                        Text(stringResource(when (row.change) {
                            CompareChange.ONLY_LEFT -> Res.string.db_compare_only_left
                            CompareChange.ONLY_RIGHT -> Res.string.db_compare_only_right
                            CompareChange.CHANGED -> Res.string.db_compare_changed
                            CompareChange.UNCHANGED -> Res.string.db_compare_unchanged
                            CompareChange.DELETION -> Res.string.db_compare_deletion
                            CompareChange.BLOCKED -> Res.string.db_compare_blocked
                        }))
                        if (row.change == CompareChange.ONLY_LEFT || row.change == CompareChange.ONLY_RIGHT)
                            Text(stringResource(Res.string.db_compare_choice_omits), style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.allowedChoices.forEach { pick ->
                            FilterChip(selected = (choices[row.id] ?: row.defaultChoice) == pick,
                                modifier = Modifier.testTag("keepass-compare-${row.id}-${pick.name}"), onClick = { choices = choices + (row.id to pick) }, label = {
                                    Text(stringResource(when (pick) { CompareChoice.LEFT -> Res.string.db_compare_use_left; CompareChoice.RIGHT -> Res.string.db_compare_use_right; CompareChoice.BOTH -> Res.string.db_compare_both }))
                                })
                        } }
                        if (row.fields.isNotEmpty()) TextButton(onClick = { expanded = !expanded; reveal = false }) {
                            Text(stringResource(if (expanded) Res.string.db_compare_hide else Res.string.db_compare_differences))
                        }
                        if (expanded) {
                            TextButton(onClick = { reveal = !reveal }) { Text(stringResource(if (reveal) Res.string.db_compare_hide else Res.string.db_compare_reveal)) }
                            val missing = stringResource(Res.string.db_compare_absent)
                            row.fields.forEach { f ->
                                Text(listOfNotNull(f.historyIndex?.let { "#$it" }, f.name).joinToString(" · "), style = MaterialTheme.typography.labelLarge)
                                fun shown(v: String?): String = when { v == null -> missing; f.sensitive && !reveal -> "••••••••"; else -> v }
                                Text(plan.leftName + ": " + shown(f.left))
                                Text(plan.rightName + ": " + shown(f.right))
                            }
                        }
                    } }
                }
            }
        } }, confirmButton = { Button(enabled = !state.busy && pending == 0 && plan.blockers.isEmpty(),
            modifier = Modifier.testTag("keepass-compare-preview"), onClick = { output = true }) { Text(stringResource(Res.string.db_compare_preview)) } },
        dismissButton = { TextButton(onClick = state::closeKeePassComparison, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
}

@Composable private fun CompareError(state: ProviderWorkspaceState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.problem != null) Text(stringResource(if (state.problem == com.monicapass.kmp.presentation.ProviderProblem.CONFLICT)
        Res.string.db_compare_problem_changed else Res.string.db_compare_failed), color = MaterialTheme.colorScheme.error)
}
