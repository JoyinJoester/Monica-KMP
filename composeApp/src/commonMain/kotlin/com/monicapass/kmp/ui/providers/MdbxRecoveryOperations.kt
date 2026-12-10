package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.MdbxPendingOperation
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxRecoveryOperations(state: MdbxWorkspaceState) {
    val operation = state.pendingOperations.firstOrNull { !it.reviewed } ?: state.pendingOperations.first()
    val unknown = operation.status == "UNKNOWN"
    var newActionReview by remember { mutableStateOf<List<MdbxPendingOperation>?>(null) }
    val colors = MaterialTheme.colorScheme
    newActionReview?.let { reviewed ->
        AlertDialog(
            onDismissRequest = { newActionReview = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.mdbx_operation_new_action)) },
            text = { Text(stringResource(Res.string.mdbx_operation_duplicate_warning)) },
            confirmButton = {
                Button(
                    onClick = { newActionReview = null; state.authorizeNewAction(reviewed) },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-operation-new-confirm"),
                ) { Text(stringResource(Res.string.mdbx_operation_allow_once)) }
            },
            dismissButton = { TextButton(onClick = { newActionReview = null }) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("mdbx-operation-recovery"),
        shape = RoundedCornerShape(18.dp),
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        border = if (isDesktopUi) BorderStroke(1.dp, colors.tertiary.copy(alpha = 0.28f)) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(MonicaIcons.Field.security, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(Res.string.mdbx_operation_review), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(
                stringResource(when {
                    unknown -> Res.string.mdbx_operation_unknown
                    operation.status == "COMMITTED" -> Res.string.mdbx_operation_committed
                    else -> Res.string.mdbx_operation_not_applied
                }),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!operation.reviewed) {
                    FilledTonalButton(
                        onClick = { state.reviewOperation(operation) },
                        enabled = !state.busy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.testTag("mdbx-operation-review"),
                    ) {
                        Text(stringResource(if (unknown) Res.string.mdbx_operation_keep_unknown else Res.string.mdbx_operation_acknowledge))
                    }
                }
                if (unknown && state.canWrite && !state.newActionAllowed) {
                    OutlinedButton(
                        onClick = { newActionReview = state.pendingOperations.filter { it.status == "UNKNOWN" } },
                        enabled = !state.busy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.testTag("mdbx-operation-new-action"),
                    ) {
                        Text(stringResource(Res.string.mdbx_operation_new_action))
                    }
                }
            }
        }
    }
}
