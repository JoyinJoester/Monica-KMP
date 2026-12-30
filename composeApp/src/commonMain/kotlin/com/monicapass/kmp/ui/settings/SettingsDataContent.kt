package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.MonicaExpressiveToggleButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.BitwardenExportReview
import com.monicapass.kmp.exchange.CsvExportReview
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.MonicaExpandableBody
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.components.rememberMonicaExpansionClock
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** File operations on the import and export transfer center pages. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsDataContent(
    importing: Boolean,
    state: VaultAppState,
    importMode: PortableImportMode,
    onImportModeChange: (PortableImportMode) -> Unit,
    onPasswordAction: (PasswordAction) -> Unit,
) {
    if (importing) {
        DisposableEffect(state) {
            onDispose {
                state.cancelFileReview()
            }
        }
        ImportTransferCenter(
            state = state,
            importMode = importMode,
            onImportModeChange = onImportModeChange,
            onPasswordAction = onPasswordAction,
        )
    } else {
        DisposableEffect(state) {
            onDispose {
                state.cancelCsvExport()
                state.cancelBitwardenExport()
            }
        }
        ExportTransferCenter(
            state = state,
            onPasswordAction = onPasswordAction,
        )
        state.csvReview?.let { review ->
            CsvExportReviewDialog(state = state, review = review)
        }
        state.bitwardenReview?.let { BitwardenExportDialog(state, it) }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportTransferCenter(
    state: VaultAppState,
    importMode: PortableImportMode,
    onImportModeChange: (PortableImportMode) -> Unit,
    onPasswordAction: (PasswordAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val paneShape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ImportModeCard(
                importMode = importMode,
                busy = state.exchangeBusy,
                onImportModeChange = onImportModeChange,
            )

            UnifiedImportHeroCard(
                busy = state.exchangeBusy,
                onChooseFile = { state.chooseImportFile(importMode) },
            )

            TransferOptionCard(
                shape = connectedRowShape(first = false, last = true),
                containerColor = colors.surfaceContainerLow,
                icon = MonicaIcons.Action.archive,
                iconShape = RoundedCornerShape(14.dp),
                iconContainerColor = colors.secondaryContainer,
                iconContentColor = colors.onSecondaryContainer,
                title = stringResource(Res.string.android_backup_title),
                androidDetails = true,
                pills = {
                    DesktopMetaPill(
                        label = stringResource(Res.string.webdav_backup_encrypted),
                        containerColor = colors.secondaryContainer.copy(alpha = 0.72f),
                        contentColor = colors.onSecondaryContainer,
                        icon = MonicaIcons.Field.security,
                    )
                    DesktopMetaPill(label = ".enc.zip")
                    DesktopMetaPill(label = "CSV")
                },
                actions = {
                    FilledTonalButton(
                        onClick = { onPasswordAction(PasswordAction.IMPORT_MONICA_MIGRATION) },
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(MonicaIcons.Action.importFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.import_data_select_file))
                    }
                },
            )
        }

        TransferOptionCard(
            shape = paneShape,
            containerColor = colors.surfaceContainerLow,
            icon = MonicaIcons.Action.unarchive,
            iconShape = RoundedCornerShape(14.dp),
            iconContainerColor = colors.errorContainer,
            iconContentColor = colors.onErrorContainer,
            title = stringResource(Res.string.ux_restore_title),
            pills = {
                DesktopMetaPill(
                    label = stringResource(Res.string.webdav_backup_encrypted),
                    containerColor = colors.secondaryContainer.copy(alpha = 0.72f),
                    contentColor = colors.onSecondaryContainer,
                    icon = MonicaIcons.Field.security,
                )
                DesktopMetaPill(label = ".mkv")
            },
            banner = {
                DesktopInlineBanner(
                    icon = MonicaIcons.Field.warning,
                    message = stringResource(Res.string.ux_restore_warning),
                    tone = DesktopBannerTone.ERROR,
                )
            },
            actions = {
                FilledTonalButton(
                    onClick = { state.chooseRestoreBackup() },
                    enabled = !state.exchangeBusy,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    ),
                ) {
                    Icon(MonicaIcons.Action.unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.local_settings_restore))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExportTransferCenter(
    state: VaultAppState,
    onPasswordAction: (PasswordAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val outerRadius = if (desktop) 22.dp else 20.dp

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        DesktopSectionHeader(
            title = stringResource(Res.string.webdav_backup_encrypted),
            icon = MonicaIcons.Field.security,
            accent = colors.primary,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TransferOptionCard(
                shape = connectedRowShape(first = true, last = false),
                containerColor = colors.surfaceContainer,
                icon = MonicaIcons.Field.security,
                iconShape = MaterialShapes.Cookie9Sided.toShape(),
                iconContainerColor = colors.primaryContainer,
                iconContentColor = colors.onPrimaryContainer,
                title = stringResource(Res.string.local_settings_encrypted_backup),
                detail = stringResource(Res.string.local_settings_encrypted_backup_detail),
                pills = {
                    DesktopMetaPill(
                        label = ".mkv",
                        containerColor = colors.primaryContainer.copy(alpha = 0.72f),
                        contentColor = colors.onPrimaryContainer,
                    )
                },
                actions = {
                    Button(
                        onClick = state::exportEncryptedBackup,
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.local_settings_backup))
                    }
                },
            )

            TransferOptionCard(
                shape = connectedRowShape(first = false, last = true),
                containerColor = colors.surfaceContainerLow,
                icon = MonicaIcons.Action.archive,
                iconShape = RoundedCornerShape(14.dp),
                iconContainerColor = colors.secondaryContainer,
                iconContentColor = colors.onSecondaryContainer,
                title = stringResource(Res.string.android_backup_title),
                androidDetails = true,
                inlineActions = false,
                pills = {
                    DesktopMetaPill(label = ".enc.zip")
                    DesktopMetaPill(label = "V2 · V1")
                },
                actions = {
                    FilledTonalButton(
                        onClick = { onPasswordAction(PasswordAction.EXPORT_ANDROID_V2) },
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.android_backup_export))
                    }
                    TextButton(
                        onClick = { onPasswordAction(PasswordAction.EXPORT_ANDROID_V1) },
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(Res.string.android_backup_legacy_export))
                    }
                },
            )
        }

        DesktopSectionHeader(
            title = stringResource(Res.string.webdav_backup_unencrypted),
            icon = MonicaIcons.Field.warning,
            accent = colors.tertiary,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TransferOptionCard(
                shape = connectedRowShape(first = true, last = false, outer = outerRadius),
                containerColor = colors.surfaceContainerLow,
                icon = MonicaIcons.Action.code,
                iconShape = RoundedCornerShape(12.dp),
                iconContainerColor = colors.surfaceContainerHigh,
                iconContentColor = colors.onSurfaceVariant,
                title = "Portable JSON",
                detail = stringResource(Res.string.local_settings_json_detail),
                pills = {
                    DesktopMetaPill(label = ".json")
                },
                actions = {
                    FilledTonalButton(
                        onClick = state::exportPortableJson,
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.export_data_button))
                    }
                },
            )
            LoginExportCard(
                shape = connectedRowShape(first = false, last = false, outer = outerRadius),
                title = stringResource(Res.string.transfer_bitwarden_title),
                detail = stringResource(Res.string.transfer_bitwarden_detail),
                extension = ".json", tag = "transfer-export-bitwarden", busy = state.exchangeBusy,
                onClick = state::previewBitwardenExport,
            )
            LoginExportCard(
                shape = connectedRowShape(first = false, last = true, outer = outerRadius),
                title = stringResource(Res.string.local_settings_password_csv),
                detail = stringResource(Res.string.local_settings_csv_detail),
                extension = ".csv", tag = "transfer-export-csv", busy = state.exchangeBusy,
                onClick = state::previewCsvExport,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoginExportCard(
    shape: Shape, title: String, detail: String, extension: String, tag: String, busy: Boolean, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    TransferOptionCard(
        shape = shape,
        containerColor = colors.surfaceContainerLow,
        icon = MonicaIcons.Field.document,
        iconShape = RoundedCornerShape(12.dp),
        iconContainerColor = colors.surfaceContainerHigh,
        iconContentColor = colors.onSurfaceVariant,
        title = title, detail = detail,
        pills = { DesktopMetaPill(label = extension) },
        actions = {
            FilledTonalButton(
                modifier = Modifier.testTag(tag), onClick = onClick, enabled = !busy, shapes = ButtonDefaults.shapes(),
            ) {
                Icon(MonicaIcons.Action.exportFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.export_data_button))
            }
        },
    )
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportModeCard(
    importMode: PortableImportMode,
    busy: Boolean,
    onImportModeChange: (PortableImportMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val replace = importMode == PortableImportMode.REPLACE
    val clock = rememberMonicaExpansionClock(replace, reduceAnimations = !desktopMotionEnabled())
    Surface(
        shape = connectedRowShape(first = true, last = false),
        color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val inline = maxWidth >= 500.dp * scale
                val label: @Composable () -> Unit = {
                    Text(
                        stringResource(Res.string.local_settings_import_mode),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                val buttons: @Composable () -> Unit = {
                    Box(if (inline) Modifier.width(310.dp * scale) else Modifier.fillMaxWidth()) {
                        ConnectedChoiceGroup(
                            labels = listOf(stringResource(Res.string.local_settings_merge), stringResource(Res.string.local_settings_replace)),
                            selectedIndex = if (replace) 1 else 0,
                            enabled = { !busy },
                            onSelect = { onImportModeChange(if (it == 0) PortableImportMode.MERGE else PortableImportMode.REPLACE) },
                        )
                    }
                }
                if (inline) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { label() }
                        buttons()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        label()
                        buttons()
                    }
                }
            }
            MonicaExpandableBody(clock) {
                DesktopInlineBanner(
                    modifier = Modifier.padding(top = 8.dp),
                    icon = MonicaIcons.Field.warning,
                    message = stringResource(Res.string.local_settings_replace_warning),
                    tone = DesktopBannerTone.ERROR,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnifiedImportHeroCard(
    busy: Boolean,
    onChooseFile: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    TransferOptionCard(
        shape = connectedRowShape(first = false, last = false),
        containerColor = colors.surfaceContainer,
        icon = MonicaIcons.Action.importFile,
        iconShape = MaterialShapes.Cookie9Sided.toShape(),
        iconContainerColor = colors.primaryContainer,
        iconContentColor = colors.onPrimaryContainer,
        title = stringResource(Res.string.transfer_files),
        detail = stringResource(Res.string.transfer_detect),
        pills = {
            DesktopMetaPill(label = "Portable JSON")
            DesktopMetaPill(label = "Bitwarden JSON")
            DesktopMetaPill(label = stringResource(Res.string.local_settings_password_csv) + " · 1Password / LastPass")
            DesktopMetaPill(label = stringResource(Res.string.import_type_csv_bitwarden_title))
            DesktopMetaPill(label = stringResource(Res.string.import_type_csv_keepass_title))
        },
    ) {
        Button(
            onClick = onChooseFile,
            enabled = !busy,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.testTag("transfer-choose-file").heightIn(min = 44.dp),
        ) {
            Icon(MonicaIcons.Action.importFile, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.import_data_select_file))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferOptionCard(
    shape: Shape,
    containerColor: Color,
    icon: ImageVector,
    iconShape: Shape,
    iconContainerColor: Color,
    iconContentColor: Color,
    title: String,
    detail: String? = null,
    pills: (@Composable FlowRowScope.() -> Unit)? = null,
    banner: (@Composable () -> Unit)? = null,
    inlineActions: Boolean = true,
    androidDetails: Boolean = false,
    actions: @Composable FlowRowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxWidth(), shape = shape, color = containerColor) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            val inline = inlineActions && maxWidth >= 510.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val actionWidth = maxWidth * .36f
            val disclosure = if (androidDetails) rememberMonicaExpansionClock(expanded, reduceAnimations = !desktopMotionEnabled()) else null
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(42.dp),
                        shape = iconShape,
                        color = iconContainerColor,
                        contentColor = iconContentColor,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            pills?.invoke(this)
                        }
                        if (!detail.isNullOrBlank()) {
                            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                    if (disclosure != null) {
                        MonicaExpressiveToggleButton(
                            expanded = expanded,
                            clock = disclosure,
                            onClick = { expanded = !expanded },
                            contentDescriptionText = stringResource(if (expanded) Res.string.collapse else Res.string.expand),
                            modifier = Modifier.testTag("transfer-android-details"),
                        )
                    }
                    if (inline) FlowRow(Modifier.widthIn(max = actionWidth), content = actions)
                }
                if (disclosure != null) {
                    MonicaExpandableBody(disclosure) {
                        Text(
                            stringResource(Res.string.android_backup_detail),
                            modifier = Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (banner != null) Box(Modifier.padding(top = 10.dp)) { banner() }
                if (!inline) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        content = actions,
                    )
                }
            }
        }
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
