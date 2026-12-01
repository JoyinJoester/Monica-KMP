package com.monicapass.kmp.ui.desktop

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.analyzePasswordSecurity
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.webdav.WebDavPath
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.localDestinationItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal data class WorkspaceSecuritySummary(val total: Int, val atRisk: Int)
internal data class WorkspaceCrumb(val id: String, val label: String, val navigate: (() -> Unit)? = null)

@Composable
private fun rememberWorkspaceSecurity(app: VaultAppState): WorkspaceSecuritySummary? {
    val entries = app.entries
    // Key only the computation: the editor/content remains in the same composition when data changes.
    return key(entries, app.desktopSessionVersion) {
        val result by produceState<WorkspaceSecuritySummary?>(null) {
            while (true) {
                val now = app.currentEpochMillis()
                value = withContext(Dispatchers.Default) {
                    val report = analyzePasswordSecurity(entries, now)
                    WorkspaceSecuritySummary(report.totalPasswords, report.findings.size)
                }
                delay(60_000)
            }
        }
        result
    }
}

private class WorkspaceStatusPlacement { var inlineCount by mutableIntStateOf(0) }
private class WorkspaceStatusSlot(val compact: Boolean, val placement: WorkspaceStatusPlacement, val content: @Composable () -> Unit)
private val LocalWorkspaceStatus = compositionLocalOf<WorkspaceStatusSlot?> { null }

/** Lists own the compact strip immediately after their toolbar; other pages retain a footer. */
@Composable
internal fun InlineWorkspaceStatus() {
    val slot = LocalWorkspaceStatus.current ?: return
    DisposableEffect(slot.placement) {
        slot.placement.inlineCount++
        onDispose { slot.placement.inlineCount-- }
    }
    if (slot.compact) slot.content()
}

/** Owned by the unlocked app shell; a lock or privacy shield disposes paths, results and actions. */
@Composable
internal fun DesktopWorkspaceStatusHost(app: VaultAppState, content: @Composable () -> Unit) {
    if (!app.desktopWorkspace.enabled || !app.isUnlocked) { content(); return }
    val security = rememberWorkspaceSecurity(app)
    val activities = workspaceActivities(app)
    val path = workspacePath(app)
    var activityOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    var width by remember { mutableIntStateOf(0) }
    val compact = with(density) { width.toDp() < 900.dp || width.toDp() / fontScale < 800.dp }
    val placement = remember { WorkspaceStatusPlacement() }
    val inlineStrip: @Composable () -> Unit = {
        WorkspaceStatusStrip(path.filter { it.id != "page" }, activities, security, true, { activityOpen = true },
            { app.desktopSecurityTool.open(app.desktopSessionVersion) }, app::lock, app.reduceAnimations)
    }
    // The body stays at one composition location through resizing and editor transitions.
    // Registration is tied to the actual list composition, including compact detail navigation.
    CompositionLocalProvider(LocalWorkspaceStatus provides WorkspaceStatusSlot(compact, placement, inlineStrip)) {
        Layout(modifier = Modifier.fillMaxSize().onSizeChanged { width = it.width }.testTag("workspace-status-host"), content = {
            Box(Modifier.fillMaxSize().testTag("workspace-status-content")) { content() }
            Box {
                if (!compact || placement.inlineCount == 0) WorkspaceStatusStrip(path, activities, security, compact,
                    { activityOpen = true }, { app.desktopSecurityTool.open(app.desktopSessionVersion) }, app::lock, app.reduceAnimations)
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
    }
    if (activityOpen) AlertDialog(onDismissRequest = { activityOpen = false },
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
private fun workspacePath(app: VaultAppState): List<WorkspaceCrumb> {
    val destination = if (app.returnToUnifiedVault) VaultDestination.VAULT_V2 else app.currentDestination
    val p = app.providers
    val m = p.mdbx
    val c = p.cloud
    val canNavigate = !app.isBusy && !app.exchangeBusy && !app.editorSaveBusy && !p.busy && !m.busy && !c.busy
    val version = app.desktopSessionVersion
    fun action(block: () -> Unit): (() -> Unit)? = if (!canNavigate) null else ({
        app.desktopWorkspace.requestLeave {
            if (app.isUnlocked && app.desktopSessionVersion == version && !app.isBusy && !app.exchangeBusy && !app.editorSaveBusy && !p.busy && !m.busy && !c.busy) block()
        }
    })
    return buildList {
        if (p.visible && c.visible) {
            add(WorkspaceCrumb("source", c.activeAccount?.name?.ifBlank { null } ?: stringResource(Res.string.workspace_cloud)))
            c.path.forEach { folder -> add(WorkspaceCrumb(folder.key.identity, folder.name, action { c.navigate(folder) })) }
        } else if (p.visible && m.visible) {
            add(WorkspaceCrumb("source", m.connection?.name ?: "MDBX", if (m.unlocked) action { m.root() } else null))
            val byId = m.folders.associateBy { it.id }
            workspaceAncestorIds(m.folder?.id, byId.mapValues { it.value.parentId }).forEach { id ->
                val folder = byId.getValue(id)
                add(WorkspaceCrumb(id, folder.title, action { m.select(folder) }))
            }
            if (!m.unlocked && m.connection != null) add(WorkspaceCrumb("locked", stringResource(Res.string.workspace_locked)))
            if (m.trash) add(WorkspaceCrumb("trash", stringResource(Res.string.workspace_trash)))
        } else if (p.visible && p.page != ProviderPage.CONNECTIONS) {
            add(WorkspaceCrumb("source", p.activeName.ifBlank { p.page.name }, action {
                if (p.page == ProviderPage.WEBDAV) p.browse(WebDavPath.Root)
                else { p.clearDetail(); p.selectedGroup = null; p.trash = false }
            }))
            when (p.page) {
                ProviderPage.KEEPASS -> {
                    val groups = p.keepassWorkspace?.groups.orEmpty().associateBy { it.id }
                    workspaceAncestorIds(p.selectedGroup, groups.mapValues { it.value.parentId }).forEach { id ->
                        add(WorkspaceCrumb(id, groups.getValue(id).name, action { p.clearDetail(); p.selectedGroup = id; p.trash = false }))
                    }
                }
                ProviderPage.BITWARDEN -> p.bitwardenView?.folders?.firstOrNull { it.id == p.selectedGroup }?.let {
                    add(WorkspaceCrumb(it.id, it.name))
                }
                ProviderPage.WEBDAV -> {
                    val parts = p.directory.value.split('/').filter { it.isNotBlank() }
                    parts.forEachIndexed { i, name -> add(WorkspaceCrumb("dav-$i", name,
                        action { p.browse(WebDavPath(parts.take(i + 1).joinToString("/"))) })) }
                }
                else -> Unit
            }
            if (p.trash) add(WorkspaceCrumb("trash", stringResource(Res.string.workspace_trash)))
        } else {
            val aggregate = destination == VaultDestination.VAULT_V2
            val sourceName = if (aggregate) p.sourceTiles().firstOrNull { it.key == app.unifiedVaultSource }?.name ?: "Monica" else "Monica"
            add(WorkspaceCrumb("source", sourceName, action {
                closeLocalWorkspaceDetail(app)
                p.hide()
                if (aggregate) {
                    app.selectDestination(VaultDestination.VAULT_V2)
                    app.unifiedVaultSource = null
                    app.updateVaultV2Preferences(app.vaultV2Preferences.copy(categoryId = null, favoritesOnly = false, uncategorizedOnly = false))
                } else {
                    app.selectPasswordDatabase(null)
                    app.selectDestination(VaultDestination.PASSWORDS)
                }
            }))
            if (p.visible) add(WorkspaceCrumb("connections", stringResource(Res.string.workspace_vaults)))
            else {
                localDestinationItems(listOf(destination)).singleOrNull()?.let {
                    add(WorkspaceCrumb("page", stringResource(it.fullLabel), action {
                        closeLocalWorkspaceDetail(app)
                        app.selectPasswordFolder(null)
                        if (destination == VaultDestination.VAULT_V2) {
                            app.selectDestination(VaultDestination.VAULT_V2)
                            app.unifiedVaultSource = null
                            app.updateVaultV2Preferences(app.vaultV2Preferences.copy(categoryId = null, favoritesOnly = false, uncategorizedOnly = false))
                        }
                    }))
                }
                if (destination == VaultDestination.PASSWORDS) {
                    if (app.selectedPasswordSource != PasswordSourceFilter.ALL) add(WorkspaceCrumb("filter", when (app.selectedPasswordSource) {
                        PasswordSourceFilter.LOCAL -> stringResource(Res.string.workspace_local)
                        PasswordSourceFilter.KEEPASS -> "KeePass"
                        PasswordSourceFilter.BITWARDEN -> "Bitwarden"
                        PasswordSourceFilter.MDBX -> "MDBX"
                        else -> stringResource(Res.string.workspace_all_sources)
                    }))
                    app.selectedCategory?.let { add(WorkspaceCrumb("category", it, action { closeLocalWorkspaceDetail(app) })) }
                    app.providers.sourceTiles().firstOrNull { it.key == app.selectedPasswordSourceKey }?.let {
                        add(WorkspaceCrumb("database", it.name))
                    }
                    app.passwordFolderFilter?.let { folder ->
                        if (folder.sourceKey == "local") {
                            val segments = folder.name.split('/')
                            segments.indices.forEach { i ->
                                val path = segments.take(i + 1).joinToString("/")
                                add(WorkspaceCrumb("folder-$i", segments[i], action {
                                    closeLocalWorkspaceDetail(app)
                                    app.categoryRecords.firstOrNull { it.name == path && it.bitwardenVaultId == null && it.mdbxDatabaseId == null }?.let { category ->
                                        app.selectPasswordFolder(PasswordFolderFilter("local", category.id, category.name,
                                            app.categoryRecords.filter { it.id == category.id || it.name.startsWith(path + "/") }.mapTo(hashSetOf()) { it.id }))
                                    }
                                }))
                            }
                        } else add(WorkspaceCrumb("folder", folder.name))
                    }
                }
                if (destination == VaultDestination.VAULT_V2) {
                    app.categoryRecords.firstOrNull { it.id == app.vaultV2Preferences.categoryId }?.let {
                        add(WorkspaceCrumb("category", it.name))
                    }
                    if (app.vaultV2Preferences.favoritesOnly) add(WorkspaceCrumb("favorite", stringResource(Res.string.desktop_note_favorite)))
                    if (app.vaultV2Preferences.uncategorizedOnly) add(WorkspaceCrumb("uncategorized", stringResource(Res.string.migration_notes_filter_uncategorized)))
                }
            }
        }
    }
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
internal fun WorkspaceStatusStrip(path: List<WorkspaceCrumb>, activities: List<WorkspaceActivity>, security: WorkspaceSecuritySummary?,
    compact: Boolean, onActivity: () -> Unit, onSecurity: () -> Unit, onLock: () -> Unit, reduceAnimations: Boolean = false) {
    val primary = activities.primaryActivity()
    val securityLabel = stringResource(when {
        security == null -> Res.string.workspace_audit_checking
        security.total == 0 -> Res.string.workspace_audit_empty
        security.atRisk == 0 -> Res.string.workspace_audit_clear
        else -> Res.string.workspace_audit_count
    }, security?.atRisk ?: 0)
    val activityLabel = if (primary.id == "local" && primary.phase == WorkspacePhase.IDLE) stringResource(Res.string.workspace_ready)
        else activityTitle(primary) + " · " + activityText(primary)
    val statusDescription = stringResource(Res.string.workspace_status)
    val motion = if (reduceAnimations) Modifier else Modifier.animateContentSize(tween(180))
    Column(Modifier.fillMaxWidth().then(motion)
        .then(if (compact) Modifier.padding(horizontal = 12.dp, vertical = 8.dp) else Modifier)
        .testTag(if (compact) "workspace-status-compact" else "workspace-status-wide")) {
        if (compact) {
            Row(Modifier.fillMaxWidth().semantics { contentDescription = statusDescription },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    StatusAction("workspace-activity", activityLabel, MonicaIcons.Action.sync, true, phaseColor(primary.phase), onActivity,
                        running = activities.any { it.phase == WorkspacePhase.RUNNING })
                }
                Surface(Modifier.weight(1f), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.heightIn(min = 36.dp).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        WorkspacePath(path, true, Modifier.weight(1f))
                        StatusAction("workspace-security", securityLabel, MonicaIcons.Field.security, true,
                            if ((security?.atRisk ?: 0) > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, onSecurity)
                        StatusAction("workspace-lock", stringResource(Res.string.providers_lock), MonicaIcons.Navigation.passwords, true,
                            MaterialTheme.colorScheme.onSurfaceVariant, onLock)
                    }
                }
            }
        } else {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 10.dp)
                    .semantics { contentDescription = statusDescription }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WorkspacePath(path, false, Modifier.weight(1f))
                    VerticalDivider(Modifier.height(18.dp).padding(horizontal = 5.dp))
                    StatusAction("workspace-activity", activityLabel, MonicaIcons.Action.sync, false, phaseColor(primary.phase), onActivity,
                        running = activities.any { it.phase == WorkspacePhase.RUNNING })
                    VerticalDivider(Modifier.height(18.dp).padding(horizontal = 5.dp))
                    StatusAction("workspace-security", securityLabel, MonicaIcons.Field.security, false,
                        if ((security?.atRisk ?: 0) > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, onSecurity)
                    StatusAction("workspace-lock", stringResource(Res.string.providers_lock), MonicaIcons.Navigation.passwords, true,
                        MaterialTheme.colorScheme.onSurfaceVariant, onLock)
                }
            }
        }
    }
}

@Composable
private fun WorkspacePath(path: List<WorkspaceCrumb>, compact: Boolean, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(path.map { it.id }, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.testTag("workspace-path"), verticalAlignment = Alignment.CenterVertically) {
        path.firstOrNull()?.let { WorkspacePathItem(it, true, compact) }
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            path.drop(1).forEach { crumb ->
                Icon(MonicaIcons.Navigation.forward, null, Modifier.padding(horizontal = 4.dp).size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                WorkspacePathItem(crumb, false, compact)
            }
        }
    }
}

@Composable
private fun WorkspacePathItem(crumb: WorkspaceCrumb, source: Boolean, compact: Boolean) {
    val label = crumb.label.ifBlank { "—" }
    DesktopTooltip(label) {
        Surface(color = if (source) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            contentColor = if (source) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(if (compact) 10.dp else 8.dp)) {
            Text(label, Modifier.testTag("workspace-crumb-${crumb.id}")
                .widthIn(max = if (compact && source) 100.dp else if (compact) 150.dp else 240.dp)
                .then(if (crumb.navigate != null) Modifier.clickable(role = Role.Button, onClick = crumb.navigate) else Modifier)
                .padding(horizontal = if (compact) 10.dp else 8.dp, vertical = if (compact) 4.dp else 7.dp),
                style = MaterialTheme.typography.labelMedium, fontWeight = if (source) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StatusAction(tag: String, label: String, icon: ImageVector, compact: Boolean, color: Color, click: () -> Unit, running: Boolean = false) {
    DesktopTooltip(label) {
        Row(Modifier.testTag(tag).clickable(role = Role.Button, onClick = click).semantics { contentDescription = label }
            .heightIn(min = 36.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (running) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = color)
            else Icon(icon, null, Modifier.size(16.dp), tint = color)
            if (!compact) Text(label, Modifier.widthIn(max = 240.dp), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun activityTitle(activity: WorkspaceActivity) = stringResource(activity.title)
@Composable private fun activityText(activity: WorkspaceActivity) = stringResource(activity.phase.label)
@Composable private fun phaseColor(phase: WorkspacePhase) = when (phase) {
    WorkspacePhase.FAILED, WorkspacePhase.PENDING, WorkspacePhase.REFRESH -> MaterialTheme.colorScheme.error
    WorkspacePhase.RUNNING, WorkspacePhase.DIRTY -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
