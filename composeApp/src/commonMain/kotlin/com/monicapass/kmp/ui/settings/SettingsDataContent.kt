package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.BitwardenExportReview
import com.monicapass.kmp.exchange.CsvExportReview
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class TransferFormat(val icon: ImageVector, val actionTag: String) {
    FILES(MonicaIcons.Field.document, "transfer-choose-file"),
    ANDROID_IMPORT(MonicaIcons.Action.archive, "transfer-import-android"),
    RESTORE(MonicaIcons.Action.unarchive, "transfer-restore"),
    BACKUP(MonicaIcons.Field.security, "transfer-export-backup"),
    ANDROID_V2(MonicaIcons.Action.archive, "transfer-export-android"),
    ANDROID_V1(MonicaIcons.Action.history, "transfer-export-legacy"),
    PORTABLE(MonicaIcons.Action.code, "transfer-export-portable"),
    BITWARDEN(MonicaIcons.Settings.shield, "transfer-export-bitwarden"),
    CSV(MonicaIcons.Action.grid, "transfer-export-csv");

    @Composable
    fun title(): String = when (this) {
        FILES -> stringResource(Res.string.transfer_files)
        ANDROID_IMPORT -> stringResource(Res.string.local_settings_monica_import)
        RESTORE -> stringResource(Res.string.ux_restore_title)
        BACKUP -> stringResource(Res.string.local_settings_encrypted_backup)
        ANDROID_V2 -> stringResource(Res.string.android_backup_title) + " V2"
        ANDROID_V1 -> stringResource(Res.string.android_backup_legacy_export)
        PORTABLE -> "Portable JSON"
        BITWARDEN -> stringResource(Res.string.transfer_bitwarden_title)
        CSV -> stringResource(Res.string.local_settings_password_csv)
    }

    @Composable
    fun subtitle(inPicker: Boolean): String = when (this) {
        FILES -> "JSON · CSV"
        ANDROID_IMPORT -> ".zip · .enc.zip · .monica · .migrate · CSV"
        RESTORE, BACKUP -> ".mkv · " + stringResource(Res.string.local_settings_encrypted_backup_detail)
        ANDROID_V2, ANDROID_V1 -> ".enc.zip · " + stringResource(Res.string.webdav_backup_encrypted)
        PORTABLE -> if (inPicker) stringResource(Res.string.local_settings_json_detail)
            else ".json · " + stringResource(Res.string.webdav_backup_unencrypted)
        BITWARDEN -> if (inPicker) stringResource(Res.string.transfer_bitwarden_detail)
            else ".json · " + stringResource(Res.string.webdav_backup_unencrypted)
        CSV -> if (inPicker) stringResource(Res.string.local_settings_csv_detail)
            else ".csv · " + stringResource(Res.string.webdav_backup_unencrypted)
    }
}

private val importFormats = listOf(TransferFormat.FILES, TransferFormat.ANDROID_IMPORT, TransferFormat.RESTORE)
private val encryptedFormats = listOf(TransferFormat.BACKUP, TransferFormat.ANDROID_V2, TransferFormat.ANDROID_V1)
private val plainFormats = listOf(TransferFormat.PORTABLE, TransferFormat.BITWARDEN, TransferFormat.CSV)

@Composable
internal fun SettingsDataContent(
    importing: Boolean,
    state: VaultAppState,
    importMode: PortableImportMode,
    onImportModeChange: (PortableImportMode) -> Unit,
    onPasswordAction: (PasswordAction) -> Unit,
    scroll: ScrollState? = null,
    modifier: Modifier = Modifier,
) {
    var format by remember(importing) { mutableStateOf(if (importing) TransferFormat.FILES else TransferFormat.BACKUP) }
    var picking by remember(importing) { mutableStateOf(false) }
    val busy = state.exchangeBusy
    val heading = stringResource(if (importing) Res.string.import_data_select_type else Res.string.export_select_option)
    DisposableEffect(state, importing) {
        onDispose {
            if (importing) state.cancelFileReview() else {
                state.cancelCsvExport()
                state.cancelBitwardenExport()
            }
        }
    }
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().monicaContentSizeMotion(state.reduceAnimations), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TransferHeading(heading)
                FormatRow(format, enabled = !busy, modifier = Modifier.testTag("transfer-format")) { picking = true }
            }
            if (importing && format != TransferFormat.RESTORE) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TransferHeading(stringResource(Res.string.local_settings_import_mode))
                    ConnectedChoiceGroup(
                        labels = listOf(stringResource(Res.string.local_settings_merge), stringResource(Res.string.local_settings_replace)),
                        selectedIndex = if (importMode == PortableImportMode.MERGE) 0 else 1,
                        enabled = { !busy },
                        onSelect = { onImportModeChange(if (it == 0) PortableImportMode.MERGE else PortableImportMode.REPLACE) },
                    )
                    if (importMode == PortableImportMode.REPLACE) TransferWarning(stringResource(Res.string.local_settings_replace_warning))
                }
            }
            TransferDetails(format, state)
        }
    }
    val action: @Composable () -> Unit = {
        TransferAction(format, importing, busy) {
            when (format) {
                TransferFormat.FILES -> state.chooseImportFile(importMode)
                TransferFormat.ANDROID_IMPORT -> onPasswordAction(PasswordAction.IMPORT_MONICA_MIGRATION)
                TransferFormat.RESTORE -> state.chooseRestoreBackup()
                TransferFormat.BACKUP -> state.exportEncryptedBackup()
                TransferFormat.ANDROID_V2 -> onPasswordAction(PasswordAction.EXPORT_ANDROID_V2)
                TransferFormat.ANDROID_V1 -> onPasswordAction(PasswordAction.EXPORT_ANDROID_V1)
                TransferFormat.PORTABLE -> state.exportPortableJson()
                TransferFormat.BITWARDEN -> state.previewBitwardenExport()
                TransferFormat.CSV -> state.previewCsvExport()
            }
        }
    }
    if (scroll == null) {
        // Quick setup already owns the scroll container and navigation footer.
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            content()
            action()
        }
    } else {
        LaunchedEffect(format) { scroll.scrollTo(0) }
        val inset = if (isDesktopUi) 24.dp else 12.dp
        val body = Modifier.widthIn(max = DesktopExpressive.maxDetailWidth).fillMaxWidth().padding(horizontal = inset, vertical = 12.dp)
        Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Box(body.verticalScroll(scroll)) { content() }
                if (isDesktopUi) DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            Box(body) { action() }
        }
    }
    if (picking) {
        FormatPicker(heading, importing, format, onDismiss = { picking = false }) {
            format = it
            picking = false
        }
    }
    if (!importing) {
        state.csvReview?.let { CsvExportReviewDialog(state, it) }
        state.bitwardenReview?.let { BitwardenExportDialog(state, it) }
    }
}

@Composable
private fun TransferHeading(text: String) {
    Text(text, Modifier.padding(start = 4.dp).semantics { heading() }, color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun FormatPicker(
    title: String, importing: Boolean, current: TransferFormat, onDismiss: () -> Unit, onPick: (TransferFormat) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("transfer-format-picker"),
        shape = DesktopExpressive.dialog,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val groups = if (importing) listOf(importFormats) else listOf(encryptedFormats, plainFormats)
                groups.forEach { formats ->
                    if (!importing) TransferHeading(stringResource(if (formats == encryptedFormats) Res.string.webdav_backup_encrypted
                        else Res.string.webdav_backup_unencrypted))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        formats.forEachIndexed { index, option ->
                            FormatRow(option, modifier = Modifier.testTag("transfer-option-" + option.name),
                                chosen = current == option, first = index == 0, last = index == formats.lastIndex) { onPick(option) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FormatRow(
    format: TransferFormat, modifier: Modifier, enabled: Boolean = true, chosen: Boolean? = null,
    first: Boolean = true, last: Boolean = true, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val active = chosen == true
    val shape = when (format) {
        TransferFormat.FILES, TransferFormat.BACKUP -> MaterialShapes.Cookie9Sided
        TransferFormat.ANDROID_IMPORT, TransferFormat.ANDROID_V2, TransferFormat.ANDROID_V1 -> MaterialShapes.Clover4Leaf
        TransferFormat.RESTORE -> MaterialShapes.SoftBurst
        TransferFormat.CSV, TransferFormat.PORTABLE -> MaterialShapes.Cookie6Sided
        TransferFormat.BITWARDEN -> MaterialShapes.Circle
    }
    Surface(
        onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().semantics {
            if (chosen != null) {
                role = Role.RadioButton
                selected = chosen
            }
        },
        shape = connectedRowShape(first || active, last || active, outer = 24.dp),
        color = when (chosen) {
            null -> colors.surfaceContainerLow
            true -> colors.secondaryContainer
            false -> colors.surfaceContainerHighest
        },
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MonicaMorphingMedallion(
                icon = format.icon, active = active, idlePolygon = shape, activePolygon = MaterialShapes.Cookie9Sided,
                size = 44.dp, rotationDegrees = 0f,
                containerColor = if (active) colors.primary else colors.primaryContainer,
                contentColor = if (active) colors.onPrimary else colors.onPrimaryContainer,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(format.title(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(format.subtitle(inPicker = chosen != null), style = MaterialTheme.typography.bodyMedium,
                    color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
            }
            if (chosen == null) Icon(MonicaIcons.Action.expandMore, null, tint = colors.primary)
            else RadioButton(selected = active, onClick = null)
        }
    }
}

@Composable
private fun TransferWarning(message: String) {
    DesktopInlineBanner(icon = MonicaIcons.Field.warning, message = message, tone = DesktopBannerTone.ERROR)
}

@Composable
private fun TransferDetails(format: TransferFormat, state: VaultAppState) {
    val colors = MaterialTheme.colorScheme
    when (format) {
        TransferFormat.FILES -> {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                TransferInfoRow(MonicaIcons.Action.code, "JSON", "Portable JSON · " + stringResource(Res.string.transfer_bitwarden_title), first = true)
                TransferInfoRow(MonicaIcons.Action.grid, stringResource(Res.string.local_settings_password_csv),
                    "1Password · LastPass · Bitwarden · KeePass", last = true)
            }
            DesktopInlineBanner(icon = MonicaIcons.Settings.info, message = stringResource(Res.string.transfer_detect))
        }
        TransferFormat.ANDROID_IMPORT -> DesktopInlineBanner(MonicaIcons.Settings.info, stringResource(Res.string.android_backup_detail))
        TransferFormat.RESTORE -> TransferWarning(stringResource(Res.string.ux_restore_warning))
        TransferFormat.BITWARDEN -> {
            TransferWarning(stringResource(Res.string.transfer_bitwarden_detail))
            Text(stringResource(Res.string.transfer_bitwarden_scope), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        TransferFormat.CSV -> {
            TransferWarning(stringResource(Res.string.export_data_warning))
            Text(stringResource(Res.string.transfer_csv), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        TransferFormat.PORTABLE, TransferFormat.BACKUP, TransferFormat.ANDROID_V1, TransferFormat.ANDROID_V2 -> {
            if (format == TransferFormat.PORTABLE) TransferWarning(stringResource(Res.string.local_settings_json_detail))
            if (format == TransferFormat.ANDROID_V1 || format == TransferFormat.ANDROID_V2) {
                DesktopInlineBanner(MonicaIcons.Settings.info, stringResource(Res.string.android_backup_detail))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TransferHeading(stringResource(Res.string.ux_local_vault))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    TransferInfoRow(MonicaIcons.Navigation.passwords, stringResource(Res.string.backup_content_passwords), count = state.entries.size, first = true)
                    TransferInfoRow(MonicaIcons.Field.security, stringResource(Res.string.kmp_ui_secure_items), count = state.secureItems.size)
                    TransferInfoRow(MonicaIcons.Navigation.passkey, stringResource(Res.string.backup_content_passkeys), count = state.passkeys.size)
                    TransferInfoRow(MonicaIcons.Action.folder, stringResource(Res.string.category_selection_menu_folders), count = state.categoryRecords.size, last = true)
                }
            }
        }
    }
}

@Composable
private fun TransferInfoRow(
    icon: ImageVector, title: String, subtitle: String? = null, count: Int? = null, first: Boolean = false, last: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = connectedRowShape(first, last), color = colors.surfaceContainerLow) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(Modifier.size(36.dp), shape = RoundedCornerShape(13.dp), color = colors.tertiaryContainer) {
                Icon(icon, null, Modifier.padding(8.dp), tint = colors.onTertiaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (count != null) Text(count.toString(), style = MaterialTheme.typography.titleMedium, color = colors.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferAction(format: TransferFormat, importing: Boolean, busy: Boolean, onClick: () -> Unit) {
    val label = when (format) {
        TransferFormat.RESTORE -> Res.string.local_settings_restore
        TransferFormat.FILES -> Res.string.import_data_select_file
        TransferFormat.ANDROID_IMPORT -> Res.string.continue_action
        TransferFormat.BACKUP -> Res.string.local_settings_backup
        TransferFormat.ANDROID_V2, TransferFormat.ANDROID_V1 -> Res.string.zip_backup_password_export
        else -> Res.string.export_data_button
    }
    Button(
        onClick = onClick, enabled = !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(format.actionTag),
        shapes = ButtonDefaults.shapes(),
        colors = if (format == TransferFormat.RESTORE) ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
        ) else ButtonDefaults.buttonColors(),
    ) {
        Icon(if (importing) MonicaIcons.Action.importFile else MonicaIcons.Action.exportFile, null, Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BitwardenExportDialog(state: VaultAppState, review: BitwardenExportReview) {
    val colors = MaterialTheme.colorScheme
    var includeOtp by remember(review) { mutableStateOf(false) }
    var includeHistory by remember(review) { mutableStateOf(false) }
    val count = review.target.activePasswords
    AlertDialog(
        modifier = Modifier.testTag("bitwarden-review"),
        onDismissRequest = state::cancelBitwardenExport,
        shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.transfer_bitwarden_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                DesktopInlineBanner(
                    icon = MonicaIcons.Field.warning,
                    message = stringResource(Res.string.transfer_bitwarden_detail),
                    tone = DesktopBannerTone.ERROR,
                )
                Text(stringResource(Res.string.transfer_bitwarden_counts, count, review.omittedItems),
                    style = MaterialTheme.typography.titleMedium)
                Text(stringResource(Res.string.transfer_bitwarden_scope), color = colors.onSurfaceVariant)
                if (review.otp > 0) {
                    ExportCheckbox(stringResource(Res.string.authenticator_key_optional), review.otp, includeOtp) { includeOtp = it }
                }
                if (review.history > 0) {
                    ExportCheckbox(stringResource(Res.string.password_history_title), review.history, includeHistory) { includeHistory = it }
                }
            }
        },
        confirmButton = {
            Button(
                modifier = Modifier.testTag("bitwarden-export-confirm"),
                onClick = { state.exportBitwardenJson(review, includeOtp, includeHistory) },
                enabled = count > 0 && !state.exchangeBusy, shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.export_data_button)) }
        },
        dismissButton = {
            TextButton(modifier = Modifier.testTag("bitwarden-export-cancel"), onClick = state::cancelBitwardenExport) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
private fun ExportCheckbox(label: String, count: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text("$label × $count")
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CsvExportReviewDialog(
    state: VaultAppState,
    review: CsvExportReview,
) {
    val colors = MaterialTheme.colorScheme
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

    AlertDialog(
        onDismissRequest = state::cancelCsvExport,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        icon = {
            Icon(
                imageVector = MonicaIcons.Field.warning,
                contentDescription = null,
                tint = colors.error,
            )
        },
        title = { Text(stringResource(Res.string.local_settings_password_csv)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DesktopInlineBanner(
                    icon = MonicaIcons.Field.warning,
                    message = stringResource(Res.string.export_data_warning),
                    tone = DesktopBannerTone.ERROR,
                )
                Text(
                    text = stringResource(Res.string.transfer_csv),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                if (counts.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        counts.forEach { (label, count) ->
                            DesktopMetaPill(
                                label = "${stringResource(label)} × $count",
                                containerColor = colors.surfaceContainerHighest,
                                contentColor = colors.onSurface,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { state.exportPasswordCsv(review) },
                enabled = !state.exchangeBusy,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(Res.string.export_data_button))
            }
        },
        dismissButton = {
            TextButton(onClick = state::cancelCsvExport) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}
