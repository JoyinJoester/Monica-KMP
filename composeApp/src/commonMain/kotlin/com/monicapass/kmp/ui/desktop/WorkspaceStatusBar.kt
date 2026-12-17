package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.monicapass.kmp.domain.analyzePasswordSecurity
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
private fun rememberSuggestionCount(app: VaultAppState): Int {
    val entries = app.entries
    // Key only the computation: the editor/content remains in the same composition when data changes.
    return key(entries, app.desktopSessionVersion) {
        val result by produceState(0) {
            while (true) {
                val now = app.currentEpochMillis()
                value = withContext(Dispatchers.Default) {
                    analyzePasswordSecurity(entries, now).findings.size
                }
                delay(60_000)
            }
        }
        result
    }
}

/** Owned by the unlocked app shell; a lock or privacy shield disposes vault identity, results and actions. */
@Composable
internal fun DesktopWorkspaceStatusHost(app: VaultAppState, content: @Composable () -> Unit) {
    if (!app.desktopWorkspace.enabled || !app.isUnlocked) { content(); return }
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxSize().testTag("workspace-status-host")) {
        val compact = maxWidth < DESKTOP_SHELL_EXPANDED_WIDTH || maxWidth / fontScale < 800.dp
        DesktopWorkspaceStatusHostContent(compact = compact, app = app, content = content)
    }
}

@Composable
private fun DesktopWorkspaceStatusHostContent(compact: Boolean, app: VaultAppState, content: @Composable () -> Unit) {
    val activities = workspaceActivities(app)
    var activityOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val standaloneConnections = app.providers.visible && !app.settingsConnectionsOpen
    val visible = !compact && (app.currentDestination != VaultDestination.SETTINGS || standaloneConnections)
    // Settings hides status contents, not the shell's bottom inset. Size both states from
    // the current typography so navigation and font changes cannot move the dock button.
    val statusRowHeight = with(density) {
        maxOf(36.dp, MaterialTheme.typography.bodySmall.lineHeight.toDp(), MaterialTheme.typography.labelMedium.lineHeight.toDp())
    }
    LaunchedEffect(visible) { if (!visible) activityOpen = false }
    val editorLocation = remember { mutableStateOf<EditorLocation?>(null) }
    // Keep the body at the same composition location so hiding the bar cannot reset editors.
    Layout(modifier = Modifier.fillMaxSize(), content = {
        Box(Modifier.fillMaxSize().testTag("workspace-status-content")) {
            CompositionLocalProvider(LocalEditorLocation provides editorLocation) { content() }
        }
        Box {
            if (visible) WorkspaceStatusStrip(
                rowHeight = statusRowHeight,
                location = editorLocation.value?.location ?: workspaceLocation(app, workspaceVaultName(app)),
                activity = activities.primaryActivity(),
                suggestionCount = rememberSuggestionCount(app),
                onActivity = { activityOpen = true },
                onSecurity = { app.desktopSecurityTool.open(app.desktopSessionVersion) },
                onLock = app::lock,
            )
            else if (!compact) Column(Modifier.fillMaxWidth().testTag("workspace-status-inset")) {
                // Match the divider and row rounding separately at fractional display scales.
                Spacer(Modifier.height(1.dp))
                Spacer(Modifier.height(statusRowHeight))
            }
        }
    }) { children, constraints ->
        val bar = children[1].measure(constraints.copy(minHeight = 0))
        val height = (constraints.maxHeight - bar.height).coerceAtLeast(0)
        val body = children[0].measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(constraints.maxWidth, constraints.maxHeight) {
            body.placeRelative(0, 0)
            bar.placeRelative(0, height)
        }
    }
    if (visible && activityOpen) AlertDialog(onDismissRequest = { activityOpen = false },
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.workspace_activity)) },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            activities.sortedByDescending { it.phase.priority }.forEach { activity ->
                Column {
                    Text(activityTitle(activity), style = MaterialTheme.typography.titleSmall)
                    Text(activityText(activity), color = phaseColor(activity.phase), style = MaterialTheme.typography.bodyMedium)
                    if (activity.count > 0) Text(stringResource(Res.string.workspace_review_count, activity.count))
                }
            }
            HorizontalDivider()
            Text(stringResource(Res.string.workspace_activity_help), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(Res.string.workspace_audit_scope), style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { TextButton({
            activityOpen = false
            val version = app.desktopSessionVersion
            app.desktopWorkspace.requestLeave {
                if (app.isUnlocked && app.desktopSessionVersion == version && !app.isBusy && !app.exchangeBusy && !app.editorSaveBusy &&
                    !app.providers.busy && !app.providers.mdbx.busy && !app.providers.cloud.busy) {
                    closeLocalWorkspaceDetail(app)
                    app.providers.hide()
                    app.openSettingsPage("DATA")
                }
            }
        }, enabled = !app.isBusy && !app.exchangeBusy && !app.editorSaveBusy && !app.providers.busy && !app.providers.mdbx.busy && !app.providers.cloud.busy) { Text(stringResource(Res.string.workspace_open_data)) } },
        dismissButton = { TextButton({ activityOpen = false }) { Text(stringResource(Res.string.close)) } })
}

@Composable
private fun workspaceVaultName(app: VaultAppState): String {
    val providers = app.providers
    if (providers.visible) return when {
        providers.cloud.visible -> providers.cloud.activeAccount?.name?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.workspace_cloud)
        providers.mdbx.visible -> providers.mdbx.connection?.name?.takeIf { it.isNotBlank() } ?: "MDBX"
        providers.page == ProviderPage.CONNECTIONS -> stringResource(Res.string.workspace_sources)
        providers.activeName.isNotBlank() -> providers.activeName
        providers.page == ProviderPage.KEEPASS -> "KeePass"
        providers.page == ProviderPage.BITWARDEN -> "Bitwarden"
        else -> "WebDAV"
    }

    val aggregate = app.returnToUnifiedVault || app.currentDestination == VaultDestination.VAULT_V2
    val sourceKey = app.currentNativeRecord?.sourceKey ?: when {
        aggregate -> app.unifiedVaultSource
        app.currentDestination == VaultDestination.PASSWORDS -> app.passwordFolderFilter?.sourceKey ?: app.selectedPasswordSourceKey
        app.currentDestination in setOf(
            VaultDestination.WALLET,
            VaultDestination.NOTES,
            VaultDestination.AUTHENTICATOR,
            VaultDestination.PASSKEY,
            VaultDestination.STEAM,
        ) -> app.secondarySourceKey(app.currentDestination)
        else -> "local"
    }
    val local = stringResource(Res.string.category_selection_menu_local_database)
    if (sourceKey == "local") return local
    val sources = providers.sourceTiles()
    sources.firstOrNull { it.key == sourceKey }?.let { return it.name }
    if (!aggregate && app.currentDestination == VaultDestination.PASSWORDS) when (app.selectedPasswordSource) {
        PasswordSourceFilter.LOCAL -> return local
        PasswordSourceFilter.KEEPASS -> return "KeePass"
        PasswordSourceFilter.BITWARDEN -> return "Bitwarden"
        PasswordSourceFilter.MDBX -> return "MDBX"
        PasswordSourceFilter.ALL -> Unit
    }
    return if (sources.isEmpty()) local else stringResource(Res.string.password_picker_all_databases)
}

private fun closeLocalWorkspaceDetail(app: VaultAppState) {
    app.cancelPasswordAuthenticatorScan()
    app.isAddDialogOpen = false
    app.desktopWorkspace.resetEditors()
    app.select(null)
    app.closeSecondaryEditor()
    app.closeSecondaryDetail()
}

@Composable
private fun WorkspaceStatusStrip(
    rowHeight: Dp,
    location: WorkspaceLocation,
    activity: WorkspaceActivity?,
    suggestionCount: Int,
    onActivity: () -> Unit,
    onSecurity: () -> Unit,
    onLock: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainer).testTag("workspace-status-wide")) {
        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = .24f))
        Row(
            Modifier.fillMaxWidth().height(rowHeight).padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.weight(1f)) {
                DesktopTooltip(location.path) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.semantics { contentDescription = location.path },
                    ) {
                        Surface(
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = colors.surfaceContainerHigh,
                            contentColor = colors.onSurface,
                        ) {
                            Text(
                                location.vault,
                                Modifier.widthIn(max = 180.dp).padding(horizontal = 9.dp, vertical = 2.dp).testTag("workspace-vault-name"),
                                color = colors.onSurface,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (location.segments.isNotEmpty()) Text(
                            "› " + location.segments.joinToString(" › "),
                            Modifier.weight(1f, fill = false).testTag("workspace-location"),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (activity != null) {
                val phase = activity.phase
                val label = if (phase == WorkspacePhase.DIRTY || phase == WorkspacePhase.SAVING) activityText(activity)
                    else activityTitle(activity) + " · " + activityText(activity)
                StatusAction("workspace-activity", label, onActivity, phaseColor(phase),
                    running = phase in setOf(WorkspacePhase.RUNNING, WorkspacePhase.SYNCING, WorkspacePhase.SAVING))
            }
            if (suggestionCount > 0) {
                val label = stringResource(Res.string.workspace_audit_count, suggestionCount)
                StatusAction("workspace-security", label, onSecurity, colors.onSurfaceVariant,
                    icon = MonicaIcons.Field.security, iconTint = colors.primary,
                    tooltip = stringResource(Res.string.workspace_audit_scope))
            }
            StatusAction("workspace-lock", stringResource(Res.string.local_lock_vault), onLock, colors.onSurfaceVariant,
                icon = MonicaIcons.Navigation.passwords, iconOnly = true)
        }
    }
}

@Composable
private fun StatusAction(
    tag: String, label: String, click: () -> Unit, color: Color, icon: ImageVector? = null,
    iconTint: Color = color, iconOnly: Boolean = false, running: Boolean = false, tooltip: String = label,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val background = when {
        focused -> colors.secondaryContainer.copy(alpha = 0.72f)
        hovered -> colors.surfaceContainerHigh
        else -> Color.Transparent
    }
    DesktopTooltip(tooltip) {
        Row(
            Modifier.testTag(tag)
                .clip(RoundedCornerShape(10.dp))
                .background(background)
                .rowAction(role = Role.Button, interactionSource = interactions, onClick = click)
                .semantics { contentDescription = label }
                .sizeIn(minWidth = 36.dp, minHeight = 30.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            if (running) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = color)
            else if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = iconTint)
            if (!iconOnly) Text(label, Modifier.widthIn(max = 240.dp), color = color, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun activityTitle(activity: WorkspaceActivity) = stringResource(activity.title)
@Composable private fun activityText(activity: WorkspaceActivity) = stringResource(activity.phase.label)
@Composable private fun phaseColor(phase: WorkspacePhase) = when (phase) {
    WorkspacePhase.FAILED, WorkspacePhase.CONFLICT -> MaterialTheme.colorScheme.error
    WorkspacePhase.PENDING, WorkspacePhase.REFRESH -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
