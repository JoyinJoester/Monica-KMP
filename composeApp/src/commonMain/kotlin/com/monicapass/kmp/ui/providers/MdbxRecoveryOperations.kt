package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.MdbxPendingOperation
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MdbxRecoveryOperations(state: MdbxWorkspaceState) {
    val operation = state.pendingOperations.firstOrNull { !it.reviewed } ?: state.pendingOperations.first()
    val unknown = operation.status == "UNKNOWN"
    var newActionReview by remember { mutableStateOf<List<MdbxPendingOperation>?>(null) }
    newActionReview?.let { reviewed ->
        AlertDialog(onDismissRequest = { newActionReview = null },
            title = { Text(stringResource(Res.string.mdbx_operation_new_action)) },
            text = { Text(stringResource(Res.string.mdbx_operation_duplicate_warning)) },
            confirmButton = { TextButton(onClick = { newActionReview = null; state.authorizeNewAction(reviewed) },
                modifier = Modifier.testTag("mdbx-operation-new-confirm")) { Text(stringResource(Res.string.mdbx_operation_allow_once)) } },
            dismissButton = { TextButton(onClick = { newActionReview = null }) { Text(stringResource(Res.string.providers_cancel)) } })
    }
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("mdbx-operation-recovery")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.mdbx_operation_review), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(when {
                unknown -> Res.string.mdbx_operation_unknown
                operation.status == "COMMITTED" -> Res.string.mdbx_operation_committed
                else -> Res.string.mdbx_operation_not_applied
            }))
            if (!operation.reviewed) TextButton(onClick = { state.reviewOperation(operation) }, enabled = !state.busy,
                modifier = Modifier.testTag("mdbx-operation-review")) {
                Text(stringResource(if (unknown) Res.string.mdbx_operation_keep_unknown else Res.string.mdbx_operation_acknowledge))
            }
            if (unknown && state.canWrite && !state.newActionAllowed) TextButton(onClick = {
                newActionReview = state.pendingOperations.filter { it.status == "UNKNOWN" }
            }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-operation-new-action")) {
                Text(stringResource(Res.string.mdbx_operation_new_action))
            }
        }
    }
}
