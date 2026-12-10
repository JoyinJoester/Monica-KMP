package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.secondary.formatEpochDate
import com.monicapass.kmp.vault.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VaultMaintenanceDialogs(state: ProviderWorkspaceState) {
    val sync = state.syncReview
    val dedup = state.dedupReview
    val recovery = state.recoveryReview
    if (sync == null && !state.maintenanceVisible) return
    val planKey = sync ?: dedup ?: recovery
    var selected by remember(planKey) { mutableStateOf(setOf<String>()) }
    var reviewed by remember(planKey) { mutableStateOf(false) }
    val title = when {
        sync != null -> Res.string.kmp_sync_review
        dedup != null -> Res.string.kmp_dedup_review
        recovery != null -> Res.string.kmp_recovery_review
        else -> Res.string.kmp_maintenance_title
    }
    val labels = when {
        sync != null -> sync.rows.map { row ->
            MaintenanceChoice(row.key, row.title, when (row.change) {
                VaultReviewChange.ADD -> Res.string.kmp_sync_add
                VaultReviewChange.CONFLICT -> Res.string.kmp_sync_conflict
                VaultReviewChange.DELETE -> Res.string.kmp_sync_delete
            }, true, row.fields)
        }
        dedup != null -> dedup.rows.map { MaintenanceChoice(it.key, it.title, Res.string.kmp_dedup_candidate, true, keeper = it.keeperTitle) }
        recovery != null -> recovery.rows.map { MaintenanceChoice(it.key, it.title, if (it.available) Res.string.kmp_recovery_available else Res.string.kmp_recovery_changed, it.available) }
        else -> emptyList()
    }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = state::clearMaintenance,
        modifier = Modifier.testTag("maintenance-dialog"),
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 510.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.problem != null) Text(stringResource(Res.string.kmp_maintenance_failed), color = colors.error)
                if (state.message) Text(stringResource(Res.string.providers_completed), color = colors.primary)
                if (planKey == null) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(Res.string.kmp_dedup_scope), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(Res.string.kmp_dedup_warning), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        FilledTonalButton(
                            onClick = state::analyzeDuplicates,
                            enabled = !state.busy,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.testTag("maintenance-analyze"),
                        ) { Text(stringResource(Res.string.kmp_dedup_analyze)) }
                        Text(stringResource(Res.string.kmp_recovery_points), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (state.recoveryPoints.isEmpty()) Text(stringResource(Res.string.kmp_maintenance_empty), color = colors.onSurfaceVariant)
                        state.recoveryPoints.reversed().forEach { point ->
                            Surface(
                                onClick = { state.previewRecovery(point.id) },
                                enabled = !state.busy,
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainerLow,
                                border = if (isDesktopUi) desktopCardBorder() else null,
                                modifier = Modifier.fillMaxWidth().testTag("maintenance-recovery-${point.id}"),
                            ) {
                                Text(
                                    stringResource(if (point.operation == "sync") Res.string.kmp_sync_review else Res.string.kmp_dedup_review) + " · " + formatEpochDate(point.createdAt),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                } else {
                    Text(stringResource(when { sync != null -> Res.string.kmp_sync_scope; recovery != null -> Res.string.kmp_recovery_scope; else -> Res.string.kmp_dedup_warning }),
                        Modifier.heightIn(max = 130.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (sync != null || dedup != null) Text(stringResource(Res.string.kmp_maintenance_retained, sync?.retained ?: dedup!!.retained), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (labels.isEmpty()) Text(stringResource(Res.string.kmp_maintenance_empty), color = colors.onSurfaceVariant)
                    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 270.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(labels, key = { it.key }) { row ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainerLow,
                                border = if (isDesktopUi) desktopCardBorder() else null,
                            ) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(row.key in selected, { checked -> selected = if (checked) selected + row.key else selected - row.key },
                                        enabled = !state.busy && row.enabled, modifier = Modifier.testTag("maintenance-select-${row.key}"))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(row.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(stringResource(row.reason), style = MaterialTheme.typography.bodySmall, color = colors.primary)
                                        row.keeper?.let { Text(stringResource(Res.string.kmp_dedup_keeper, it), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                                        if (row.fields.isNotEmpty()) Text(row.fields.map { stringResource(when (it) {
                                            VaultReviewField.ACCOUNT -> Res.string.kmp_sync_field_account
                                            VaultReviewField.WEBSITE -> Res.string.kmp_sync_field_website
                                            VaultReviewField.NOTES -> Res.string.kmp_sync_field_notes
                                            VaultReviewField.FIELDS -> Res.string.kmp_sync_field_fields
                                            VaultReviewField.HISTORY -> Res.string.kmp_sync_field_history
                                            VaultReviewField.ATTACHMENTS -> Res.string.kmp_sync_field_attachments
                                            VaultReviewField.OTHER -> Res.string.kmp_sync_field_other
                                        }) }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(reviewed, { reviewed = it }, enabled = !state.busy, modifier = Modifier.testTag("maintenance-reviewed"))
                        Text(stringResource(Res.string.kmp_maintenance_reviewed), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }, confirmButton = {
            if (planKey != null) Button(
                onClick = {
                    when { sync != null -> state.applySync(selected); dedup != null -> state.applyDuplicates(selected); recovery != null -> state.applyRecovery(selected) }
                },
                enabled = !state.busy && reviewed && selected.isNotEmpty(),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("maintenance-confirm"),
            ) {
                Text(stringResource(when { sync != null -> Res.string.kmp_sync_apply; dedup != null -> Res.string.kmp_dedup_apply; else -> Res.string.kmp_recovery_apply }))
            }
        }, dismissButton = { TextButton(onClick = state::clearMaintenance, modifier = Modifier.testTag("maintenance-cancel")) { Text(stringResource(Res.string.providers_cancel)) } })
}

private data class MaintenanceChoice(val key: String, val title: String, val reason: org.jetbrains.compose.resources.StringResource,
    val enabled: Boolean, val fields: List<VaultReviewField> = emptyList(), val keeper: String? = null)
