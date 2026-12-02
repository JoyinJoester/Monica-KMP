package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** File operations on the import and export pages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsDataContent(
    importing: Boolean,
    state: VaultAppState,
    importMode: PortableImportMode,
    onImportModeChange: (PortableImportMode) -> Unit,
    onPasswordAction: (PasswordAction) -> Unit,
) {
    if (importing) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(Res.string.local_settings_import_mode), style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(PortableImportMode.MERGE, PortableImportMode.REPLACE).forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = importMode == mode,
                    onClick = { onImportModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    enabled = !state.exchangeBusy,
                ) {
                    Text(stringResource(if (mode == PortableImportMode.MERGE) Res.string.local_settings_merge else Res.string.local_settings_replace))
                }
            }
        }
    }
    val replaceWarning = if (importing && importMode == PortableImportMode.REPLACE)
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
    )
    if (!importing) TextButton(onClick = { onPasswordAction(PasswordAction.EXPORT_ANDROID_V1) }, enabled = !state.exchangeBusy) {
        Text(stringResource(Res.string.android_backup_legacy_export))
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
        title = stringResource(Res.string.local_settings_password_csv),
        detail = stringResource(Res.string.local_settings_csv_detail),
        busy = state.exchangeBusy,
        onImport = { state.importPasswordCsv(importMode) },
        onExport = state::exportPasswordCsv,
    )
    HorizontalDivider()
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
    }
}
