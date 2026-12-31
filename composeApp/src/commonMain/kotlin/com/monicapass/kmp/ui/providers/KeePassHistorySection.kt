package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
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
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.passwordTimestampLabel
import com.monicapass.kmp.ui.platform.LocalAppResumed
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private data class HistoryAction(val version: NativeKeePassHistoryVersion, val delete: Boolean)

/** Display sorting never changes native indices. Mouse preview and writes are separate actions. */
@Composable
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
internal fun KeePassHistorySection(
    detail: NativeKeePassEntryDetail,
    selectedIndex: Int?,
    busy: Boolean,
    writable: Boolean,
    onPreview: (Int?) -> Unit,
    onReviewVisible: (Boolean) -> Unit = {},
    page: ProviderWorkspaceState.KeePassHistoryPage? = null,
    onPage: (Int) -> Unit = {},
    onApply: (Int, String, Boolean, () -> Unit) -> Unit,
) {
    var action by remember(detail.entry.id, detail.sourceRevision) { mutableStateOf<HistoryAction?>(null) }
    DisposableEffect(action != null) { onReviewVisible(action != null); onDispose { onReviewVisible(false) } }
    val resumed = LocalAppResumed.current
    LaunchedEffect(resumed) { if (!resumed) action = null }
    val versions = page?.versions ?: remember(detail.historyVersions) { detail.historyVersions.newestFirst() }
    fun timestamp(version: NativeKeePassHistoryVersion) = version.modifiedAtEpochMillis?.let { passwordTimestampLabel(it) }
    val colors = MaterialTheme.colorScheme

    NativeDetailSectionCard(
        title = stringResource(Res.string.kp_history_saved_versions, detail.entry.historyCount),
        icon = MonicaIcons.Action.history,
        headerTrailing = {
            NativeToolChip(
                label = stringResource(Res.string.providers_current),
                onClick = { onPreview(null) },
                enabled = !busy,
                emphasized = selectedIndex == null,
                modifier = Modifier.testTag("kp-history-current"),
            )
        },
    ) {
        if (detail.entry.historyCount > KEEPASS_HISTORY_PAGE_SIZE) {
            if (page == null) {
                FilledTonalButton(onClick = { onPage(0) }, enabled = !busy,
                    modifier = Modifier.testTag("kp-history-expand")) { Text(stringResource(Res.string.expand)) }
            } else {
                val pages = (detail.entry.historyCount - 1) / KEEPASS_HISTORY_PAGE_SIZE + 1
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = { onPage(page.number - 1) }, enabled = !busy && page.number > 0,
                        modifier = Modifier.testTag("kp-history-previous")) {
                        Icon(MonicaIcons.Navigation.back, stringResource(Res.string.desktop_shortcut_previous_page))
                    }
                    Text("${page.number + 1} / $pages", style = MaterialTheme.typography.labelLarge)
                    FilledTonalIconButton(onClick = { onPage(page.number + 1) }, enabled = !busy && page.number + 1 < pages,
                        modifier = Modifier.testTag("kp-history-next")) {
                        Icon(MonicaIcons.Navigation.forward, stringResource(Res.string.desktop_shortcut_next_page))
                    }
                }
            }
        }
        versions.forEach { version ->
            val previewing = selectedIndex == version.index
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (previewing) colors.secondaryContainer.copy(alpha = 0.65f) else colors.surfaceContainer,
                border = if (isDesktopUi && previewing) BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.55f)) else null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            onClick = { onPreview(version.index) },
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f, fill = false).testTag("kp-history-preview-${version.index}"),
                        ) {
                            Text(
                                version.title.ifBlank { stringResource(Res.string.providers_retained_item) },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (previewing) {
                            NativeBadgePill(
                                label = stringResource(Res.string.kp_history_preview),
                                containerColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            timestamp(version) ?: stringResource(Res.string.kp_history_time_unknown),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            stringResource(Res.string.kp_history_field_count, version.fieldCount),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { action = HistoryAction(version, false) },
                            enabled = !busy && writable,
                            modifier = Modifier.testTag("kp-history-restore-${version.index}"),
                        ) {
                            Text(stringResource(Res.string.providers_restore_history))
                        }
                        TextButton(
                            onClick = { action = HistoryAction(version, true) },
                            enabled = !busy && writable,
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                            modifier = Modifier.testTag("kp-history-delete-${version.index}"),
                        ) {
                            Text(stringResource(Res.string.kp_history_delete))
                        }
                    }
                }
            }
        }
    }

    action?.let { review ->
        AlertDialog(
            onDismissRequest = { if (!busy) action = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(if (review.delete) Res.string.kp_history_delete else Res.string.providers_restore_history)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BitwardenSensitiveFocusEffect { action = null }
                    Text(review.version.title.ifBlank { stringResource(Res.string.providers_retained_item) }, style = MaterialTheme.typography.titleMedium)
                    Text(timestamp(review.version) ?: stringResource(Res.string.kp_history_time_unknown), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(stringResource(if (review.delete) Res.string.kp_history_delete_message else Res.string.kp_history_restore_message))
                }
            },
            confirmButton = {
                Button(
                    onClick = { onApply(review.version.index, detail.sourceRevision, review.delete) { action = null } },
                    enabled = !busy && writable,
                    shapes = ButtonDefaults.shapes(),
                    colors = if (review.delete) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError) else ButtonDefaults.buttonColors(),
                    modifier = Modifier.testTag("kp-history-confirm"),
                ) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { action = null }, enabled = !busy, modifier = Modifier.testTag("kp-history-cancel")) {
                    Text(stringResource(Res.string.providers_cancel))
                }
            },
        )
    }
}
