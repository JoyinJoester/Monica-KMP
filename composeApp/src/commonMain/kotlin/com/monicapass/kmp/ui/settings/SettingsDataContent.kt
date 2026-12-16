package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.isDesktopUi
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** File operations on the import and export pages. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsDataContent(
    importing: Boolean,
    state: VaultAppState,
    importMode: PortableImportMode,
    onImportModeChange: (PortableImportMode) -> Unit,
    onPasswordAction: (PasswordAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (importing) SettingsSectionCard(title = stringResource(Res.string.local_settings_import_mode)) {
        val desktop = isDesktopUi
        val modes = listOf(PortableImportMode.MERGE, PortableImportMode.REPLACE)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { index, mode ->
                val replace = mode == PortableImportMode.REPLACE
                SegmentedButton(
                    selected = importMode == mode,
                    onClick = { onImportModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    enabled = !state.exchangeBusy,
                    colors = if (desktop) SegmentedButtonDefaults.colors(
                        activeContainerColor = if (replace) colors.errorContainer else colors.secondaryContainer,
                        activeContentColor = if (replace) colors.onErrorContainer else colors.onSecondaryContainer,
                        inactiveContainerColor = colors.surfaceContainerHigh,
                        inactiveContentColor = colors.onSurfaceVariant,
                        activeBorderColor = Color.Transparent,
                        inactiveBorderColor = Color.Transparent,
                        disabledActiveBorderColor = Color.Transparent,
                        disabledInactiveBorderColor = Color.Transparent,
                    ) else SegmentedButtonDefaults.colors(),
                ) {
                    Text(stringResource(if (replace) Res.string.local_settings_replace else Res.string.local_settings_merge))
                }
            }
        }
        if (desktop && importMode == PortableImportMode.REPLACE) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.errorContainer.copy(alpha = 0.72f),
                contentColor = colors.onErrorContainer,
            ) {
                Text(
                    text = stringResource(Res.string.local_settings_replace_warning),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
    val replaceWarning = if (!isDesktopUi && importing && importMode == PortableImportMode.REPLACE)
        "\n" + stringResource(Res.string.local_settings_replace_warning) else ""
    ExchangeSection(
        importing = importing,
        title = stringResource(Res.string.android_backup_title),
        detail = stringResource(Res.string.android_backup_detail) + replaceWarning,
        importLabel = stringResource(Res.string.import_data_select_file),
        exportLabel = stringResource(Res.string.android_backup_export),
        busy = state.exchangeBusy,
        onImport = { onPasswordAction(PasswordAction.IMPORT_MONICA_MIGRATION) },
        onExport = { onPasswordAction(PasswordAction.EXPORT_ANDROID_V2) },
    ) {
        if (!importing) {
            TextButton(
                onClick = { onPasswordAction(PasswordAction.EXPORT_ANDROID_V1) },
                enabled = !state.exchangeBusy,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.android_backup_legacy_export))
            }
        }
    }
    ExchangeSection(
        importing = importing,
        title = "Portable JSON",
        detail = stringResource(Res.string.local_settings_json_detail) + replaceWarning,
        busy = state.exchangeBusy,
        onImport = { state.importPortableJson(importMode) },
        onExport = state::exportPortableJson,
    )
    ExchangeSection(
        importing = importing,
        title = stringResource(Res.string.local_settings_password_csv) + if (importing) " · 1Password" else "",
        detail = stringResource(Res.string.local_settings_csv_detail),
        busy = state.exchangeBusy,
        onImport = { state.importPasswordCsv(importMode) },
        onExport = state::previewCsvExport,
    )
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.24f))
    ExchangeSection(
        importing = importing,
        title = stringResource(if (importing) Res.string.ux_restore_title else Res.string.local_settings_encrypted_backup),
        detail = stringResource(if (importing) Res.string.ux_restore_warning else Res.string.local_settings_encrypted_backup_detail),
        importLabel = stringResource(Res.string.local_settings_restore),
        exportLabel = stringResource(Res.string.local_settings_backup),
        busy = state.exchangeBusy,
        onImport = { state.chooseRestoreBackup() },
        onExport = state::exportEncryptedBackup,
    )
    if (importing) {
        androidx.compose.runtime.DisposableEffect(state) { onDispose { state.cancelFileReview() } }
        state.fileReview?.let { FileReviewDialog(state, it) }
    } else {
        androidx.compose.runtime.DisposableEffect(state) { onDispose { state.cancelCsvExport() } }
        state.csvReview?.let { review ->
            AlertDialog(
                onDismissRequest = state::cancelCsvExport,
                title = { Text(stringResource(Res.string.local_settings_password_csv)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.export_data_warning), color = colors.error)
                        Text(stringResource(Res.string.transfer_csv))
                        val counts = listOf(
                            Res.string.website to review.extraUrls,
                            Res.string.kmp_ui_website_matching_rules to review.urlRules,
                            Res.string.custom_field_title to review.customFields,
                            Res.string.password_history_title to review.history,
                            Res.string.attachment_section_title to review.attachments,
                            Res.string.authenticator to review.otp,
                            Res.string.kmp_ui_secure_items to review.secureItems,
                            Res.string.backup_content_passkeys to review.passkeys,
                        ).filter { it.second > 0 }
                        if (counts.isNotEmpty()) Text(counts.map { (label, count) ->
                            "${stringResource(label)} × $count"
                        }.joinToString(" · "))
                    }
                },
                confirmButton = { Button(onClick = { state.exportPasswordCsv(review) }, enabled = !state.exchangeBusy) {
                    Text(stringResource(Res.string.export_data_button))
                } },
                dismissButton = { TextButton(onClick = state::cancelCsvExport) { Text(stringResource(Res.string.cancel)) } },
            )
        }
    }
}
