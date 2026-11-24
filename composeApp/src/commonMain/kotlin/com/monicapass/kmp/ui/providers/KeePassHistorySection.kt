package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.password.passwordTimestampLabel
import com.monicapass.kmp.ui.platform.LocalAppResumed
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private data class HistoryAction(val version: NativeKeePassHistoryVersion, val delete: Boolean)

/** Display sorting never changes native indices. Mouse preview and writes are separate actions. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun KeePassHistorySection(detail: NativeKeePassEntryDetail, selectedIndex: Int?, busy: Boolean,
    writable: Boolean, onPreview: (Int?) -> Unit, onReviewVisible: (Boolean) -> Unit = {},
    onApply: (Int, String, Boolean, () -> Unit) -> Unit) {
    var action by remember(detail.entry.id, detail.sourceRevision) { mutableStateOf<HistoryAction?>(null) }
    DisposableEffect(action != null) { onReviewVisible(action != null); onDispose { onReviewVisible(false) } }
    val resumed = LocalAppResumed.current
    LaunchedEffect(resumed) { if (!resumed) action = null }
    val versions = remember(detail.historyVersions) { detail.historyVersions.newestFirst() }
    fun timestamp(version: NativeKeePassHistoryVersion) = version.modifiedAtEpochMillis?.let { passwordTimestampLabel(it) }
    Text(stringResource(Res.string.kp_history_saved_versions, versions.size), style = MaterialTheme.typography.titleMedium)
    TextButton(onClick = { onPreview(null) }, enabled = !busy, modifier = Modifier.testTag("kp-history-current")) {
        Text(stringResource(Res.string.providers_current))
    }
    versions.forEach { version ->
        OutlinedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onPreview(version.index) }, enabled = !busy,
                    modifier = Modifier.testTag("kp-history-preview-${version.index}")) {
                    Text(version.title.ifBlank { stringResource(Res.string.providers_retained_item) }, style = MaterialTheme.typography.titleSmall)
                }
                Text(timestamp(version) ?: stringResource(Res.string.kp_history_time_unknown), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(Res.string.kp_history_field_count, version.fieldCount),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (selectedIndex == version.index) Text(stringResource(Res.string.kp_history_preview), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { action = HistoryAction(version, true) }, enabled = !busy && writable,
                        modifier = Modifier.testTag("kp-history-delete-${version.index}")) { Text(stringResource(Res.string.kp_history_delete)) }
                    TextButton(onClick = { action = HistoryAction(version, false) }, enabled = !busy && writable,
                        modifier = Modifier.testTag("kp-history-restore-${version.index}")) { Text(stringResource(Res.string.providers_restore_history)) }
                }
            }
        }
    }
    action?.let { review ->
        AlertDialog(onDismissRequest = { if (!busy) action = null },
            title = { Text(stringResource(if (review.delete) Res.string.kp_history_delete else Res.string.providers_restore_history)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BitwardenSensitiveFocusEffect { action = null }
                Text(review.version.title.ifBlank { stringResource(Res.string.providers_retained_item) })
                Text(timestamp(review.version) ?: stringResource(Res.string.kp_history_time_unknown))
                Text(stringResource(if (review.delete) Res.string.kp_history_delete_message else Res.string.kp_history_restore_message))
            } },
            confirmButton = { TextButton(onClick = {
                onApply(review.version.index, detail.sourceRevision, review.delete) { action = null }
            }, enabled = !busy && writable, modifier = Modifier.testTag("kp-history-confirm")) { Text(stringResource(Res.string.confirm)) } },
            dismissButton = { TextButton(onClick = { action = null }, enabled = !busy,
                modifier = Modifier.testTag("kp-history-cancel")) { Text(stringResource(Res.string.providers_cancel)) } })
    }
}
