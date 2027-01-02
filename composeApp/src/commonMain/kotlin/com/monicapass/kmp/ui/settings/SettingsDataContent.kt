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
import com.monicapass.kmp.exchange.AndroidBackupFormat
import com.monicapass.kmp.exchange.TransferFormat
import com.monicapass.kmp.exchange.TransferFormat.*
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.presentation.eligibleAuthenticators
import org.jetbrains.compose.resources.StringResource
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
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private data class FormatLabel(val icon: ImageVector, val title: StringResource, val detail: StringResource)

private fun TransferFormat.label(): FormatLabel = when (this) {
    BITWARDEN_JSON -> FormatLabel(MonicaIcons.Navigation.passwords, Res.string.bw_json_title, Res.string.bw_json_import_hint)
    GOOGLE_QR -> FormatLabel(MonicaIcons.Action.scan, Res.string.google_otp_qr, Res.string.google_otp_scan)
    ONE_PASSWORD -> FormatLabel(MonicaIcons.Action.generate, Res.string.onepassword_title, Res.string.onepassword_hint)
    MONICA_ZIP -> FormatLabel(MonicaIcons.Action.archive, Res.string.import_type_monica_backup_title, Res.string.import_type_monica_backup_desc)
    KDBX -> FormatLabel(MonicaIcons.Action.generate, Res.string.import_type_keepass_format_title, Res.string.import_type_keepass_format_desc)
    CSV_GROUP -> FormatLabel(MonicaIcons.Action.grid, Res.string.import_type_csv_data_title, Res.string.import_type_csv_source_title)
    AEGIS -> FormatLabel(MonicaIcons.Settings.shield, Res.string.import_type_aegis_title, Res.string.import_type_aegis_desc)
    STRATUM -> FormatLabel(MonicaIcons.Field.security, Res.string.import_type_stratum_title, Res.string.import_type_stratum_desc)
    MONICA_CSV -> FormatLabel(MonicaIcons.Action.grid, Res.string.import_type_csv_monica_title, Res.string.import_type_csv_monica_desc)
    KEEPASS_CSV -> FormatLabel(MonicaIcons.Action.generate, Res.string.import_type_csv_keepass_title, Res.string.import_type_csv_keepass_desc)
    BITWARDEN_CSV -> FormatLabel(MonicaIcons.Navigation.passwords, Res.string.import_type_csv_bitwarden_title, Res.string.import_type_csv_bitwarden_desc)
    BITWARDEN_AUTHENTICATOR_CSV -> FormatLabel(MonicaIcons.Field.security, Res.string.import_type_csv_bitwarden_auth_title, Res.string.import_type_csv_bitwarden_auth_desc)
    PROTON_PASS_CSV -> FormatLabel(MonicaIcons.Settings.shield, Res.string.import_type_csv_proton_pass_title, Res.string.import_type_csv_proton_pass_desc)
    CHROME_CSV -> FormatLabel(MonicaIcons.Action.link, Res.string.import_type_csv_chrome_title, Res.string.import_type_csv_chrome_desc)
    PASSWORD_KEYBOARD_CSV -> FormatLabel(MonicaIcons.Field.document, Res.string.import_type_csv_password_keyboard_title, Res.string.import_type_csv_password_keyboard_desc)
    ZIP_BACKUP -> FormatLabel(MonicaIcons.Action.archive, Res.string.transfer_zip_title, Res.string.transfer_zip_description)
    GOOGLE_OTP_QR -> FormatLabel(MonicaIcons.Action.scan, Res.string.google_otp_qr, Res.string.google_otp_export)
    TOTP_CSV -> FormatLabel(MonicaIcons.Action.grid, Res.string.totp_csv_title, Res.string.totp_csv_description)
    EXPORT_KDBX -> FormatLabel(MonicaIcons.Action.generate, Res.string.export_option_kdbx, Res.string.transfer_kdbx_description)
    STEAM_MAFILE -> FormatLabel(MonicaIcons.Field.security, Res.string.steam_mafile_export_title, Res.string.steam_mafile_export_desc)
    EXPORT_BITWARDEN -> FormatLabel(MonicaIcons.Field.document, Res.string.bw_json_title, Res.string.bw_json_description)
    BITWARDEN_JSON_ENCRYPTED -> FormatLabel(MonicaIcons.Navigation.passwords, Res.string.bw_json_encrypted_title, Res.string.bw_json_description)
}

@Composable
internal fun SettingsDataContent(
    importing: Boolean,
    state: VaultAppState,
    importMode: PortableImportMode,
    onImportModeChange: (PortableImportMode) -> Unit,
    scroll: ScrollState? = null,
    modifier: Modifier = Modifier,
) {
    var format by remember(importing) { mutableStateOf(if (importing) MONICA_ZIP else ZIP_BACKUP) }
    var picking by remember(importing) { mutableStateOf(false) }
    var asking by remember(importing) { mutableStateOf(false) }
    var pages by remember(state, state.isUnlocked) { mutableStateOf(emptyList<String>()) }
    var protection by remember(format) { mutableStateOf<AndroidBackupFormat?>(AndroidBackupFormat.ENHANCED_V2) }
    val accounts = remember(format, state.secureItems) { format.eligibleAuthenticators(state.secureItems) }
    var steamIds by remember(format, accounts) { mutableStateOf(emptySet<String>()) }
    val selected = if (format == STEAM_MAFILE) accounts.filter { it.id in steamIds } else accounts
    val supportsReplace = format == MONICA_ZIP || format == KDBX
    val busy = state.exchangeBusy
    val heading = stringResource(if (importing) Res.string.import_data_select_type else Res.string.export_select_option)
    DisposableEffect(state, importing) {
        onDispose {
            if (importing) state.cancelFileReview() else state.cancelBitwardenExport()
        }
    }
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().monicaContentSizeMotion(state.reduceAnimations), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TransferHeading(heading)
                FormatRow(format, enabled = !busy, modifier = Modifier.testTag("transfer-format")) { picking = true }
            }
            if (supportsReplace) {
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
            when (format) {
                MONICA_ZIP -> DesktopInlineBanner(MonicaIcons.Settings.info, stringResource(Res.string.android_backup_detail))
                ONE_PASSWORD -> DesktopInlineBanner(MonicaIcons.Settings.info, stringResource(Res.string.onepassword_description))
                ZIP_BACKUP -> {
                    val restricted = state.passkeys.isNotEmpty() || state.entries.any { it.attachments.isNotEmpty() || it.passkeyBindings.isNotEmpty() } ||
                        state.secureItems.any { it.attachments.isNotEmpty() || it.authenticator?.otpType == VaultOtpType.STEAM }
                    val encrypted = stringResource(Res.string.webdav_backup_encrypted)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TransferHeading(stringResource(Res.string.zip_protection_title))
                        ConnectedChoiceGroup(
                            labels = listOf("$encrypted V2", "$encrypted V1", stringResource(Res.string.zip_protection_plain)),
                            selectedIndex = when (protection) {
                                AndroidBackupFormat.ENHANCED_V2 -> 0
                                AndroidBackupFormat.COMPATIBLE_V1 -> 1
                                null -> 2
                            },
                            enabled = { !busy && (it != 2 || !restricted) },
                            onSelect = { protection = listOf(AndroidBackupFormat.ENHANCED_V2, AndroidBackupFormat.COMPATIBLE_V1, null)[it] },
                        )
                        if (restricted) DesktopInlineBanner(MonicaIcons.Settings.info, stringResource(Res.string.zip_protection_required))
                        if (protection == null) TransferWarning(stringResource(Res.string.zip_protection_plain_warning))
                        LaunchedEffect(restricted) { if (restricted && protection == null) protection = AndroidBackupFormat.ENHANCED_V2 }
                    }
                    VaultCounts(state)
                }
                EXPORT_KDBX -> VaultCounts(state)
                EXPORT_BITWARDEN -> TransferWarning(stringResource(Res.string.bw_json_plain_warning))
                GOOGLE_OTP_QR, TOTP_CSV -> {
                    TransferInfoRow(MonicaIcons.Navigation.authenticator, stringResource(Res.string.authenticator), count = accounts.size, first = true, last = true)
                    TransferWarning(stringResource(Res.string.otp_export_warning))
                }
                STEAM_MAFILE -> {
                    if (accounts.isEmpty()) Text(stringResource(Res.string.steam_mafile_export_empty))
                    else {
                        TransferWarning(stringResource(Res.string.steam_mafile_export_confirm_message, selected.size))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            accounts.forEachIndexed { index, account ->
                                val checked = account.id in steamIds
                                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = connectedRowShape(index == 0, index == accounts.lastIndex)) {
                                    Row(Modifier.toggleable(checked, enabled = !busy, role = Role.Checkbox) {
                                        steamIds = if (it) steamIds + account.id else steamIds - account.id
                                    }.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Checkbox(checked, null)
                                        Text(account.title)
                                    }
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }
    val action: @Composable () -> Unit = {
        val needsSelection = format in listOf(STEAM_MAFILE, GOOGLE_OTP_QR, TOTP_CSV)
        TransferAction(format, importing, busy || needsSelection && selected.isEmpty()) {
            when (format) {
                GOOGLE_QR -> state.scanGoogleTransfer()
                EXPORT_BITWARDEN, BITWARDEN_JSON_ENCRYPTED -> state.previewBitwardenExport()
                ONE_PASSWORD, in TransferFormat.csv -> state.chooseTransferFile(format, PortableImportMode.MERGE)
                else -> asking = true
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
    if (asking && state.isUnlocked) {
        TransferPasswordDialog(state, format, stringResource(format.label().title), protection, onDismiss = { asking = false }) { password, key ->
            asking = false
            if (importing) state.chooseTransferFile(format, if (supportsReplace) importMode else PortableImportMode.MERGE, password, key)
            else state.exportSelected(format, password, protection, key, selected) { pages = it }
        }
    }
    if (pages.isNotEmpty() && state.isUnlocked) GoogleTransferDialog(pages) { pages = emptyList() }
    if (!importing) state.bitwardenReview?.let { BitwardenExportDialog(state, it, format) }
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
    var csv by remember { mutableStateOf(false) }
    val formats = when {
        csv -> TransferFormat.csv
        importing -> TransferFormat.imports
        else -> TransferFormat.exports
    }
    val back = { if (csv) csv = false else onDismiss() }
    AlertDialog(
        onDismissRequest = back,
        modifier = Modifier.testTag("transfer-format-picker"),
        shape = DesktopExpressive.dialog,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(if (csv) stringResource(Res.string.import_type_csv_source_title) else title) },
        text = {
            key(csv) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    formats.forEachIndexed { index, option ->
                        FormatRow(option, modifier = Modifier.testTag("transfer-option-" + option.name),
                            chosen = current == option || option == CSV_GROUP && current in TransferFormat.csv,
                            first = index == 0, last = index == formats.lastIndex) {
                            if (option == CSV_GROUP) csv = true else onPick(option)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = back) { Text(stringResource(if (csv) Res.string.back else Res.string.cancel)) } },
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
    val tone = when (format) {
        GOOGLE_QR, GOOGLE_OTP_QR, BITWARDEN_AUTHENTICATOR_CSV, AEGIS, STEAM_MAFILE, CHROME_CSV -> colors.tertiaryContainer to colors.onTertiaryContainer
        CSV_GROUP, TOTP_CSV, ONE_PASSWORD, EXPORT_BITWARDEN, KEEPASS_CSV, PASSWORD_KEYBOARD_CSV -> colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    val label = format.label()
    val shape = when (format) {
        ZIP_BACKUP, MONICA_ZIP -> MaterialShapes.Cookie9Sided
        GOOGLE_QR, GOOGLE_OTP_QR -> MaterialShapes.Cookie6Sided
        AEGIS, BITWARDEN_JSON_ENCRYPTED -> MaterialShapes.SoftBurst
        CSV_GROUP, TOTP_CSV, in TransferFormat.csv -> MaterialShapes.Square
        KDBX, EXPORT_KDBX, ONE_PASSWORD -> MaterialShapes.Gem
        STEAM_MAFILE, STRATUM -> MaterialShapes.Clover4Leaf
        BITWARDEN_JSON, EXPORT_BITWARDEN -> MaterialShapes.Pentagon
        else -> MaterialShapes.Circle
    }
    Surface(
        onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().semantics {
            if (chosen != null && format != CSV_GROUP) {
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
        Row(Modifier.padding(horizontal = 16.dp, vertical = if (chosen == null) 14.dp else 9.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MonicaMorphingMedallion(
                icon = label.icon, active = active, idlePolygon = shape, activePolygon = MaterialShapes.Cookie9Sided,
                size = 44.dp, rotationDegrees = 0f,
                containerColor = if (active) colors.primary else tone.first,
                contentColor = if (active) colors.onPrimary else tone.second,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(label.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val detail = if (chosen == null) label.detail else when (format) {
                    BITWARDEN_JSON -> Res.string.bw_json_description
                    ONE_PASSWORD -> Res.string.onepassword_description
                    CSV_GROUP -> Res.string.import_type_csv_data_desc
                    else -> label.detail
                }
                Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium,
                    color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
            }
            if (chosen == null) Icon(MonicaIcons.Action.expandMore, null, tint = colors.primary)
            else if (format == CSV_GROUP) Icon(MonicaIcons.Action.expandMore, null)
            else RadioButton(selected = active, onClick = null)
        }
    }
}

@Composable
private fun TransferWarning(message: String) {
    DesktopInlineBanner(icon = MonicaIcons.Field.warning, message = message, tone = DesktopBannerTone.ERROR)
}

@Composable
private fun VaultCounts(state: VaultAppState) {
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

@Composable
private fun TransferInfoRow(
    icon: ImageVector, title: String, count: Int, first: Boolean = false, last: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = connectedRowShape(first, last), color = colors.surfaceContainerLow) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(Modifier.size(36.dp), shape = RoundedCornerShape(13.dp), color = colors.tertiaryContainer) {
                Icon(icon, null, Modifier.padding(8.dp), tint = colors.onTertiaryContainer)
            }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, color = colors.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferAction(format: TransferFormat, importing: Boolean, busy: Boolean, onClick: () -> Unit) {
    val label = when {
        format == GOOGLE_QR -> Res.string.google_otp_scan
        importing -> Res.string.import_data_select_file
        else -> Res.string.export_data_button
    }
    Button(
        onClick = onClick, enabled = !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(if (importing) "transfer-choose-file" else "transfer-export"),
        shapes = ButtonDefaults.shapes(),
    ) {
        Icon(if (importing) MonicaIcons.Action.importFile else MonicaIcons.Action.exportFile, null, Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BitwardenExportDialog(state: VaultAppState, review: BitwardenExportReview, format: TransferFormat) {
    val colors = MaterialTheme.colorScheme
    var includeOtp by remember(review) { mutableStateOf(false) }
    var includeHistory by remember(review) { mutableStateOf(false) }
    val count = review.target.activePasswords + review.otherItems
    var asking by remember(review) { mutableStateOf(false) }
    val title = stringResource(format.label().title)
    if (asking) {
        TransferPasswordDialog(state, format, title, null, onDismiss = { asking = false }) { password, _ ->
            state.exportBitwardenJson(review, includeOtp, includeHistory, password.takeIf { format == BITWARDEN_JSON_ENCRYPTED })
        }
        return
    }
    AlertDialog(
        modifier = Modifier.testTag("bitwarden-review"),
        onDismissRequest = state::cancelBitwardenExport,
        shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                if (format == EXPORT_BITWARDEN) DesktopInlineBanner(
                    icon = MonicaIcons.Field.warning,
                    message = stringResource(Res.string.transfer_bitwarden_detail),
                    tone = DesktopBannerTone.ERROR,
                )
                val summary = if (review.otherItems == 0) stringResource(Res.string.transfer_bitwarden_counts, count, review.omittedItems)
                    else stringResource(Res.string.local_item_count, count) + " \u00b7 " + stringResource(Res.string.import_skipped_rows) + " " + review.omittedItems
                Text(summary, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(if (review.otherItems == 0) Res.string.transfer_bitwarden_scope else Res.string.bw_json_description), color = colors.onSurfaceVariant)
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
                onClick = { asking = true },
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
