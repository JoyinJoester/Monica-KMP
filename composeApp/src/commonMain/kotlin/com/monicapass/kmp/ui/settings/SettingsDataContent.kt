package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.CsvExportReview
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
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
            }
        }
        ExportTransferCenter(
            state = state,
            onPasswordAction = onPasswordAction,
        )
        state.csvReview?.let { review ->
            CsvExportReviewDialog(state = state, review = review)
        }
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
            shape = paneShape,
            containerColor = colors.surfaceContainerLow,
            icon = MonicaIcons.Action.archive,
            iconShape = RoundedCornerShape(14.dp),
            iconContainerColor = colors.secondaryContainer,
            iconContentColor = colors.onSecondaryContainer,
            title = stringResource(Res.string.android_backup_title),
            detail = stringResource(Res.string.android_backup_detail),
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

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 2.dp),
            color = desktopHairlineColor(),
        )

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
    val heroShape = if (desktop) DesktopExpressive.identity else RoundedCornerShape(24.dp)
    val paneShape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp)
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

        TransferOptionCard(
            shape = heroShape,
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
            shape = paneShape,
            containerColor = colors.surfaceContainerLow,
            icon = MonicaIcons.Action.archive,
            iconShape = RoundedCornerShape(14.dp),
            iconContainerColor = colors.secondaryContainer,
            iconContentColor = colors.onSecondaryContainer,
            title = stringResource(Res.string.android_backup_title),
            detail = stringResource(Res.string.android_backup_detail),
            pills = {
                DesktopMetaPill(label = ".enc.zip")
                DesktopMetaPill(label = "V2")
                DesktopMetaPill(label = "V1")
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

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 2.dp),
            color = desktopHairlineColor(),
        )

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
                trailingCompactAction = true,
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
            TransferOptionCard(
                shape = connectedRowShape(first = false, last = true, outer = outerRadius),
                containerColor = colors.surfaceContainerLow,
                icon = MonicaIcons.Field.document,
                iconShape = RoundedCornerShape(12.dp),
                iconContainerColor = colors.surfaceContainerHigh,
                iconContentColor = colors.onSurfaceVariant,
                title = stringResource(Res.string.local_settings_password_csv),
                detail = stringResource(Res.string.local_settings_csv_detail),
                pills = {
                    DesktopMetaPill(label = ".csv")
                },
                trailingCompactAction = true,
                actions = {
                    FilledTonalButton(
                        onClick = state::previewCsvExport,
                        enabled = !state.exchangeBusy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.export_data_button))
                    }
                },
            )
        }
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
    val desktop = isDesktopUi
    val motion = desktopMotionEnabled()
    val isReplace = importMode == PortableImportMode.REPLACE
    val targetIconBg = if (isReplace) colors.errorContainer else colors.secondaryContainer
    val targetIconFg = if (isReplace) colors.onErrorContainer else colors.onSecondaryContainer
    val animatedIconBg by animateColorAsState(
        targetValue = targetIconBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "import_mode_icon_bg",
    )
    val animatedIconFg by animateColorAsState(
        targetValue = targetIconFg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "import_mode_icon_fg",
    )
    val iconBg = if (motion) animatedIconBg else targetIconBg
    val iconFg = if (motion) animatedIconFg else targetIconFg
    val modes = listOf(PortableImportMode.MERGE, PortableImportMode.REPLACE)
    val fontScale = LocalDensity.current.fontScale

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(if (desktop) 18.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = iconBg,
                    contentColor = iconFg,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isReplace) MonicaIcons.Field.warning else MonicaIcons.Settings.tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(Res.string.local_settings_import_mode),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
            }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = fontScale > 1.3f || maxWidth < 340.dp
                if (stacked) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        modes.forEach { mode ->
                            val replace = mode == PortableImportMode.REPLACE
                            val selected = importMode == mode
                            ToggleButton(
                                checked = selected,
                                onCheckedChange = { if (it) onImportModeChange(mode) },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurfaceVariant,
                                    checkedContainerColor = if (replace) colors.errorContainer else colors.secondaryContainer,
                                    checkedContentColor = if (replace) colors.onErrorContainer else colors.onSecondaryContainer,
                                ),
                            ) {
                                Icon(
                                    imageVector = if (replace) MonicaIcons.Field.warning else MonicaIcons.Action.add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(if (replace) Res.string.local_settings_replace else Res.string.local_settings_merge),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        modes.forEachIndexed { index, mode ->
                            val replace = mode == PortableImportMode.REPLACE
                            val selected = importMode == mode
                            ToggleButton(
                                checked = selected,
                                onCheckedChange = { if (it) onImportModeChange(mode) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                shapes = if (index == 0) {
                                    ButtonGroupDefaults.connectedLeadingButtonShapes()
                                } else {
                                    ButtonGroupDefaults.connectedTrailingButtonShapes()
                                },
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurfaceVariant,
                                    checkedContainerColor = if (replace) colors.errorContainer else colors.secondaryContainer,
                                    checkedContentColor = if (replace) colors.onErrorContainer else colors.onSecondaryContainer,
                                ),
                            ) {
                                Icon(
                                    imageVector = if (replace) MonicaIcons.Field.warning else MonicaIcons.Action.add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(if (replace) Res.string.local_settings_replace else Res.string.local_settings_merge),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (isReplace) {
                DesktopInlineBanner(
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
    val desktop = isDesktopUi
    val fontScale = LocalDensity.current.fontScale

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.identity else RoundedCornerShape(24.dp),
        color = colors.surfaceContainer,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().padding(if (desktop) 20.dp else 18.dp),
        ) {
            val compact = maxWidth < 360.dp || fontScale > 1.3f
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(46.dp),
                        shape = MaterialShapes.Cookie9Sided.toShape(),
                        color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = MonicaIcons.Action.importFile,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.transfer_files),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = stringResource(Res.string.transfer_detect),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopMetaPill(
                        label = "Portable JSON",
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                        icon = MonicaIcons.Action.code,
                    )
                    DesktopMetaPill(
                        label = "Bitwarden JSON",
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                        icon = MonicaIcons.Field.security,
                    )
                    DesktopMetaPill(
                        label = stringResource(Res.string.local_settings_password_csv) + " · 1Password",
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                        icon = MonicaIcons.Field.document,
                    )
                }

                Button(
                    onClick = onChooseFile,
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .testTag("transfer-choose-file")
                        .then(if (compact) Modifier.fillMaxWidth() else Modifier)
                        .heightIn(min = 44.dp),
                ) {
                    Icon(MonicaIcons.Action.importFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.import_data_select_file))
                }
            }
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
    trailingCompactAction: Boolean = false,
    actions: @Composable FlowRowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val fontScale = LocalDensity.current.fontScale

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = containerColor,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().padding(if (desktop) 18.dp else 16.dp),
        ) {
            val inlineAction = trailingCompactAction && maxWidth >= 500.dp && fontScale <= 1.2f && banner == null
            if (inlineAction) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = iconShape,
                        color = iconContainerColor,
                        contentColor = iconContentColor,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (pills != null) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    content = pills,
                                )
                            }
                        }
                        if (!detail.isNullOrBlank()) {
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        content = actions,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(40.dp),
                            shape = iconShape,
                            color = iconContainerColor,
                            contentColor = iconContentColor,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            if (pills != null) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    content = pills,
                                )
                            }
                            if (!detail.isNullOrBlank()) {
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    banner?.invoke()
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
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
