package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.monicapass.kmp.presentation.ImportFormat
import com.monicapass.kmp.domain.VaultSecureItemType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.FileImportReview
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.password.passwordTimestampLabel
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ImportDialogs(state: VaultAppState) {
    state.fileReview?.let { FileReviewDialog(state, it) }
    if (!state.importFeedback) return
    val result = state.exchangeError ?: state.exchangeMessage ?: return
    AlertDialog(
        onDismissRequest = state::clearExchangeResult,
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(if (state.exchangeError == null) Res.string.import_data_success else Res.string.import_data_error)) },
        text = { Text(result) },
        confirmButton = { TextButton(state::clearExchangeResult) { Text(stringResource(Res.string.ok)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FileReviewDialog(state: VaultAppState, review: FileImportReview) {
    var password by remember(review) { mutableStateOf("") }
    val backup = review is FileImportReview.Backup
    val records = review as? FileImportReview.Records
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        modifier = Modifier.testTag("transfer-review"),
        onDismissRequest = state::cancelFileReview,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(if (backup) Res.string.ux_restore_title else Res.string.transfer_review)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(review.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                when (review) {
                    is FileImportReview.Backup -> {
                        review.modifiedMillis?.let {
                            Text(
                                stringResource(Res.string.ux_modified, passwordTimestampLabel(it)),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.errorContainer.copy(alpha = 0.72f),
                            contentColor = colors.onErrorContainer,
                        ) {
                            Text(
                                stringResource(Res.string.ux_restore_warning),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                        OutlinedTextField(
                            password,
                            { password = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            label = { Text(stringResource(Res.string.zip_backup_password_label)) },
                            visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                    is FileImportReview.Records -> RecordSummary(review)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { state.confirmFileReview(review, password) },
                modifier = Modifier.testTag("transfer-confirm"),
                enabled = !state.exchangeBusy && (!backup || password.isNotBlank()) && records?.blocked != true,
                shapes = ButtonDefaults.shapes(),
                colors = if (backup || records?.replace == true) {
                    ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(stringResource(if (backup) Res.string.ux_replace_vault else Res.string.kmp_ui_confirm_import))
            }
        },
        dismissButton = { TextButton(state::cancelFileReview, Modifier.testTag("transfer-cancel")) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun RecordSummary(review: FileImportReview.Records) {
    val colors = MaterialTheme.colorScheme
    val data = review.data
    val format = when (review.format) {
        ImportFormat.ONE_PASSWORD -> stringResource(Res.string.onepassword_title)
        ImportFormat.AEGIS -> stringResource(Res.string.import_type_aegis_title)
        ImportFormat.STRATUM -> stringResource(Res.string.import_type_stratum_title)
        ImportFormat.CSV_ITEMS -> stringResource(Res.string.import_type_csv_data_title)
        ImportFormat.PORTABLE -> "JSON"
        ImportFormat.BITWARDEN -> "Bitwarden JSON"
        ImportFormat.KEEPASS -> "KeePass KDBX"
        ImportFormat.ANDROID -> checkNotNull(review.migration).sourceName
        ImportFormat.PASSWORD_CSV -> stringResource(Res.string.local_settings_password_csv)
    }
    Text(format, style = MaterialTheme.typography.labelLarge, color = colors.primary)
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val labels = listOf(
                Res.string.backup_content_passwords to data.entries.size,
                Res.string.authenticator to review.secureCounts[VaultSecureItemType.AUTHENTICATOR],
                Res.string.backup_content_notes to review.secureCounts[VaultSecureItemType.NOTE],
                Res.string.backup_content_bank_cards to review.secureCounts[VaultSecureItemType.BANK_CARD],
                Res.string.backup_content_documents to review.secureCounts[VaultSecureItemType.DOCUMENT],
                Res.string.common_account_billing_address_title to review.secureCounts[VaultSecureItemType.BILLING_ADDRESS],
                Res.string.payment_account to review.secureCounts[VaultSecureItemType.PAYMENT_ACCOUNT],
                Res.string.backup_content_passkeys to data.passkeys.size,
                Res.string.category to data.categories.size,
                Res.string.attachment_section_title to data.attachmentPayloads.size,
            )
            labels.forEach { (label, count) ->
                if (count != null && count > 0) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(count.toString(), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
    val mode = stringResource(if (review.replace) Res.string.local_settings_replace else Res.string.local_settings_merge)
    Text("${stringResource(Res.string.ux_local_vault)} · $mode", style = MaterialTheme.typography.titleSmall)
    val impact = when {
        review.format == ImportFormat.PASSWORD_CSV -> stringResource(Res.string.ux_csv_counts, review.count, review.affected)
        review.replace -> stringResource(Res.string.transfer_replace_count, review.affected)
        else -> stringResource(Res.string.transfer_merge_count, review.affected)
    }
    Text(impact, color = if (review.replace || review.affected > 0) colors.error else colors.onSurfaceVariant)
    if (review.omittedColumns > 0) Text(stringResource(Res.string.transfer_omitted, review.omittedColumns), color = colors.error)
    review.migration?.let {
        Text(stringResource(if (it.authenticated) Res.string.kmp_ui_file_has_been_password_authenticated
            else Res.string.kmp_ui_this_is_an_unencrypted_file_and_the_file_itself_has_no_integrity_protection),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (review.skipped > 0) Text(stringResource(Res.string.kmp_ui_there_are_value_items_reserved_or_not_enabled, review.skipped), color = colors.error)
        if (it.skippedItems.any { field -> field.itemType == "CARD_FACE" }) {
            Text(stringResource(Res.string.transfer_card_face_unsupported), color = colors.error)
        }
        if (it.skippedItems.any { field -> field.itemType == "OTP_MODE" }) {
            Text(stringResource(Res.string.transfer_verify_otp_mode), color = colors.error)
        }
        if (review.blocked) Text(stringResource(Res.string.transfer_incomplete), color = colors.error)
    }
}
