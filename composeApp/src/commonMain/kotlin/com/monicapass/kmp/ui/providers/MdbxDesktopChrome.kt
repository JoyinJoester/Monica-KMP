package com.monicapass.kmp.ui.providers

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.mdbx.MdbxFolderIndex
import com.monicapass.kmp.ui.ReducedMaterialMotion
import com.monicapass.kmp.ui.components.DesktopPageToolbar
import com.monicapass.kmp.ui.components.DesktopToolbarAdd
import com.monicapass.kmp.ui.components.DesktopToolbarControlShape
import com.monicapass.kmp.ui.components.DesktopToolbarControlSize
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.mdbxStatusMessage
import com.monicapass.kmp.ui.desktop.StatusAction
import com.monicapass.kmp.ui.desktop.WorkspaceStatusRow
import com.monicapass.kmp.ui.desktop.WorkspaceLocation
import com.monicapass.kmp.ui.desktop.workspaceStatusRowHeight
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxDesktopToolbar(
    state: MdbxWorkspaceState,
    app: VaultAppState?,
    showSearch: Boolean,
    registerSearchShortcut: Boolean,
    reduceAnimations: Boolean,
    onNavigateBack: () -> Unit,
    onCreateEntry: () -> Unit,
    onCreateFolder: () -> Unit,
    onCreateToken: () -> Unit,
    onOpenRemoteConfig: () -> Unit,
    onOpenLoginTransfer: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = state.connection?.name ?: stringResource(Res.string.mdbx_pc_title)
    val subtitle = if (state.unlocked && state.connection?.privateWorkingCopy == true) {
        stringResource(Res.string.mdbx_private_working_copy)
    } else null
    DesktopPageToolbar(
        tag = "workspace-toolbar",
        leading = { compact, _ ->
            DesktopTooltip(stringResource(Res.string.back)) {
                IconButton(
                    onClick = onNavigateBack,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("mdbx-back"),
                ) {
                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                }
            }
            Column(Modifier.weight(1f, fill = false)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.unlocked && !compact) {
                Spacer(Modifier.width(8.dp))
                NativeBadgePill(
                    label = "MDBX",
                    containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                )
            }
        },
        search = if (showSearch) { wide ->
            DesktopToolbarSearch(
                query = state.query,
                onQueryChange = { state.query = it },
                label = stringResource(Res.string.providers_search),
                wide = wide,
                searchTag = "mdbx-search",
                clearTag = "mdbx-search-clear",
                limit = 256,
                registerShortcut = registerSearchShortcut,
            )
        } else null,
        actions = { _, wide ->
            if (state.unlocked) {
                if (!state.tokenCollection && !state.identityRecovery) {
                    val canCreate = !state.busy && !state.trash && state.canCreate
                    if (state.folder == null) {
                        DesktopToolbarAdd(
                            label = stringResource(Res.string.providers_new_folder),
                            modifier = Modifier.testTag("mdbx-new-folder"),
                            enabled = canCreate,
                            compact = !wide,
                            onClick = onCreateFolder,
                        )
                    } else {
                        MdbxDesktopCreateControl(
                            state = state,
                            wide = wide,
                            enabled = canCreate,
                            reduceAnimations = reduceAnimations,
                            onCreateEntry = onCreateEntry,
                            onCreateFolder = onCreateFolder,
                            onCreateToken = onCreateToken,
                        )
                    }
                }
                MdbxDesktopMoreMenu(
                    state = state,
                    app = app,
                    onOpenRemoteConfig = onOpenRemoteConfig,
                    onOpenLoginTransfer = onOpenLoginTransfer,
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MdbxDesktopCreateControl(
    state: MdbxWorkspaceState,
    wide: Boolean,
    enabled: Boolean,
    reduceAnimations: Boolean,
    onCreateEntry: () -> Unit,
    onCreateFolder: () -> Unit,
    onCreateToken: () -> Unit,
) {
    DesktopEntryCreateControl(wide, enabled, reduceAnimations, onCreateEntry, onCreateFolder, "mdbx") { dismiss ->
        MonicaDropdownMenuItem(
            text = { Text(stringResource(Res.string.mdbx_pc_token_add)) },
            leadingIcon = { Icon(MonicaIcons.Action.code, null) },
            enabled = enabled,
            modifier = Modifier.testTag("mdbx-new-token"),
            onClick = { dismiss(); onCreateToken() },
        )
        MonicaDropdownMenuItem(
            text = { Text(stringResource(Res.string.passkey)) },
            leadingIcon = { Icon(MonicaIcons.Navigation.passkey, null) },
            enabled = enabled && state.passkeyIntent == null,
            modifier = Modifier.testTag("mdbx-passkey-transfer"),
            onClick = { dismiss(); state.choosePasskeys() },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopEntryCreateControl(
    wide: Boolean,
    enabled: Boolean,
    reduceAnimations: Boolean,
    onCreateEntry: () -> Unit,
    onCreateFolder: () -> Unit,
    tagPrefix: String,
    entryTag: String = "$tagPrefix-new-entry",
    extraItems: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    val motion = desktopMotionEnabled() && !reduceAnimations
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "entry_create_chevron",
    )
    val createLabel = stringResource(Res.string.providers_new_entry)
    val moreLabel = stringResource(Res.string.more_options)
    Box(Modifier.wrapContentSize(Alignment.TopEnd)) {
        if (wide) {
            MaterialTheme(motionScheme = if (motion) MaterialTheme.motionScheme else ReducedMaterialMotion) {
                SplitButtonLayout(
                    leadingButton = {
                        SplitButtonDefaults.LeadingButton(
                            onClick = onCreateEntry,
                            enabled = enabled,
                            modifier = Modifier.testTag(entryTag),
                        ) {
                            Icon(MonicaIcons.Action.add, null, Modifier.size(SplitButtonDefaults.LeadingIconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(createLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    trailingButton = {
                        SplitButtonDefaults.TrailingButton(
                            checked = expanded,
                            onCheckedChange = { expanded = it },
                            enabled = enabled,
                            modifier = Modifier.testTag("$tagPrefix-create-menu"),
                        ) {
                            Icon(
                                MonicaIcons.Action.expandMore,
                                contentDescription = moreLabel,
                                modifier = Modifier
                                    .size(SplitButtonDefaults.TrailingIconSize)
                                    .graphicsLayer { rotationZ = rotation },
                            )
                        }
                    },
                )
            }
        } else {
            DesktopTooltip(createLabel) {
                FilledIconButton(
                    onClick = { expanded = true },
                    enabled = enabled,
                    shape = DesktopToolbarControlShape,
                    modifier = Modifier.size(DesktopToolbarControlSize).testTag("$tagPrefix-create-menu"),
                ) {
                    Icon(MonicaIcons.Action.add, createLabel, Modifier.size(20.dp))
                }
            }
        }
        MonicaDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, 6.dp),
        ) {
            if (!wide) {
                MonicaDropdownMenuItem(
                    text = { Text(createLabel) },
                    leadingIcon = { Icon(MonicaIcons.Action.add, null) },
                    enabled = enabled,
                    modifier = Modifier.testTag(entryTag),
                    onClick = { expanded = false; onCreateEntry() },
                )
            }
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.providers_new_folder)) },
                leadingIcon = { Icon(MonicaIcons.Action.folder, null) },
                enabled = enabled,
                modifier = Modifier.testTag("$tagPrefix-new-folder"),
                onClick = { expanded = false; onCreateFolder() },
            )
            extraItems { expanded = false }
        }
    }
}

@Composable
private fun MdbxDesktopMoreMenu(
    state: MdbxWorkspaceState,
    app: VaultAppState?,
    onOpenRemoteConfig: () -> Unit,
    onOpenLoginTransfer: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val remoteEnabled = mdbxRemoteSyncActionEnabled(state)
    val showRemote = state.remoteSyncAvailable && !state.identityRecovery
    val showFolderTools = state.folder != null && !state.tokenCollection && !state.identityRecovery
    val showBackup = state.canExportBackup
    val showDatabaseToolsSection = showRemote || showFolderTools || showBackup
    val statusDot = when {
        state.remoteSyncFailed -> colors.error
        state.remoteSyncRunning -> colors.primary
        else -> null
    }
    Box(Modifier.wrapContentSize(Alignment.TopEnd)) {
        DesktopTooltip(stringResource(Res.string.more_options)) {
            IconButton(
                onClick = { expanded = true },
                modifier = Modifier.size(DesktopToolbarControlSize).testTag("mdbx-more"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options))
                    if (statusDot != null) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-2).dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusDot),
                        )
                    }
                }
            }
        }
        MonicaDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, 6.dp),
        ) {
            if (app != null) {
                MonicaDropdownMenuItem(
                    text = { Text(stringResource(Res.string.providers_back_local)) },
                    leadingIcon = { Icon(MonicaIcons.Navigation.home, null) },
                    enabled = !state.busy,
                    modifier = Modifier.testTag("mdbx-return-local"),
                    onClick = { expanded = false; state.returnToPasswords(); app.providers.hide() },
                )
            }
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.providers_reload)) },
                leadingIcon = { Icon(MonicaIcons.Action.refresh, null) },
                enabled = !state.busy,
                modifier = Modifier.testTag("mdbx-reload"),
                onClick = { expanded = false; state.refresh() },
            )
            if (!state.identityRecovery) {
                MonicaDropdownMenuItem(
                    text = { Text(stringResource(Res.string.mdbx_pc_snapshots)) },
                    leadingIcon = { Icon(MonicaIcons.Action.archive, null) },
                    enabled = !state.busy,
                    modifier = Modifier.testTag("mdbx-snapshots-open"),
                    onClick = { expanded = false; state.showSnapshots() },
                )
            }
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.providers_history)) },
                leadingIcon = { Icon(MonicaIcons.Action.history, null) },
                enabled = !state.busy,
                modifier = Modifier.testTag("mdbx-history-open"),
                onClick = { expanded = false; state.showHistory() },
            )
            if (showDatabaseToolsSection) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = desktopHairlineColor())
                Text(
                    text = stringResource(Res.string.workspace_database_tools),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
                if (showRemote) {
                    MonicaDropdownMenuItem(
                        text = { Text("WebDAV · " + stringResource(Res.string.mdbx_sync_status_label)) },
                        leadingIcon = { Icon(MonicaIcons.Action.sync, null) },
                        enabled = remoteEnabled,
                        modifier = Modifier.testTag("mdbx-remote-config"),
                        onClick = { expanded = false; onOpenRemoteConfig() },
                    )
                    if (state.connection?.remoteSync != null) {
                        MonicaDropdownMenuItem(
                            text = { Text(stringResource(Res.string.sync_now)) },
                            leadingIcon = { Icon(MonicaIcons.Action.refresh, null) },
                            enabled = remoteEnabled,
                            modifier = Modifier.testTag("mdbx-remote-now"),
                            onClick = { expanded = false; state.flushRemote() },
                        )
                    }
                }
                if (showFolderTools) {
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.migration_title)) },
                        leadingIcon = { Icon(MonicaIcons.Action.exportFile, null) },
                        enabled = !state.busy && !state.trash && !state.recoveryBlocked && state.pendingOperations.isEmpty(),
                        modifier = Modifier.testTag("mdbx-transfer"),
                        onClick = { expanded = false; onOpenLoginTransfer() },
                    )
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.mdbx_pc_copy_steam_in)) },
                        leadingIcon = { Icon(MonicaIcons.Navigation.steam, null) },
                        enabled = !state.busy && !state.trash && state.canCreate,
                        modifier = Modifier.testTag("mdbx-copy-steam-in"),
                        onClick = { expanded = false; state.chooseLocalSteam() },
                    )
                }
                if (showBackup) {
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.mdbx_complete_backup)) },
                        leadingIcon = { Icon(MonicaIcons.Action.exportFile, null) },
                        enabled = !state.busy,
                        modifier = Modifier.testTag("mdbx-complete-backup"),
                        onClick = { expanded = false; state.exportBackup() },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = desktopHairlineColor())
            MonicaDropdownMenuItem(
                text = { Text("MDBX · " + stringResource(Res.string.providers_lock)) },
                leadingIcon = { Icon(MonicaIcons.Navigation.passwords, null) },
                modifier = Modifier.testTag("mdbx-lock"),
                onClick = { expanded = false; state.lock() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun MdbxDesktopViewBar(
    state: MdbxWorkspaceState,
    reduceAnimations: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = desktopMotionEnabled() && !reduceAnimations
    val showTokens = !state.identityRecovery
    val allSelected = !state.tokenCollection && !state.trash
    val tokensSelected = state.tokenCollection
    val trashSelected = !state.tokenCollection && state.trash
    val allLabel = stringResource(Res.string.providers_all)
    val tokensLabel = stringResource(Res.string.mdbx_token_collection)
    val trashLabel = stringResource(Res.string.providers_trash)
    val selectAll = {
        if (state.tokenCollection) state.closeTokenCollection(showTrash = false)
        else if (state.trash) state.toggleTrash()
    }
    val selectTokens = {
        if (!state.tokenCollection) state.showTokenCollection()
    }
    val selectTrash = {
        if (state.tokenCollection) state.closeTokenCollection(showTrash = true)
        else if (!state.trash) state.toggleTrash()
    }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.fillMaxWidth().testTag("mdbx-view-bar")) {
        val useConnectedRow = maxWidth / fontScale >= if (showTokens) 280.dp else 200.dp
        val toggleColors = ToggleButtonDefaults.colors(
            containerColor = colors.surfaceContainerLow,
            contentColor = colors.onSurfaceVariant,
            checkedContainerColor = colors.secondaryContainer,
            checkedContentColor = colors.onSecondaryContainer,
        )
        MaterialTheme(motionScheme = if (motion) MaterialTheme.motionScheme else ReducedMaterialMotion) {
            if (useConnectedRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    Box(Modifier.weight(1f)) {
                        DesktopTooltip(allLabel) {
                            ToggleButton(
                                checked = allSelected,
                                onCheckedChange = { if (!allSelected) selectAll() },
                                enabled = !state.busy,
                                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                colors = toggleColors,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth().testTag("mdbx-view-all"),
                            ) {
                                Icon(MonicaIcons.Action.folder, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(allLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (showTokens) {
                        Box(Modifier.weight(1.18f)) {
                            DesktopTooltip(tokensLabel) {
                                ToggleButton(
                                    checked = tokensSelected,
                                    onCheckedChange = { if (!tokensSelected) selectTokens() },
                                    enabled = !state.busy,
                                    shapes = ButtonGroupDefaults.connectedMiddleButtonShapes(),
                                    colors = toggleColors,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("mdbx-token-collection"),
                                ) {
                                    Icon(MonicaIcons.Action.code, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tokensLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        DesktopTooltip(trashLabel) {
                            ToggleButton(
                                checked = trashSelected,
                                onCheckedChange = { selectTrash() },
                                enabled = !state.busy,
                                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                colors = toggleColors,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth().testTag("mdbx-trash-toggle"),
                            ) {
                                Icon(MonicaIcons.Action.delete, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(trashLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExpressiveFilterChip(
                        selected = allSelected,
                        onClick = selectAll,
                        enabled = !state.busy,
                        animated = !reduceAnimations,
                        leadingIcon = { Icon(MonicaIcons.Action.folder, null, Modifier.size(16.dp)) },
                        label = { Text(allLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("mdbx-view-all"),
                    )
                    if (showTokens) {
                        ExpressiveFilterChip(
                            selected = tokensSelected,
                            onClick = selectTokens,
                            enabled = !state.busy,
                            animated = !reduceAnimations,
                            leadingIcon = { Icon(MonicaIcons.Action.code, null, Modifier.size(16.dp)) },
                            label = { Text(tokensLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("mdbx-token-collection"),
                        )
                    }
                    ExpressiveFilterChip(
                        selected = trashSelected,
                        onClick = selectTrash,
                        enabled = !state.busy,
                        animated = !reduceAnimations,
                        leadingIcon = { Icon(MonicaIcons.Action.delete, null, Modifier.size(16.dp)) },
                        label = { Text(trashLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("mdbx-trash-toggle"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxDesktopBreadcrumb(
    state: MdbxWorkspaceState,
    folderIndex: MdbxFolderIndex,
    reduceAnimations: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val pathMotion = if (reduceAnimations || !materialMotionEnabled()) Modifier
    else Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())
    Box(Modifier.fillMaxWidth().then(pathMotion)) {
        val currentFolder = state.folder
        val showTransfer = !state.identityRecovery &&
            (state.treeIntent != null || !state.trash && currentFolder != null && state.saved.any { it.location != state.connection?.location })
        if (currentFolder != null || showTransfer) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("mdbx-breadcrumb"),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerLow,
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (currentFolder != null) {
                        val ancestors = folderIndex.ancestors(currentFolder.id)
                        DesktopTooltip(stringResource(Res.string.move_folder_database_root_target)) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .rowAction(enabled = !state.busy, role = Role.Button, onClick = state::root)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    MonicaIcons.Action.folder,
                                    contentDescription = stringResource(Res.string.move_folder_database_root_target),
                                    modifier = Modifier.size(16.dp),
                                    tint = colors.primary,
                                )
                            }
                        }
                        ancestors.forEachIndexed { index, crumb ->
                            if (index > 0) {
                                Text("›", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            }
                            val isCurrent = index == ancestors.lastIndex
                            if (isCurrent) {
                                Text(
                                    text = crumb.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            } else {
                                Text(
                                    text = crumb.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .rowAction(enabled = !state.busy, role = Role.Button, onClick = { state.select(crumb) })
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    if (showTransfer) {
                        Spacer(Modifier.width(4.dp))
                        MdbxTreeTransferActions(state)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxDesktopRowActionButton(
    isTrash: Boolean,
    enabled: Boolean,
    reduceAnimations: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val actionDesc = stringResource(if (isTrash) Res.string.providers_restore else Res.string.delete)
    val targetTint = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        isTrash -> colors.primary
        hovered || focused -> colors.error
        else -> colors.onSurfaceVariant.copy(alpha = 0.72f)
    }
    val tint by animateColorAsState(
        targetValue = targetTint,
        animationSpec = if (desktopMotionEnabled() && !reduceAnimations) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "mdbx_row_action_tint",
    )
    DesktopTooltip(actionDesc) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interactions,
            modifier = Modifier.size(36.dp).testTag(testTag),
        ) {
            Icon(
                imageVector = if (isTrash) MonicaIcons.Action.refresh else MonicaIcons.Action.delete,
                contentDescription = actionDesc,
                modifier = Modifier.size(18.dp),
                tint = tint,
            )
        }
    }
}

@Composable
internal fun MdbxStandaloneStatusBar(
    state: MdbxWorkspaceState,
    folderIndex: MdbxFolderIndex,
    reduceAnimations: Boolean,
    onOpenRemoteConfig: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val vaultName = state.connection?.name?.takeIf { it.isNotBlank() } ?: "MDBX"
    val segments = buildList {
        if (state.tokenCollection) add(stringResource(Res.string.mdbx_token_collection))
        else addAll(folderIndex.ancestors(state.detail?.item?.folderId ?: state.folder?.id).map { it.title })
        if (state.trash) add(stringResource(Res.string.providers_trash))
        state.detail?.item?.title?.takeIf { it.isNotBlank() }?.let { add(it) }
        if (isEmpty()) add(stringResource(Res.string.providers_all))
    }
    WorkspaceStatusRow(workspaceStatusRowHeight(), WorkspaceLocation(vaultName, segments), "mdbx-status-bar", "mdbx-status") {
        val canSync = state.remoteSyncAvailable && !state.identityRecovery && mdbxRemoteSyncActionEnabled(state)
        mdbxStatusMessage(state)?.let { message ->
            val failed = state.remoteSyncFailed
            StatusAction("mdbx-status-message", message, if (failed && canSync) onOpenRemoteConfig else null,
                color = if (failed) colors.onErrorContainer else colors.onSurfaceVariant,
                container = if (failed) colors.errorContainer else colors.surfaceContainerHigh,
                icon = when {
                    failed -> MonicaIcons.Field.warning
                    state.exportedBackup != null || state.copiedSteam -> MonicaIcons.Action.check
                    state.recoveryPath != null -> MonicaIcons.Field.security
                    else -> MonicaIcons.Action.sync
                },
                iconTint = if (failed) colors.onErrorContainer else colors.primary,
                running = state.remoteSyncRunning, reduceAnimations = reduceAnimations)
        }
        if (state.connection?.remoteSync != null && state.remoteSyncAvailable && !state.identityRecovery) {
            StatusAction("mdbx-status-sync", stringResource(Res.string.sync_now), state::flushRemote,
                colors.onSurface, MonicaIcons.Action.sync, colors.surfaceContainerHigh, iconTint = colors.primary,
                enabled = canSync, reduceAnimations = reduceAnimations)
        }
        StatusAction("mdbx-status-lock", "MDBX · " + stringResource(Res.string.providers_lock), { state.lock() },
            colors.onSurface, MonicaIcons.Navigation.passwords, colors.surfaceContainerHighest,
            iconOnly = true, reduceAnimations = reduceAnimations)
    }
}
