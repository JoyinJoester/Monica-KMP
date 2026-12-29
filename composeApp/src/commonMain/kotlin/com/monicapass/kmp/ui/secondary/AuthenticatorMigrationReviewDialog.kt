package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.AuthenticatorMigrationFailure
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.presentation.VaultAppState
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AuthenticatorMigrationDialogs(state: VaultAppState) {
    state.pendingAuthenticatorMigration?.let { plan ->
        var selected by remember(plan) { mutableStateOf(plan.items.filter {
            it.id !in plan.duplicateIds && plan.existingIds[it.id].orEmpty().isEmpty()
        }.map { it.id }.toSet()) }
        val regular = plan.items.filter { it.id !in plan.duplicateIds && plan.existingIds[it.id].orEmpty().isEmpty() }
        val allRegularSelected = regular.isNotEmpty() && regular.all { it.id in selected }
        val busy = state.authenticatorMigrationBusy
        val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
        if (desktop) com.monicapass.kmp.ui.TrackDesktopModal()
        Dialog(onDismissRequest = state::dismissAuthenticatorMigration,
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp).widthIn(max = 600.dp)
                .heightIn(max = 720.dp)
                .then(if (desktop) com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(Unit, modal = true) else Modifier)
                .testTag("auth_migration_review"),
                shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = if (desktop) 0.dp else 6.dp, shadowElevation = if (desktop) 16.dp else 10.dp) {
                Column(Modifier.padding(top = 24.dp, bottom = 16.dp)) {
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.totp_migration_review_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(Res.string.totp_migration_review_summary, plan.items.size, selected.size),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val category = plan.items.first().categoryId?.let { id -> state.categoryRecords.firstOrNull { it.id == id }?.name }
                        Text("Monica" + (category?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium)
                        if (state.authenticatorMigrationSaveFailed) Text(stringResource(Res.string.google_migration_save_failed),
                            color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("auth_migration_save_error"))
                        if (state.authenticatorMigrationReviewChanged) Text(stringResource(Res.string.google_migration_review_changed),
                            color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("auth_migration_review_changed"))
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(enabled = regular.isNotEmpty() && !busy, modifier = Modifier.testTag("auth_migration_select_all"),
                            onClick = { selected = if (allRegularSelected) emptySet() else selected + regular.map { it.id } }) {
                            Text(stringResource(if (allRegularSelected) Res.string.deselect_all else Res.string.select_all))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val rowsState = androidx.compose.foundation.lazy.rememberLazyListState()
                    Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 120.dp)) {
                    LazyColumn(state = rowsState, modifier = Modifier.fillMaxWidth().testTag("auth_migration_rows"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        itemsIndexed(plan.items, key = { _, item -> item.id }) { index, item ->
                            val data = requireNotNull(item.authenticator)
                            val enabled = !busy && item.id !in plan.duplicateIds
                            fun toggle(checked: Boolean) { selected = if (checked) selected + item.id else selected - item.id }
                            val interactions = remember { MutableInteractionSource() }
                            Row(Modifier.fillMaxWidth().testTag("auth_migration_check_$index").rowMarker(interactions, enabled)
                                .toggleable(value = item.id in selected, enabled = enabled, role = Role.Checkbox,
                                    interactionSource = interactions, indication = null, onValueChange = ::toggle).padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Surface(Modifier.size(42.dp), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Key, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val identity = listOf(data.issuer, data.accountName).filter(String::isNotBlank).distinct().joinToString(" · ")
                                    if (identity != item.title) Text(identity, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (data.otpType == VaultOtpType.HOTP) stringResource(Res.string.totp_migration_hotp_parameters,
                                        "HOTP", data.algorithm, data.digits, data.counter) else stringResource(Res.string.totp_migration_totp_parameters,
                                        "TOTP", data.algorithm, data.digits, data.period), style = MaterialTheme.typography.labelSmall)
                                    when {
                                        item.id in plan.duplicateIds -> Text(stringResource(Res.string.totp_migration_batch_duplicate),
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                        plan.existingIds[item.id].orEmpty().isNotEmpty() -> Text(stringResource(Res.string.totp_migration_existing_item,
                                            state.secureItems.firstOrNull { it.id in plan.existingIds[item.id].orEmpty() }?.title.orEmpty()),
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                                Checkbox(item.id in selected, onCheckedChange = null, enabled = enabled)
                            }
                        }
                    }
                    com.monicapass.kmp.ui.desktop.DesktopListScrollbar(rowsState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !busy, onClick = state::dismissAuthenticatorMigration, modifier = Modifier.testTag("auth_migration_cancel")) {
                            Text(stringResource(Res.string.cancel))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(enabled = selected.isNotEmpty() && !busy, onClick = { state.confirmAuthenticatorMigration(selected) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.testTag("auth_migration_import")) {
                            if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(8.dp)) }
                            Text(stringResource(Res.string.totp_migration_import_selected, selected.size))
                        }
                    }
                }
            }
        }
    }
    val failure = state.authenticatorMigrationFailure
    val imported = state.authenticatorMigrationImportedCount
    val filled = state.passwordAuthenticatorMigrationCount
    if (failure != null || imported != null || filled != null) AlertDialog(onDismissRequest = state::dismissAuthenticatorMigrationMessage,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        modifier = Modifier.testTag("auth_migration_result"), title = { Text(stringResource(Res.string.totp_migration_review_title)) },
        text = { Text(when {
            failure != null -> stringResource(migrationFailureResource(failure))
            filled != null -> stringResource(Res.string.qr_migration_multiple_fill_first, filled)
            else -> stringResource(Res.string.google_migration_imported, imported ?: 0)
        }) },
        confirmButton = { Button(onClick = state::dismissAuthenticatorMigrationMessage, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.ok)) } })
}

private fun migrationFailureResource(reason: AuthenticatorMigrationFailure): StringResource = when (reason) {
    AuthenticatorMigrationFailure.BACKUP -> Res.string.auth_backup_invalid
    AuthenticatorMigrationFailure.MALFORMED -> Res.string.totp_migration_error_invalid
    AuthenticatorMigrationFailure.TOO_LARGE -> Res.string.totp_migration_error_too_large
    AuthenticatorMigrationFailure.VERSION -> Res.string.totp_migration_error_version
    AuthenticatorMigrationFailure.MULTIPLE_QR -> Res.string.totp_migration_error_multiple_qr
    AuthenticatorMigrationFailure.MISSING_NAME -> Res.string.totp_migration_error_missing_name
    else -> Res.string.totp_migration_error_parameters
}
