package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.ActionStripItem

import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.components.connectedRowShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.screens.MasterPasswordInput
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.net.URI

internal data class ConnectionDialog(val mode: String, val local: SavedKeePassConnection? = null, val remotePath: WebDavPath? = null, val webDav: SavedWebDavConnection? = null,
    val remoteAccountId: String? = null)

internal fun ProviderWorkspaceState.savedKeePassDialog(key: String): ConnectionDialog? {
    connections.localKeePass.singleOrNull { "keepass:${it.id}" == key }?.let { return ConnectionDialog("local-open", local = it) }
    return remoteFiles().singleOrNull { it.key == key }?.let {
        ConnectionDialog("remote-open", remotePath = it.path, remoteAccountId = it.accountId)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProviderWorkspaceScreen(app: VaultAppState, modifier: Modifier = Modifier, inSettingsPane: Boolean = false) {
    val state = app.providers
    LoginTransferDialog(state.loginTransfer, state.busy)
    fun closeWorkspace() {
        if (inSettingsPane) {
            app.closeSettingsConnections()
            return
        }
        val fromSettings = state.settingsConnections != null
        state.hide()
        if (fromSettings && !state.visible) app.openSettingsPage(com.monicapass.kmp.ui.settings.SettingsPage.DATA.name)
    }
    if (state.cloud.visible) {
        CloudWorkspaceScreen(state.cloud, modifier, reduceAnimations = app.reduceAnimations, onLock = app::lock)
        return
    }
    if (state.mdbx.visible) {
        MdbxWorkspaceScreen(
            state.mdbx, modifier, reduceAnimations = app.reduceAnimations, app = app,
            allowWorkspaceBackShortcut = inSettingsPane,
            onClose = {
                if (state.settingsConnections == SettingsConnections.MDBX && inSettingsPane) closeWorkspace()
                else {
                    state.mdbx.hide()
                    if (state.settingsConnections == SettingsConnections.MDBX) closeWorkspace()
                }
            },
        )
        return
    }
    val workspace = LocalDesktopWorkspace.current
    var connectionDialog by remember { mutableStateOf<ConnectionDialog?>(null) }
    LaunchedEffect(state.newConnection) {
        val requested = state.newConnection ?: return@LaunchedEffect
        state.consumeNewConnection()
        if (state.canStartConnection) connectionDialog = ConnectionDialog(when (requested) {
            com.monicapass.kmp.presentation.NewConnection.KEEPASS -> "local-open"
            com.monicapass.kmp.presentation.NewConnection.BITWARDEN -> "bitwarden"
        })
    }
    LaunchedEffect(state.passwordSourceRequest) {
        state.passwordSourceRequest?.takeIf { it.kind == ProviderSearchKind.KEEPASS }?.let { tile ->
            state.consumePasswordSource()
            connectionDialog = state.savedKeePassDialog(tile.key)
        }
    }
    var editing by rememberDesktopEditorValue("provider.editor", workspace?.editorGeneration) { mutableStateOf(false) }
    var groupDialog by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }
    var attachmentRecoveryDialog by remember(state.activeKey) { mutableStateOf(false) }
    var accountSecurityKind by remember(state.activeKey) { mutableStateOf<BitwardenAccountSecurityKind?>(null) }
    var accountSecurityMenu by remember { mutableStateOf(false) }
    var historyReviewOpen by remember(state.activeKey) { mutableStateOf(false) }
    var historyIndex by remember(state.activeKey, state.keepassDetail?.entry?.id) { mutableStateOf<Int?>(null) }
    fun leave(action: () -> Unit) { workspace?.requestLeave { editing = false; action() } ?: run { editing = false; action() } }
    val title = stringResource(when (state.settingsConnections) {
        SettingsConnections.KEEPASS -> Res.string.local_keepass_database
        SettingsConnections.BITWARDEN -> Res.string.sync_backup_bitwarden_sync_title
        SettingsConnections.WEBDAV -> Res.string.webdav_backup
        else -> Res.string.providers_title
    })
    val newLabel = stringResource(Res.string.providers_new_entry)
    val searchFocus = remember { FocusRequester() }
    var searchRequest by remember { mutableIntStateOf(0) }
    val entryPage = state.page in setOf(ProviderPage.KEEPASS, ProviderPage.BITWARDEN)
    com.monicapass.kmp.ui.secondary.ProtectedSteamOnlineDialogs(app)
    val properties = if (state.page == ProviderPage.KEEPASS && !editing) rememberKeePassProperties(state) else null
    var toolSelection by remember(state.activeKey, state.page, state.keepassWorkspace?.rootGroupId) { mutableStateOf<String?>(null) }
    val toolsWorkspace = state.keepassWorkspace
    if (toolSelection != null && toolsWorkspace != null && state.page == ProviderPage.KEEPASS && !editing) {
        KeePassToolsDialog(state, toolsWorkspace, toolSelection.orEmpty(), close = { toolSelection = null }) { entry ->
            historyIndex = null
            state.selectKeePassEntry(entry.id) {
                state.trash = false
                state.query = ""
                state.selectedGroup = entry.groupId
                toolSelection = null
            }
        }
    }
    val noDialog = toolSelection == null && properties?.security != true && properties?.db != true && properties?.folder != true && state.loginInbox == null && state.loginTransfer.sheet == null && state.comparisonTarget == null && !historyReviewOpen && app.protectedSteamOnlineReview == null && !state.steamReplacementHistoryVisible && state.steamReplacementRecoveryReview == null && state.localSteamSources == null && state.nativeSteamCopy == null && !state.maintenanceVisible && state.syncReview == null && !state.searchVisible && connectionDialog == null && !groupDialog && !moveDialog && !attachmentRecoveryDialog && accountSecurityKind == null && !accountSecurityMenu
    val focused = LocalWindowInfo.current.isWindowFocused
    val resumed = LocalAppResumed.current
    LaunchedEffect(focused, resumed, state.activeKey) {
        if (isDesktopUi && focused && resumed && state.page == ProviderPage.KEEPASS) state.checkLocalKeePassRevision()
    }
    DisposableEffect(state, state.page, state.activeKey, state.visible, editing, noDialog, state.bitwardenDetailId, focused, resumed, state.busy) {
        val owner = if (resumed && focused && !state.busy && !editing && noDialog && state.visible && state.page == ProviderPage.BITWARDEN && state.bitwardenDetailId == null)
            state.beginBitwardenPageRefresh(periodic = isDesktopUi) else null
        onDispose { owner?.let(state::endBitwardenPageRefresh) }
    }
    LaunchedEffect(focused) { if (!focused && noDialog && state.bitwardenDetailId == null) { state.clearProtectedDetail(); state.cancelLogin() } }
    LaunchedEffect(focused, resumed) { if (!focused || !resumed) { state.closeSteamCopy(); state.clearMaintenance() } }
    DisposableEffect(state) { onDispose { state.closeSteamCopy(); state.cancelProtectedOperation(); state.cancelLogin() } }
    KeePassSteamCopyDialogs(state)
    com.monicapass.kmp.ui.secondary.SteamReplacementHistoryDialogs(state)
    com.monicapass.kmp.ui.secondary.SteamReplacementRecoveryDialogs(state)
    LaunchedEffect(state.attachmentRecoveryAvailable) { if (!state.attachmentRecoveryAvailable) attachmentRecoveryDialog = false }
    if (attachmentRecoveryDialog) BitwardenProtectedConfirmation(state,
        operationLabel = stringResource(Res.string.providers_recover_attachment),
        onConfirm = { password -> state.recoverBitwardenAttachment(password) },
        onDismiss = { attachmentRecoveryDialog = false; state.cancelProtectedOperation() })
    state.loginInbox?.let { LoginRequestDialog(state, it) }
    accountSecurityKind?.let { kind -> BitwardenAccountSecurityDialog(state, kind) { accountSecurityKind = null } }
    fun reload() {
        if (state.page == ProviderPage.BITWARDEN) state.syncBitwarden()
        else if (state.page == ProviderPage.WEBDAV) state.browse(state.directory)
        else if (state.cloudNative) state.reopenCloud()
        else if (state.remoteKeePass) connectionDialog = ConnectionDialog("remote-open", remotePath = state.remotePath)
        else state.localConnection?.let { connectionDialog = ConnectionDialog("local-open", local = it) }
    }
    if (!inSettingsPane || entryPage) {
        RegisterDesktopCommand(DesktopCommand.SEARCH, entryPage && !editing && noDialog) { searchRequest++ }
    }
    LaunchedEffect(searchRequest) { if (searchRequest > 0 && entryPage && !editing) searchFocus.requestFocus() }
    RegisterDesktopCommand(DesktopCommand.REFRESH, state.page != ProviderPage.CONNECTIONS && !state.busy && !state.bitwardenRefreshing && !editing && noDialog) { reload() }
    RegisterDesktopCommand(DesktopCommand.SETTINGS, !state.busy && noDialog) {
        leave {
            if (inSettingsPane) closeWorkspace()
            else { state.hide(); app.selectDestination(VaultDestination.SETTINGS) }
        }
    }
    RegisterDesktopCommand(DesktopCommand.CONNECTIONS, !state.busy && noDialog) { leave {
        if (state.settingsConnections != null) state.showSettingsConnections(SettingsConnections.ALL) else state.home()
    } }
    RegisterDesktopCommand(DesktopCommand.EDIT, entryPage && !editing && !state.busy && !state.writeFrozen && noDialog &&
        (state.keepassDetail?.entry?.let { it.writable && !it.recycled } == true || state.bitwardenDetail?.let { it.editable || it.protectedEditable } == true)) { editing = true }
    RegisterDesktopCommand(DesktopCommand.HISTORY, !editing && noDialog && !state.busy && state.keepassDetail?.entry?.historyCount?.let { it > 0 } == true) {
        state.showKeePassHistoryPage(0) { historyIndex = it }
    }
    LaunchedEffect(state.createLoginTarget) {
        val target = state.createLoginTarget ?: return@LaunchedEffect
        state.consumeCreateLogin()
        if (target == state.activeSourceKey && entryPage && noDialog && !state.busy && !state.writeFrozen) {
            leave { state.clearDetail(); editing = true }
        }
    }
    RegisterDesktopCommand(DesktopCommand.NEW_FOLDER, entryPage && !editing && !state.busy && !state.writeFrozen && noDialog) { groupDialog = true }
    RegisterDesktopCommand(DesktopCommand.NEW, !state.busy && !state.writeFrozen && entryPage && noDialog) {
        leave { state.clearDetail(); editing = true }
    }
    PlatformBackHandler(true) { if (!state.busy && noDialog) {
        if (editing) leave { state.clearDetail() }
        else if (state.keepassDetail != null || state.bitwardenDetail != null) state.clearDetail()
        else leave { if (state.page == ProviderPage.CONNECTIONS) closeWorkspace() else state.home() }
    } }

    val providerBadge = when (state.page) {
        ProviderPage.KEEPASS -> "KeePass"
        ProviderPage.BITWARDEN -> "Bitwarden"
        ProviderPage.WEBDAV -> "WebDAV"
        ProviderPage.CONNECTIONS -> null
    }
    val providerIcon = when (state.page) {
        ProviderPage.KEEPASS -> MonicaIcons.Field.key
        ProviderPage.BITWARDEN -> MonicaIcons.Navigation.authenticator
        ProviderPage.WEBDAV -> MonicaIcons.Action.sync
        ProviderPage.CONNECTIONS -> MonicaIcons.Action.folder
    }
    val headerTitle = if (state.page != ProviderPage.CONNECTIONS && state.activeName.isNotEmpty()) state.activeName else title
    val headerSubtitle = if (state.page != ProviderPage.CONNECTIONS && state.activeName.isNotEmpty()) title else null
    val webDavFlow = isDesktopUi && (state.page == ProviderPage.WEBDAV ||
        (state.page == ProviderPage.CONNECTIONS && state.settingsConnections == SettingsConnections.WEBDAV))
    var previousPage by remember { mutableStateOf(state.page) }
    val pageDirection = remember(state.page) {
        when {
            previousPage == ProviderPage.CONNECTIONS && state.page != ProviderPage.CONNECTIONS -> 1
            previousPage != ProviderPage.CONNECTIONS && state.page == ProviderPage.CONNECTIONS -> -1
            else -> 0
        }
    }
    SideEffect { previousPage = state.page }
    val webDavMotion = if (webDavFlow) {
        rememberCurrentPageMotion(
            routeKey = state.page to state.activeKey,
            enabled = !app.reduceAnimations,
            direction = pageDirection,
        )
    } else Modifier
    val colors = MaterialTheme.colorScheme
    val backLabel = stringResource(if (state.settingsConnections == null) Res.string.providers_back_local else Res.string.back)
    val onHeaderBack: () -> Unit = {
        leave {
            if (state.page == ProviderPage.WEBDAV) state.home() else closeWorkspace()
        }
    }
    val entryToolbar = isDesktopUi && entryPage
    val allowRetry = !editing && noDialog && focused && resumed
    val emptyRefreshFailure = entryToolbar && !editing && state.page == ProviderPage.BITWARDEN &&
        state.problem != null && state.syncIssue?.stage == BitwardenSyncStage.REFRESH &&
        state.bitwardenDetailId == null && state.bitwardenView?.ciphers.isNullOrEmpty()
    val reauthenticate = {
        connectionDialog = ConnectionDialog(if (state.accountSecurityRecoveryAvailable) "bitwarden-security-reauth" else "bitwarden-reauth")
    }
    val securityActions: @Composable ColumnScope.() -> Unit = {
        BitwardenAccountSecurityKind.entries.forEach { kind ->
            MonicaDropdownMenuItem(
                text = { Text(stringResource(when (kind) {
                    BitwardenAccountSecurityKind.PASSWORD -> Res.string.providers_account_password
                    BitwardenAccountSecurityKind.KDF -> Res.string.providers_account_kdf
                    BitwardenAccountSecurityKind.DELETE -> Res.string.providers_account_delete
                })) },
                destructive = kind == BitwardenAccountSecurityKind.DELETE,
                enabled = !state.busy && state.accountSecurityAvailable,
                onClick = { accountSecurityMenu = false; accountSecurityKind = kind },
            )
        }
    }
    val newEntry: () -> Unit = { leave { state.clearDetail(); editing = true } }
    val headerNavigation: @Composable () -> Unit = {
        DesktopTooltip(backLabel) {
            IconButton(onClick = onHeaderBack, enabled = !state.busy) {
                Icon(MonicaIcons.Navigation.back, backLabel)
            }
        }
    }
    val lockAction: @Composable () -> Unit = {
        DesktopTooltip(stringResource(Res.string.providers_lock)) {
            IconButton(onClick = app::lock) {
                Icon(MonicaIcons.Navigation.passwords, stringResource(Res.string.providers_lock), modifier = Modifier.size(20.dp))
            }
        }
    }
    val headerActions: @Composable RowScope.() -> Unit = {
        if (state.maintenanceAvailable) {
            DesktopTooltip(stringResource(Res.string.kmp_maintenance_title)) {
                IconButton(
                    onClick = { leave { state.openMaintenance() } },
                    enabled = !state.busy && noDialog,
                    modifier = Modifier.testTag("maintenance-open"),
                ) { Icon(MonicaIcons.Action.history, stringResource(Res.string.kmp_maintenance_title), modifier = Modifier.size(20.dp)) }
            }
        }
        DesktopTooltip(stringResource(Res.string.providers_search_all)) {
            IconButton(
                onClick = { leave { state.searchConnectedVaults() } },
                enabled = !state.busy && noDialog,
                modifier = Modifier.testTag("provider-search-open"),
            ) { Icon(MonicaIcons.Action.search, stringResource(Res.string.providers_search_all), modifier = Modifier.size(20.dp)) }
        }
        if (state.page != ProviderPage.CONNECTIONS) {
            DesktopTooltip(title) {
                IconButton(onClick = { leave { state.home() } }, enabled = !state.busy) {
                    Icon(MonicaIcons.Action.folder, title, modifier = Modifier.size(20.dp))
                }
            }
        }
        lockAction()
    }

    Scaffold(
        modifier = modifier.testTag("provider-workspace"),
        containerColor = colors.surface,
        topBar = {
            if (entryToolbar) {
                DesktopPageToolbar(
                    leading = { compact, _ ->
                        headerNavigation()
                        if (!compact) Column {
                            Text(headerTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (headerSubtitle != null) Text(headerSubtitle, style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    search = { wide ->
                        DesktopToolbarSearch(state.query, { state.query = it }, stringResource(Res.string.providers_search), wide,
                            focusRequester = searchFocus, enabled = !state.busy && !editing, searchTag = "provider-search", registerShortcut = false)
                    },
                    actions = { _, wide ->
                        DesktopEntryCreateControl(
                            wide = wide, enabled = !state.busy && !state.writeFrozen && !editing,
                            reduceAnimations = app.reduceAnimations, onCreateEntry = newEntry,
                            onCreateFolder = { groupDialog = true }, tagPrefix = "provider", entryTag = "provider-new",
                        )
                        if (wide) lockAction()
                        var expanded by remember(state.activeKey, editing) { mutableStateOf(false) }
                        val dismiss = { expanded = false }
                        Box {
                            DesktopTooltip(stringResource(Res.string.more_options)) {
                                IconButton({ expanded = true }, Modifier.testTag(if (state.page == ProviderPage.KEEPASS) "keepass-more" else "bitwarden-more")) {
                                    Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options))
                                }
                            }
                            MonicaDropdownMenu(expanded, dismiss) {
                                if (!editing) {
                                    if (state.page == ProviderPage.KEEPASS) {
                                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.sync_backup_keepass_tools)) },
                                            leadingIcon = { Icon(MonicaIcons.Action.grid, null) }, enabled = !state.busy,
                                            modifier = Modifier.testTag("kp-tools"), onClick = { dismiss(); toolSelection = "" })
                                        KeePassFileActions(state, dismiss, { connectionDialog = it })
                                        MonicaDropdownMenuItem(text = { Text(if (state.keepassWorkspace?.security != null)
                                            stringResource(Res.string.db_compare_title) + " · " + stringResource(Res.string.kp_sync)
                                            else stringResource(Res.string.db_compare_title)) },
                                            leadingIcon = { Icon(MonicaIcons.Action.sync, null) }, enabled = !state.busy && !state.writeFrozen,
                                            modifier = Modifier.testTag("keepass-compare"), onClick = { dismiss(); state.chooseKeePassComparison() })
                                        if (properties != null) {
                                            if (state.keepassWorkspace?.security != null) MonicaDropdownMenuItem(
                                                text = { Text(stringResource(Res.string.local_keepass_security_options)) },
                                                leadingIcon = { Icon(MonicaIcons.Field.security, null) }, enabled = !state.busy,
                                                modifier = Modifier.testTag("kp-security"), onClick = { dismiss(); properties.security = true })
                                            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.keepass_native_group_properties)) },
                                                leadingIcon = { Icon(MonicaIcons.Action.folder, null) }, enabled = !state.busy,
                                                onClick = { dismiss(); properties.folder = true })
                                            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.keepass_native_metadata)) },
                                                leadingIcon = { Icon(MonicaIcons.Navigation.settings, null) }, enabled = !state.busy,
                                                onClick = { dismiss(); properties.db = true })
                                        }
                                    } else {
                                        BitwardenDesktopActions(state, dismiss, reauthenticate, { accountSecurityMenu = true })
                                    }
                                    HorizontalDivider()
                                }
                                if (state.maintenanceAvailable) MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.kmp_maintenance_title)) },
                                    leadingIcon = { Icon(MonicaIcons.Action.history, null) }, enabled = !state.busy && noDialog,
                                    modifier = Modifier.testTag("maintenance-open"), onClick = { dismiss(); leave { state.openMaintenance() } })
                                MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_search_all)) },
                                    leadingIcon = { Icon(MonicaIcons.Action.search, null) }, enabled = !state.busy && noDialog,
                                    modifier = Modifier.testTag("provider-search-open"), onClick = { dismiss(); leave { state.searchConnectedVaults() } })
                                MonicaDropdownMenuItem(text = { Text(title) }, leadingIcon = { Icon(MonicaIcons.Action.folder, null) },
                                    enabled = !state.busy, onClick = { dismiss(); leave { state.home() } })
                                if (!wide) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_lock)) },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.passwords, null) }, onClick = { dismiss(); app.lock() })
                            }
                            MonicaDropdownMenu(accountSecurityMenu, { accountSecurityMenu = false }, content = securityActions)
                        }
                    },
                )
            } else if (webDavFlow) {
                val hostLabel = if (state.page == ProviderPage.WEBDAV) formatWebDavHost(state.activeWebDavAccount?.endpoint) else null
                val webDavSubtitle = listOfNotNull(headerSubtitle, hostLabel).joinToString(" · ").ifBlank { null }
                NativeWorkspaceHeaderBar(
                    title = headerTitle,
                    subtitle = webDavSubtitle,
                    navigationIcon = headerNavigation,
                    actions = headerActions,
                )
            } else {
                NativeWorkspaceHeaderBar(
                    title = headerTitle,
                    subtitle = headerSubtitle,
                    badge = providerBadge,
                    icon = providerIcon,
                    navigationIcon = headerNavigation,
                    actions = headerActions,
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!entryToolbar && (state.busy || state.bitwardenRefreshing)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().testTag("provider-progress"))
            }
            if (!isDesktopUi && state.page == ProviderPage.BITWARDEN && !editing) {
                NativeWorkspaceTools("") {
                    NativeToolChip(stringResource(Res.string.migration_title), onClick = state::openLoginTransfer,
                        icon = MonicaIcons.Action.exportFile, enabled = !state.busy && !state.writeFrozen && !state.trash && !state.bitwardenRefreshing,
                        modifier = Modifier.testTag("bitwarden-transfer"))
                    BitwardenOutboxPanel(state, state.requestedQueue == state.activeKey, state::consumeQueueRequest)
                    NativeToolChip(
                        label = stringResource(if (state.accountSecurityRecoveryAvailable) Res.string.providers_account_recover else Res.string.providers_bitwarden_reauthenticate),
                        onClick = reauthenticate,
                        icon = MonicaIcons.Field.security,
                        enabled = !state.busy && state.bitwardenView?.account?.serverDeleted != true,
                        modifier = Modifier.testTag("provider-reauthenticate"),
                    )
                    Box {
                        NativeToolChip(
                            label = stringResource(Res.string.providers_account_security),
                            onClick = { accountSecurityMenu = true },
                            icon = MonicaIcons.Action.expandMore,
                            enabled = !state.busy && state.accountSecurityAvailable,
                            modifier = Modifier.testTag("provider-account-security"),
                        )
                        MonicaDropdownMenu(accountSecurityMenu, { accountSecurityMenu = false }) {
                            securityActions()
                        }
                    }
                    if (state.accountSecurityExportAvailable) {
                        NativeToolChip(
                            label = stringResource(Res.string.providers_account_export),
                            onClick = state::exportBitwardenAccountRecovery,
                            icon = MonicaIcons.Action.exportFile,
                            enabled = !state.busy,
                            modifier = Modifier.testTag("provider-account-export"),
                        )
                    }
                }
            }
            if (state.page == ProviderPage.KEEPASS && !editing) {
                if (isDesktopUi) {
                    KeePassComparisonAction(state, showTrigger = false)
                    if (properties != null) KeePassWorkspaceProperties(state, properties)
                } else NativeWorkspaceTools(stringResource(Res.string.workspace_database_tools)) {
                    NativeToolChip(stringResource(Res.string.sync_backup_keepass_tools), onClick = { toolSelection = "" },
                        icon = MonicaIcons.Action.grid, enabled = !state.busy)
                    KeePassComparisonAction(state)
                    if (properties != null) KeePassWorkspaceProperties(state, properties)
                    Box {
                        var more by remember(state.activeKey) { mutableStateOf(false) }
                        NativeToolChip(stringResource(Res.string.more_options), onClick = { more = true },
                            icon = MonicaIcons.Action.expandMore, modifier = Modifier.testTag("keepass-more"))
                        MonicaDropdownMenu(more, { more = false }) {
                            KeePassFileActions(state, { more = false }, { connectionDialog = it })
                        }
                    }
                }
            }
            if (!isDesktopUi && state.bitwardenRefreshing) {
                NativeStatusBanner(
                    text = stringResource(Res.string.providers_bitwarden_refreshing),
                    tone = NativeBannerTone.INFO,
                    icon = MonicaIcons.Action.sync,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("provider-sync-status"),
                )
            }
            if (!isDesktopUi && state.page == ProviderPage.BITWARDEN && !editing && !state.accountSecurityAvailable && !state.writeFrozen) {
                NativeStatusBanner(
                    text = stringResource(Res.string.providers_account_unsupported),
                    tone = NativeBannerTone.INFO,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (!emptyRefreshFailure) ProviderIssueBanner(state, allowRetry)
            if (state.page == ProviderPage.WEBDAV && state.remoteRestoreBlocked && !state.writeFrozen) {
                NativeStatusBanner(
                    text = stringResource(Res.string.transfer_restore_pending),
                    tone = NativeBannerTone.WARNING,
                    icon = MonicaIcons.Field.security,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            if (state.writeFrozen) {
                NativeStatusBanner(
                    text = stringResource(if (state.bitwardenView?.account?.serverDeleted == true) Res.string.providers_account_deleted_local
                        else if (state.accountSecurityRecord != null) Res.string.providers_account_paused else Res.string.providers_error_uncertain),
                    tone = NativeBannerTone.WARNING,
                    icon = MonicaIcons.Field.security,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (state.activeKey in state.connections.pendingWebDavWrites) {
                                FilledTonalButton(onClick = state::acknowledgeReviewedWrites, enabled = !state.busy, shapes = ButtonDefaults.shapes()) {
                                    Text(stringResource(Res.string.providers_reviewed))
                                }
                            }
                            if (state.attachmentRecoveryAvailable) {
                                FilledTonalButton(
                                    onClick = {
                                        if (state.attachmentRecoveryRequiresPassword) {
                                            state.connections.pendingBitwardenAttachments[state.activeKey]?.let { state.selectBitwarden(it.cipherId) }
                                            attachmentRecoveryDialog = true
                                        } else state.recoverBitwardenAttachment()
                                    },
                                    enabled = !state.busy,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.testTag("provider-recover-attachment"),
                                ) { Text(stringResource(Res.string.providers_recover_attachment)) }
                            }
                        }
                    },
                )
            }
            if (!entryToolbar && state.message) {
                NativeStatusBanner(
                    text = stringResource(Res.string.providers_completed),
                    tone = NativeBannerTone.POSITIVE,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (!editing) com.monicapass.kmp.ui.secondary.SteamReplacementHistoryEntries(state, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), activeOnly = true)
            if (!editing) com.monicapass.kmp.ui.secondary.SteamReplacementRecoveryEntries(state, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), activeOnly = true)
            if (state.page == ProviderPage.KEEPASS && !editing && state.editableKeePassCopyAvailable) {
                NativeStatusBanner(
                    text = stringResource(Res.string.providers_saf_read_only),
                    tone = NativeBannerTone.WARNING,
                    icon = MonicaIcons.Field.security,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            when (state.page) {
                ProviderPage.CONNECTIONS -> key(state.page, state.settingsConnections) {
                    ConnectionsPane(state, { connectionDialog = it }, Modifier.weight(1f).then(webDavMotion))
                }
                ProviderPage.WEBDAV -> key(state.page, state.activeKey) {
                    WebDavPane(
                        state = state,
                        onOpen = { connectionDialog = ConnectionDialog("remote-open", remotePath = it) },
                        onCreate = { connectionDialog = ConnectionDialog("remote-create", remotePath = state.directory) },
                        modifier = Modifier.weight(1f).then(webDavMotion),
                    )
                }
                ProviderPage.KEEPASS, ProviderPage.BITWARDEN -> {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val viewportWidth = maxWidth
                        val wide = viewportWidth >= 900.dp
                        var requestedWidth by remember(state.activeKey) { mutableStateOf<Float?>(null) }
                        val initialWidth = (viewportWidth * 0.35f).coerceIn(320.dp, 460.dp)
                        val splitWidth = desktopSplitWidth(requestedWidth?.dp ?: initialWidth, viewportWidth)
                        Row(Modifier.fillMaxSize()) {
                            if (wide || !editing) {
                                Surface(
                                    color = if (wide) colors.surfaceContainerLowest else colors.surface,
                                    modifier = (if (wide) Modifier.width(splitWidth) else Modifier.weight(1f)).fillMaxHeight(),
                                ) {
                                    Column(Modifier.fillMaxSize()) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            if (!entryToolbar) NativeSearchField(
                                                value = state.query,
                                                onValueChange = { state.query = it },
                                                placeholder = stringResource(Res.string.providers_search),
                                                enabled = !state.busy,
                                                tag = "provider-search",
                                                modifier = Modifier.focusRequester(searchFocus),
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                if (!entryToolbar) FilledTonalButton(
                                                    onClick = newEntry,
                                                    enabled = !state.busy && !state.writeFrozen,
                                                    shapes = ButtonDefaults.shapes(),
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                                    modifier = Modifier.testTag("provider-new"),
                                                ) {
                                                    Icon(MonicaIcons.Action.add, null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(newLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                ScopePicker(state, Modifier.weight(1f), enabled = !entryToolbar || !editing)
                                                if (entryToolbar && state.page == ProviderPage.BITWARDEN && !editing) {
                                                    BitwardenOutboxPanel(state, state.requestedQueue == state.activeKey, state::consumeQueueRequest)
                                                }
                                                DesktopTooltip(stringResource(Res.string.providers_reload) + " · F5") {
                                                    IconButton(
                                                        onClick = { reload() },
                                                        enabled = !state.busy && !editing && !state.bitwardenRefreshing,
                                                        modifier = Modifier.testTag("provider-reload"),
                                                    ) {
                                                        if (entryToolbar && (state.busy || state.bitwardenRefreshing)) {
                                                            CircularProgressIndicator(Modifier.size(20.dp).testTag("provider-progress"), strokeWidth = 2.dp)
                                                        } else Icon(MonicaIcons.Action.sync, stringResource(Res.string.providers_reload), modifier = Modifier.size(20.dp))
                                                    }
                                                }
                                            }
                                        }
                                        if (!wide && emptyRefreshFailure) ProviderIssueBanner(state, allowRetry)
                                        ProviderEntryList(
                                            state = state,
                                            onOrganize = { id -> leave { toolSelection = id } },
                                            onEdit = { id ->
                                                leave {
                                                    if (state.page == ProviderPage.KEEPASS) state.selectKeePassEntry(id, onSelected = { editing = true })
                                                    else { state.selectBitwarden(id); editing = true }
                                                }
                                            },
                                            onSelect = { id ->
                                                leave {
                                                    historyIndex = null
                                                    if (state.page == ProviderPage.KEEPASS) state.selectKeePassEntry(id) else state.selectBitwarden(id)
                                                }
                                            },
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                        )
                                        if (!entryToolbar) Surface(color = colors.surfaceContainerLow) {
                                            Column(Modifier.fillMaxWidth()) {
                                                HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.22f))
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    TextButton(
                                                        onClick = { groupDialog = true },
                                                        enabled = !state.busy && !state.writeFrozen,
                                                    ) {
                                                        Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(stringResource(Res.string.providers_new_folder))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (wide) {
                                DesktopSplitHandle(splitWidth, viewportWidth, { requestedWidth = it.value })
                            }
                            if (wide || editing) {
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    if (editing) {
                                        NativeEntryEditor(app, onCancel = { leave { editing = false } }, onSaved = { editing = false })
                                    } else if (emptyRefreshFailure) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Box(Modifier.widthIn(max = 520.dp)) { ProviderIssueBanner(state, allowRetry) }
                                        }
                                    } else {
                                        ProviderEntryDetail(
                                            state = state,
                                            historyIndex = historyIndex,
                                            onEdit = { editing = true },
                                            onMove = { moveDialog = true },
                                            onHistoryReview = { historyReviewOpen = it },
                                            onHistorySaved = { historyIndex = null },
                                            onHistory = { index -> state.keepassDetail?.entry?.id?.let { state.selectKeePassEntry(it, index) { historyIndex = index } } },
                                            onSteam = if (app.steamOnlineAvailable) ({ app.openNativeSteamSource(state.nativeSteamSource()) }) else null,
                                            onProtectedSteam = if (app.steamOnlineAvailable) app::beginProtectedSteamOnline else null,
                                        )
                                    }
                                }
                            }
                            if (!wide && !editing && (state.keepassDetail != null || state.bitwardenDetail != null)) {
                                // Compact detail replaces the list inside an independently dismissible dialog.
                                AlertDialog(
                                    onDismissRequest = { state.clearDetail() },
                                    shape = DesktopExpressive.dialog,
                                    confirmButton = { TextButton(onClick = { state.clearDetail() }) { Text(stringResource(Res.string.providers_close)) } },
                                    text = {
                                        Column(Modifier.heightIn(max = 540.dp)) {
                                            ProviderEntryDetail(
                                                state = state,
                                                historyIndex = historyIndex,
                                                onEdit = { editing = true },
                                                onMove = { moveDialog = true },
                                                onHistoryReview = { historyReviewOpen = it },
                                                onHistorySaved = { historyIndex = null },
                                                onHistory = { index -> state.keepassDetail?.entry?.id?.let { state.selectKeePassEntry(it, index) { historyIndex = index } } },
                                                onSteam = if (app.steamOnlineAvailable) ({ app.openNativeSteamSource(state.nativeSteamSource()) }) else null,
                                                onProtectedSteam = if (app.steamOnlineAvailable) app::beginProtectedSteamOnline else null,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    VaultMaintenanceDialogs(state)
    if (state.searchVisible && !state.quickSearchVisible) ConnectedVaultSearch(app, onSource = { source ->
        state.clearSearch()
        when (source.kind) {
            ProviderSearchKind.KEEPASS -> connectionDialog = state.savedKeePassDialog(source.sourceId)
            ProviderSearchKind.BITWARDEN -> state.connections.bitwarden.firstOrNull { it.account.providerIdentity() == source.sourceId }
                ?.let(state::openBitwarden)
            ProviderSearchKind.MDBX -> state.mdbx.show()
            ProviderSearchKind.LOCAL -> Unit
        }
    })
    connectionDialog?.let { dialog -> ConnectionEditor(state, dialog, onDismiss = { if (!state.busy || dialog.mode.endsWith("reauth")) { state.cancelLogin(); connectionDialog = null } }) }
    if (groupDialog) NameDialog(Res.string.providers_new_folder, state.busy, { groupDialog = false }) { name ->
        if (state.page == ProviderPage.KEEPASS) state.mutateKeePass({ it.createGroup(state.selectedGroup ?: state.keepassWorkspace!!.rootGroupId, name) }, onSaved = { groupDialog = false })
        else state.mutateBitwarden({ service, account -> service.saveFolder(account, name) }, { groupDialog = false })
    }
    if (moveDialog) ProviderMoveEntryDialog(state) { moveDialog = false }
}


@Composable
internal fun ProviderMoveEntryDialog(state: ProviderWorkspaceState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.providers_move)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.providers_cancel)) } },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.page == ProviderPage.KEEPASS) state.keepassWorkspace?.groups?.filter { !it.recycled }?.forEach { group ->
                    NativeSelectableRow(
                        title = group.name,
                        subtitle = "",
                        icon = MonicaIcons.Action.folder,
                        selected = state.keepassDetail?.entry?.groupId == group.id,
                        enabled = !state.busy,
                        onClick = { state.keepassDetail?.entry?.id?.let { id -> state.mutateKeePass({ it.moveEntry(id, group.id) }, onSaved = onDismiss) } },
                    )
                } else state.bitwardenView?.folders?.forEach { folder ->
                    NativeSelectableRow(
                        title = folder.name,
                        subtitle = "",
                        icon = MonicaIcons.Action.folder,
                        selected = state.bitwardenDetail?.folderId == folder.id,
                        enabled = !state.busy,
                        onClick = { state.bitwardenDetail?.let { detail -> state.mutateBitwarden({ service, account -> service.saveCipher(account, detail.draft().copy(folderId = folder.id), detail.revisionDate) }, onDismiss) } },
                    )
                }
            }
        },
    )
}

@Composable
private fun KeePassFileActions(state: ProviderWorkspaceState, dismiss: () -> Unit, connect: (ConnectionDialog) -> Unit) {
    if (state.localConnection != null) {
        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_title)) },
            leadingIcon = { Icon(MonicaIcons.Action.importFile, null) },
            enabled = !state.busy && !state.writeFrozen && !state.trash,
            onClick = { dismiss(); state.openLoginTransfer() }, modifier = Modifier.testTag("keepass-transfer"))
        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_export_keepass)) },
            leadingIcon = { Icon(MonicaIcons.Action.exportFile, null) },
            enabled = !state.busy, onClick = { dismiss(); state.exportLocalKeePass() })
        if (state.editableKeePassCopyAvailable) {
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_copy_keepass)) },
                leadingIcon = { Icon(MonicaIcons.Action.copy, null) },
                enabled = !state.busy, onClick = {
                    dismiss()
                    connect(ConnectionDialog("local-copy", local = state.localConnection))
                })
        }
    }
    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.keepass_pc_copy_steam_in)) },
        leadingIcon = { Icon(MonicaIcons.Action.importFile, null) },
        onClick = { dismiss(); state.chooseLocalSteam() },
        enabled = !state.busy && !state.writeFrozen && !state.trash && state.keepassWorkspace?.writable == true,
        modifier = Modifier.testTag("keepass-copy-steam-in"))
}

@Composable
private fun LoginRequestDialog(state: ProviderWorkspaceState, inbox: BitwardenLoginInbox) {
    var selected by remember(inbox) { mutableStateOf<BitwardenLoginRequest?>(null) }
    var password by remember(selected) { mutableStateOf("") }
    var now by remember { mutableLongStateOf(kotlin.time.Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(inbox) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        }
    }
    AlertDialog(onDismissRequest = state::closeLoginInbox, shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.bw_login_requests_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text(inbox.account.email) }
                if (inbox.requests.isEmpty()) item { Text(stringResource(Res.string.bw_login_requests_empty_title)) }
                items(inbox.requests, key = { it.id }) { request ->
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(listOf(request.device, request.ip).filter(String::isNotBlank).joinToString(" · "))
                            Text(request.phrase, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            if (now >= request.expiresAt) Text(stringResource(Res.string.bw_login_requests_expired))
                            else {
                                Text(stringResource(Res.string.bw_login_requests_phrase_hint))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(selected == request, { selected = if (it) request else null })
                                    Text(stringResource(Res.string.bw_login_requests_match_label))
                                }
                                if (selected == request) OutlinedTextField(password, { password = it }, singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    label = { Text(stringResource(Res.string.providers_bitwarden_master_password)) })
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { state.answerLogin(request, false, "") }) {
                                        Text(stringResource(Res.string.bw_login_requests_deny))
                                    }
                                    Button(enabled = selected == request && password.isNotBlank(),
                                        onClick = { state.answerLogin(request, true, password) }) {
                                        Text(stringResource(Res.string.bw_login_requests_approve))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = state::reviewLogins) { Text(stringResource(Res.string.refresh)) } },
        confirmButton = { TextButton(onClick = state::closeLoginInbox) { Text(stringResource(Res.string.close)) } })
}

@Composable
private fun BitwardenDesktopActions(state: ProviderWorkspaceState, dismiss: () -> Unit, reauthenticate: () -> Unit, security: () -> Unit) {
    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_title)) },
        leadingIcon = { Icon(MonicaIcons.Action.exportFile, null) },
        enabled = !state.busy && !state.writeFrozen && !state.trash && !state.bitwardenRefreshing,
        modifier = Modifier.testTag("bitwarden-transfer"), onClick = { dismiss(); state.openLoginTransfer() })
    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.bw_login_requests_title)) },
        leadingIcon = { Icon(MonicaIcons.Field.security, null) },
        enabled = !state.busy && !state.writeFrozen && state.bitwardenView?.account?.requiresReauthentication == false,
        modifier = Modifier.testTag("bitwarden-login-requests"), onClick = { dismiss(); state.reviewLogins() })
    MonicaDropdownMenuItem(text = { Text(stringResource(if (state.accountSecurityRecoveryAvailable) Res.string.providers_account_recover else Res.string.providers_bitwarden_reauthenticate)) },
        leadingIcon = { Icon(MonicaIcons.Field.security, null) }, enabled = !state.busy && state.bitwardenView?.account?.serverDeleted != true,
        modifier = Modifier.testTag("provider-reauthenticate"), onClick = { dismiss(); reauthenticate() })
    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_account_security)) },
        leadingIcon = { Icon(MonicaIcons.Navigation.settings, null) }, trailingIcon = { Icon(MonicaIcons.Action.expandMore, null) },
        enabled = !state.busy && state.accountSecurityAvailable, modifier = Modifier.testTag("provider-account-security"),
        onClick = { dismiss(); security() })
    if (!state.accountSecurityAvailable && !state.writeFrozen) {
        Text(stringResource(Res.string.providers_account_unsupported), Modifier.widthIn(max = 320.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (state.accountSecurityExportAvailable) MonicaDropdownMenuItem(
        text = { Text(stringResource(Res.string.providers_account_export)) }, leadingIcon = { Icon(MonicaIcons.Action.exportFile, null) },
        enabled = !state.busy, modifier = Modifier.testTag("provider-account-export"), onClick = { dismiss(); state.exportBitwardenAccountRecovery() })
}

@Composable
internal fun ProviderIssueBanner(state: ProviderWorkspaceState, allowRetry: Boolean) {
    val error = state.problem ?: return
    val issue = state.syncIssue.takeIf { state.page == ProviderPage.BITWARDEN }
    val reason = when (error) {
        ProviderProblem.KDBX_RESOURCE_LIMIT -> Res.string.providers_error_kdbx_limit
        ProviderProblem.KDBX_INVALID_FORMAT -> Res.string.providers_error_kdbx_format
        ProviderProblem.AUTHENTICATION -> if (issue != null) Res.string.providers_bitwarden_reauthenticate else Res.string.providers_error_auth
        ProviderProblem.CONFLICT -> Res.string.providers_error_conflict
        ProviderProblem.UNCERTAIN -> if (state.page == ProviderPage.KEEPASS && state.comparisonTarget == null && state.syncUncertain) Res.string.kp_sync_uncertain else Res.string.providers_error_uncertain
        ProviderProblem.READ_ONLY -> Res.string.providers_read_only
        ProviderProblem.CERTIFICATE -> Res.string.providers_error_certificate
        ProviderProblem.UNSUPPORTED -> Res.string.providers_error_unsupported
        ProviderProblem.LOCAL_SAVE -> Res.string.providers_error_cache
        ProviderProblem.BACKUP -> Res.string.webdav_create_backup_failed
        ProviderProblem.FAILED -> when (issue?.cause) {
            BitwardenVaultError.NETWORK -> Res.string.cloud_network
            BitwardenVaultError.INVALID_RESPONSE -> Res.string.db_invalid_response
            else -> Res.string.providers_error_failed
        }
    }
    val text = when (issue?.stage) {
        BitwardenSyncStage.UPLOAD -> stringResource(Res.string.db_upload_issue, stringResource(reason))
        BitwardenSyncStage.REFRESH -> stringResource(Res.string.db_refresh_issue, stringResource(reason))
        else -> stringResource(reason)
    }
    NativeStatusBanner(
        text = text, tone = NativeBannerTone.ERROR, icon = MonicaIcons.Field.security,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("provider-error"),
        trailing = if (allowRetry && issue?.retryable == true && error == ProviderProblem.FAILED && state.bitwardenDetailId == null) ({
            TextButton(onClick = state::retryBitwardenRefresh, enabled = !state.bitwardenRefreshing && !state.busy,
                modifier = Modifier.testTag("provider-sync-retry")) { Text(stringResource(Res.string.db_retry_refresh)) }
        }) else null,
    )
}

@Composable
private fun ConnectedVaultSearch(app: VaultAppState, onSource: (ProviderSearchSource) -> Unit) {
    val state = app.providers
    var text by remember { mutableStateOf("") }
    var source by remember { mutableStateOf<Pair<ProviderSearchKind, String>?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val localName = stringResource(Res.string.providers_search_local)
    val sources = (state.searchResults.map { Triple(it.kind, it.sourceId, it.sourceName.ifBlank { localName }) } +
        state.searchSources.map { Triple(it.kind, it.sourceId, it.name) }).distinctBy { it.first to it.second }
    val results = state.searchResults.filter { result ->
        (source == null || source == result.kind to result.sourceId) &&
            (text.isBlank() || (result.keywords + listOf(result.title, result.username, result.website, result.sourceName)).any { it.contains(text.trim(), true) })
    }
    AlertDialog(
        onDismissRequest = state::clearSearch,
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.providers_search_all)) },
        confirmButton = { TextButton(onClick = state::clearSearch) { Text(stringResource(Res.string.providers_close)) } },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    text, { text = it.take(256) }, singleLine = true,
                    label = { Text(stringResource(Res.string.search)) },
                    leadingIcon = { Icon(MonicaIcons.Action.search, null) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("provider-search-all"),
                )
                Box {
                    NativeToolChip(
                        label = sources.firstOrNull { it.first to it.second == source }?.third ?: stringResource(Res.string.providers_all),
                        onClick = { expanded = true },
                        icon = MonicaIcons.Action.expandMore,
                        modifier = Modifier.testTag("provider-search-source"),
                    )
                    MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.CHOICE) {
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_all)) }, selected = source == null,
                            onClick = { source = null; expanded = false })
                        sources.forEach { value ->
                            MonicaDropdownMenuItem(text = { Text(value.third) }, selected = source == value.first to value.second,
                                onClick = { source = value.first to value.second; expanded = false })
                        }
                    }
                }
                if (state.searchBusy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("provider-search-progress"))
                if (state.searchComplete && results.isEmpty()) Text(stringResource(Res.string.providers_search_empty), modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(results, key = { it.identity }) { result ->
                        ProviderRow(
                            title = result.title,
                            detail = listOf(result.sourceName.ifBlank { localName }, result.searchMetadata(), result.username, result.website).filter(String::isNotBlank).joinToString(" · "),
                            icon = result.mdbxType?.let(::mdbxTypeIcon) ?: MonicaIcons.Navigation.passwords,
                            onOpen = { state.openSearchResult(result, { app.openLocalSearchResult(result) }, {}) },
                        )
                    }
                    items(state.searchSources.filter { source == null || source == it.kind to it.sourceId }, key = { "issue:${it.kind}:${it.sourceId}" }) { issue ->
                        ProviderRow(
                            title = issue.name,
                            detail = stringResource(when (issue.issue) {
                                ProviderSearchIssue.LOCKED -> Res.string.providers_search_locked
                                ProviderSearchIssue.UNAVAILABLE -> Res.string.providers_search_unavailable
                                ProviderSearchIssue.REAUTHENTICATE -> Res.string.providers_search_reauthenticate
                                ProviderSearchIssue.PROTECTED -> Res.string.providers_search_protected
                            }),
                            icon = MonicaIcons.Field.security,
                            onOpen = { onSource(issue) },
                        )
                    }
                }
            }
        },
    )
}

private class SavedSourceRow(
    val key: String,
    val title: String,
    val detail: String,
    val icon: ImageVector,
    val actions: List<DesktopMenuAction> = emptyList(),
    val open: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ConnectionsPane(state: ProviderWorkspaceState, open: (ConnectionDialog) -> Unit, modifier: Modifier) {
    val section = state.settingsConnections
    if (isDesktopUi && section == SettingsConnections.WEBDAV) {
        WebDavConnectionsDesktopPane(state = state, open = open, modifier = modifier)
        return
    }
    val all = section == null || section == SettingsConnections.ALL
    val keepass = all || section == SettingsConnections.KEEPASS
    val bitwarden = all || section == SettingsConnections.BITWARDEN
    val webDav = all || section == SettingsConnections.WEBDAV
    val connections = state.connections
    var draftAccount by remember { mutableStateOf<String?>(null) }
    draftAccount?.let { id ->
        connections.bitwarden.singleOrNull { it.account.providerIdentity() == id }?.let { saved ->
            BitwardenClosedLoginDialog(state, saved) { draftAccount = null }
        }
    }
    var selected by remember(section) { mutableStateOf<String?>(null) }
    var forgetting by remember(section) { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val tiles = state.sourceTiles().associateBy { it.key }
    val rows = mutableListOf<SavedSourceRow>()
    if (keepass) for (value in connections.localKeePass) {
        val key = "keepass:${value.id}"
        val tile = tiles[key]?.takeIf { it.open }
        rows += SavedSourceRow(key, value.name, value.location, MonicaIcons.Field.key) {
            if (tile != null) state.openSourceTile(tile) else open(ConnectionDialog("local-open", local = value))
        }
    }
    if (all && state.mdbx.available) for (value in connections.localMdbx) {
        val key = "mdbx:${value.location}"
        rows += SavedSourceRow(key, value.name, value.location, MonicaIcons.Action.archive) {
            tiles[key]?.let { state.openSourceTile(it) }
        }
    }
    if (bitwarden) for (value in connections.bitwarden) {
        val account = value.account
        val id = account.providerIdentity()
        val key = "bitwarden:$id"
        val count = connections.bitwardenOutbox.count { it.accountIdentity == id }
        val status = listOfNotNull(
            account.vaultUrl,
            if (account.requiresReauthentication) stringResource(Res.string.providers_bitwarden_reauthenticate) else null,
            if (account.requiresReconciliation || account.serverDeleted || account.securityOperationId != null || key in connections.pendingWrites)
                stringResource(Res.string.workspace_pending) else null,
            if (count > 0) stringResource(Res.string.bw_outbox_count, count) else null,
            if (value.snapshot.syncedAtEpochMillis > 0) stringResource(Res.string.kmp_send_last_sync,
                com.monicapass.kmp.ui.secondary.formatEpochDate(value.snapshot.syncedAtEpochMillis)) else null,
        ).joinToString(" · ")
        val actions = if (state.bitwardenQueueAvailable) listOf(DesktopMenuAction(
            stringResource(Res.string.bw_outbox_count, count), enabled = !state.busy,
        ) { state.showBitwardenQueue(value) }, DesktopMenuAction(
            stringResource(Res.string.bw_outbox_login), enabled = !state.busy && !account.serverDeleted &&
                !account.requiresReconciliation && account.securityOperationId == null && key !in connections.pendingWrites,
        ) { draftAccount = id }) else emptyList()
        rows += SavedSourceRow(key, account.email, status, MonicaIcons.Navigation.authenticator, actions) { state.openBitwarden(value) }
    }
    if (keepass) for (value in connections.webDav) {
        val key = "webdav:${value.id}"
        for (file in connections.remoteKeePassFiles[key].orEmpty().distinct()) {
            val path = runCatching { WebDavPath(file) }.getOrNull() ?: continue
            val fileKey = remoteSourceKey(value.id, file)
            rows += SavedSourceRow(fileKey, path.name, tiles[fileKey]?.name ?: "${value.name} · /$file", MonicaIcons.Field.key,
                listOf(DesktopMenuAction(stringResource(Res.string.providers_forget), MonicaIcons.Action.linkOff,
                    enabled = !state.busy && key !in connections.pendingWrites) { forgetting = fileKey })) {
                open(ConnectionDialog("remote-open", remotePath = path, remoteAccountId = value.id))
            }
        }
    }
    if (webDav) for (value in connections.webDav) {
        rows += SavedSourceRow("webdav:${value.id}", value.name, value.account.endpoint, MonicaIcons.Field.website,
            listOf(DesktopMenuAction(stringResource(Res.string.providers_edit_connection), MonicaIcons.Action.edit, enabled = !state.busy) {
                open(ConnectionDialog("webdav", webDav = value))
            })) { state.openWebDav(value) }
    }
    if (all) for (value in connections.cloudLibraries) {
        rows += SavedSourceRow("cloud:${value.key.identity}", value.name, value.description.ifBlank { stringResource(Res.string.cloud_title) },
            MonicaIcons.Action.sync, listOf(
                DesktopMenuAction(stringResource(Res.string.providers_edit_connection), MonicaIcons.Action.edit, enabled = !state.busy) { state.cloud.showLibrary(value.key, forceCredentials = true) },
                DesktopMenuAction(stringResource(Res.string.providers_forget), MonicaIcons.Action.linkOff, enabled = !state.busy) { state.cloud.showForgetLibrary(value.key) },
            )) { state.cloud.showLibrary(value.key) }
    }
    val order = tiles.keys.withIndex().associate { it.value to it.index }
    rows.sortBy { order[it.key] ?: Int.MAX_VALUE }
    val chosen = rows.firstOrNull { it.key == selected } ?: rows.firstOrNull { it.key == connections.defaultLoginSource } ?: rows.firstOrNull()
    val openLabel = stringResource(Res.string.providers_open)
    val detailsLabel = stringResource(Res.string.details)
    val forgetLabel = stringResource(Res.string.providers_forget)
    val defaultLabel = stringResource(Res.string.mdbx_default_badge)
    val setDefault = stringResource(Res.string.mdbx_set_default)
    val resetDefault = stringResource(Res.string.db_reset_default)
    val lockLabel = stringResource(Res.string.providers_lock)
    val unlockedLabel = stringResource(Res.string.ime_state_unlocked)
    fun unlockedLocal(key: String) = key.startsWith("keepass:") && tiles[key]?.open == true
    fun actions(row: SavedSourceRow) = buildList {
        if (unlockedLocal(row.key)) add(DesktopMenuAction(lockLabel, MonicaIcons.Navigation.passwords, enabled = !state.busy) {
            state.lockLocal(row.key)
        })
        if (row.key in tiles) {
            val current = row.key == connections.defaultLoginSource
            add(DesktopMenuAction(if (current) resetDefault else setDefault, enabled = !state.busy) {
                state.setDefaultLoginSource(if (current) null else row.key)
            })
        }
        addAll(row.actions)
        if (!row.key.startsWith("cloud:") && !row.key.startsWith("mdbx:") && !row.key.startsWith("remote:")) {
            add(DesktopMenuAction(forgetLabel, MonicaIcons.Action.linkOff, destructive = true,
                enabled = !state.busy && row.key !in connections.pendingWrites) { forgetting = row.key })
        }
    }
    rows.firstOrNull { it.key == forgetting }?.let { row ->
        AlertDialog(onDismissRequest = { forgetting = null }, shape = DesktopExpressive.dialog, title = { Text(forgetLabel) },
            text = { Text(row.title + "\n" + stringResource(Res.string.db_forget_note)) },
            confirmButton = { TextButton({
                forgetting = null
                if (row.key.startsWith("remote:")) {
                    state.remoteFiles().singleOrNull { it.key == row.key }?.let {
                        state.forgetRemoteFile("webdav:${it.accountId}", it.path.value)
                    }
                } else state.forget(row.key)
            }, enabled = !state.busy) { Text(forgetLabel) } },
            dismissButton = { TextButton({ forgetting = null }) { Text(stringResource(Res.string.providers_cancel)) } })
    }
    BoxWithConstraints(modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.TopCenter) {
        val split = isDesktopUi && maxWidth >= 680.dp && rows.size > 1
        val shortcuts = buildList {
            if (keepass) {
                add(ActionStripItem(MonicaIcons.Field.key, "KeePass", { open(ConnectionDialog("local-open")) }))
                add(ActionStripItem(MonicaIcons.Action.add, stringResource(Res.string.providers_create_keepass),
                    { open(ConnectionDialog("local-create")) }))
            }
            if (bitwarden) add(ActionStripItem(MonicaIcons.Navigation.authenticator, "Bitwarden / Vaultwarden",
                { open(ConnectionDialog("bitwarden")) }))
            if (all && state.mdbx.available) add(ActionStripItem(MonicaIcons.Action.archive, "MDBX", state.mdbx::show))
            if (webDav) add(ActionStripItem(MonicaIcons.Field.website, "WebDAV", { open(ConnectionDialog("webdav")) }))
            if (all && state.cloud.available) add(ActionStripItem(MonicaIcons.Action.sync, stringResource(Res.string.cloud_title), state.cloud::show))
        }
        Column(Modifier.widthIn(max = 1120.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (all) Text(stringResource(Res.string.providers_intro), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (rows.isEmpty()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    shortcuts.forEachIndexed { index, shortcut ->
                        Surface(onClick = shortcut.onClick, enabled = !state.busy,
                            shape = connectedRowShape(index == 0, index == shortcuts.lastIndex), color = colors.surfaceContainerLow) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(Modifier.size(38.dp), shape = MaterialTheme.shapes.large,
                                    color = if (shortcut.icon == MonicaIcons.Action.add) colors.tertiaryContainer else colors.secondaryContainer) {
                                    Box(contentAlignment = Alignment.Center) { Icon(shortcut.icon, null, Modifier.size(20.dp)) }
                                }
                                Text(shortcut.contentDescription, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Icon(MonicaIcons.Navigation.forward, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                    Text(stringResource(Res.string.providers_cache_note), Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                return@Column
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.providers_saved), Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleSmall, color = colors.primary)
                    NativeBadgePill(rows.size.toString(), colors.surfaceContainerHigh, colors.onSurfaceVariant)
                }
                Box(Modifier.weight(1.5f), contentAlignment = Alignment.CenterEnd) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        Button(onClick = { expanded = true }, enabled = !state.busy, shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.testTag("provider-connect")) {
                            Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.providers_connect))
                        }
                        MonicaDropdownMenu(expanded, { expanded = false }) {
                            shortcuts.forEach { shortcut ->
                                MonicaDropdownMenuItem(
                                    text = { Text(shortcut.contentDescription) }, leadingIcon = { Icon(shortcut.icon, null) },
                                    enabled = !state.busy, onClick = { expanded = false; shortcut.onClick() },
                                )
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(end = if (isDesktopUi) 8.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                        itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                            val isSelected = if (split) chosen == row else selected == row.key
                            ProviderRow(row.title, if (split && isSelected) "" else row.detail, row.icon, selected = isSelected,
                                badge = listOfNotNull(defaultLabel.takeIf { row.key == connections.defaultLoginSource },
                                    unlockedLabel.takeIf { unlockedLocal(row.key) }).joinToString(" · ").ifEmpty { null },
                                actions = listOfNotNull(DesktopMenuAction(openLabel, enabled = !state.busy, action = row.open),
                                    if (split) null else DesktopMenuAction(detailsLabel) { selected = row.key }) + actions(row),
                                shape = connectedRowShape(index == 0, index == rows.lastIndex),
                                onOpen = { if (!state.busy) row.open() })
                            if (!split && isSelected) SourceDetails(row, actions(row), !state.busy, Modifier.fillMaxWidth()) { selected = null }
                        }
                    }
                    if (isDesktopUi) DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                if (split && chosen != null) SourceDetails(chosen, actions(chosen), !state.busy,
                    Modifier.weight(.88f).verticalScroll(rememberScrollState()))
            }
        }
    }
}

@Composable
private fun SourceDetails(row: SavedSourceRow, actions: List<DesktopMenuAction>, enabled: Boolean,
    modifier: Modifier, close: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(22.dp), color = colors.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(row.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(row.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            SourceActions(row, actions, enabled, Modifier.fillMaxWidth(), close)
        }
    }
}

@Composable
private fun SourceActions(row: SavedSourceRow, actions: List<DesktopMenuAction>, enabled: Boolean,
    modifier: Modifier, close: (() -> Unit)? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(row.open, enabled = enabled) { Text(stringResource(Res.string.providers_open)) }
            Spacer(Modifier.weight(1f))
            if (close != null) IconButton(close) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.close)) }
        }
        actions.forEachIndexed { index, action ->
            Surface(onClick = action.action, enabled = action.available, modifier = Modifier.fillMaxWidth(),
                shape = connectedRowShape(index == 0, index == actions.lastIndex), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val colors = MaterialTheme.colorScheme
                    val tint = when {
                        !action.available -> colors.onSurface.copy(alpha = .38f)
                        action.destructive -> colors.error
                        else -> colors.onSurface
                    }
                    action.icon?.let { Icon(it, null, Modifier.size(18.dp), tint = tint) }
                    Text(action.label, style = MaterialTheme.typography.labelLarge, color = tint)
                }
            }
        }
    }
}

@Composable
private fun ProviderRow(
    title: String,
    detail: String,
    icon: ImageVector,
    selected: Boolean = false,
    badge: String? = null,
    actions: List<DesktopMenuAction> = emptyList(),
    shape: Shape = RoundedCornerShape(16.dp),
    onOpen: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    DesktopItemContextMenu(actions) {
        Surface(
            shape = shape,
            color = vaultRowColor(selected = selected, hovered = hovered),
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .rowMarker(interactions, true)
                .desktopItemClickable(onClick = onOpen, onDoubleClick = onOpen, desktopInteractionSource = interactions),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .vaultSelectionMark(selected)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) colors.primaryContainer else colors.secondaryContainer.copy(alpha = 0.78f),
                    contentColor = if (selected) colors.onPrimaryContainer else colors.onSecondaryContainer,
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (badge != null) {
                            NativeBadgePill(badge, colors.surfaceContainerHigh, colors.onSurfaceVariant)
                        }
                    }
                    if (detail.isNotEmpty()) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (actions.isNotEmpty()) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(MonicaIcons.Action.more, stringResource(Res.string.providers_actions), modifier = Modifier.size(18.dp))
                        }
                        MonicaDropdownMenu(menu, { menu = false }) {
                            actions.forEach { action ->
                                MonicaDropdownMenuItem(
                                    text = { Text(action.label) },
                                    enabled = action.available,
                                    destructive = action.destructive,
                                    leadingIcon = action.icon?.let { vector -> { Icon(vector, null) } },
                                    onClick = { menu = false; action.action() },
                                )
                            }
                        }
                    }
                } else {
                    Icon(MonicaIcons.Navigation.forward, null, modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScopePicker(state: ProviderWorkspaceState, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var expanded by remember { mutableStateOf(false) }
    val groups = if (state.page == ProviderPage.KEEPASS) state.keepassWorkspace?.groups?.filter { !it.recycled }?.map { it.id to it.name }.orEmpty()
        else state.bitwardenView?.folders?.map { it.id to it.name }.orEmpty()
    val label = if (state.trash) stringResource(Res.string.providers_trash)
        else groups.firstOrNull { it.first == state.selectedGroup }?.second ?: stringResource(Res.string.providers_all)
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        FilledTonalButton(
            onClick = { expanded = true },
            enabled = enabled,
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (state.trash) colors.errorContainer else colors.surfaceContainerHigh,
                contentColor = if (state.trash) colors.onErrorContainer else colors.onSurface,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                if (state.trash) MonicaIcons.Action.delete else MonicaIcons.Action.folder,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (state.trash) colors.onErrorContainer else colors.primary,
            )
            Spacer(Modifier.width(6.dp))
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(MonicaIcons.Action.expandMore, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.CHOICE) {
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.providers_all)) },
                leadingIcon = { Icon(MonicaIcons.Action.folder, null) },
                selected = !state.trash && state.selectedGroup == null,
                onClick = { state.selectedGroup = null; state.trash = false; expanded = false },
            )
            groups.forEach { (id, name) ->
                MonicaDropdownMenuItem(
                    text = { Text(name) },
                    leadingIcon = { Icon(MonicaIcons.Action.folder, null) },
                    selected = !state.trash && state.selectedGroup == id,
                    onClick = { state.selectedGroup = id; state.trash = false; expanded = false },
                )
            }
            HorizontalDivider()
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.providers_trash)) },
                leadingIcon = { Icon(MonicaIcons.Action.delete, null) },
                selected = state.trash,
                onClick = { state.trash = true; state.selectedGroup = null; expanded = false },
            )
        }
    }
}

private fun visibleKeePassEntries(state: ProviderWorkspaceState) = state.keepassWorkspace?.entries.orEmpty().filter { it.recycled == state.trash && (state.selectedGroup == null || it.groupId == state.selectedGroup) &&
        (it.title.contains(state.query, true) || it.userName.contains(state.query, true) || it.url.contains(state.query, true)) }

private fun visibleBitwardenEntries(state: ProviderWorkspaceState) = state.bitwardenView?.ciphers.orEmpty().filter { (it.deletedDate != null) == state.trash && (state.selectedGroup == null || it.folderId == state.selectedGroup) &&
        (it.name.contains(state.query, true) || it.values["username"].orEmpty().contains(state.query, true)) }

@Composable
private fun ProviderEntryList(state: ProviderWorkspaceState, onOrganize: (String) -> Unit, onEdit: (String) -> Unit, onSelect: (String) -> Unit, modifier: Modifier) {
    val edit = stringResource(Res.string.providers_edit)
    val open = stringResource(Res.string.providers_open)
    val keepassEntries = visibleKeePassEntries(state)
    val bitwardenEntries = visibleBitwardenEntries(state)
    val ids = if (state.page == ProviderPage.KEEPASS) keepassEntries.map { it.id } else bitwardenEntries.map { it.id }
    val selectedId = if (state.page == ProviderPage.KEEPASS) state.keepassDetail?.entry?.id else state.bitwardenDetail?.id
    var active by remember(state.activeKey, state.page) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Box(modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = if (isDesktopUi) 14.dp else 12.dp)
                .testTag("provider-entry-list")
                .desktopListKeyboardNavigation(
                    ids, active,
                    onActiveChange = { id ->
                        active = id
                        scope.launch { val index = ids.indexOf(id); if (index >= 0) listState.animateScrollToItem(index) }
                    },
                    onOpen = { id -> if (!state.busy) onSelect(id) },
                    onEdit = { id ->
                        val writable = if (state.page == ProviderPage.KEEPASS) keepassEntries.any { it.id == id && it.writable && !it.recycled }
                        else bitwardenEntries.any { it.id == id && it.editable }
                        if (writable && !state.busy && !state.writeFrozen) onEdit(id)
                    },
                ),
            state = listState,
            contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.page == ProviderPage.KEEPASS) {
                items(keepassEntries, key = { it.id }) { entry ->
                    ProviderRow(
                        title = entry.title,
                        detail = entry.userName,
                        icon = MonicaIcons.Field.key,
                        selected = entry.id == selectedId,
                        actions = listOf(
                            DesktopMenuAction(open, MonicaIcons.Navigation.forward, shortcut = DesktopMenuShortcut.OPEN) { onSelect(entry.id) },
                            DesktopMenuAction(stringResource(Res.string.kp_tools_organize), MonicaIcons.Action.folder,
                                enabled = !entry.recycled && !state.busy) { onOrganize(entry.id) },
                            DesktopMenuAction(edit, MonicaIcons.Action.edit, shortcut = DesktopMenuShortcut.EDIT, enabled = entry.writable && !entry.recycled && !state.busy && !state.writeFrozen) { onEdit(entry.id) },
                        ),
                        onOpen = { onSelect(entry.id) },
                    )
                }
            } else {
                items(bitwardenEntries, key = { it.id }) { entry ->
                    ProviderRow(
                        title = entry.name.ifBlank { stringResource(Res.string.providers_retained_item) },
                        detail = if (entry.name.isBlank()) bitwardenReadOnlyLabel(entry) else entry.values["username"].orEmpty(),
                        icon = MonicaIcons.Navigation.authenticator,
                        selected = entry.id == selectedId,
                        actions = listOf(
                            DesktopMenuAction(open, MonicaIcons.Navigation.forward, shortcut = DesktopMenuShortcut.OPEN) { onSelect(entry.id) },
                            DesktopMenuAction(edit, MonicaIcons.Action.edit, shortcut = DesktopMenuShortcut.EDIT, enabled = entry.editable && !state.busy && !state.writeFrozen) { onEdit(entry.id) },
                        ),
                        onOpen = { onSelect(entry.id) },
                    )
                }
            }
        }
        if (isDesktopUi) {
            DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeEntryEditor(app: VaultAppState, onCancel: () -> Unit, onSaved: () -> Unit,
    inMonica: Boolean = false, allowTypeSelection: Boolean = true) {
    val state = app.providers
    val kp = state.keepassDetail
    val bw = state.bitwardenDetail
    val identity = if (state.page == ProviderPage.KEEPASS) kp?.entry?.id else bw?.id
    val baseline = listOf(state.page, state.activeKey, identity, state.keepassWorkspace?.revision, bw?.revisionDate)
    var title by rememberDesktopEditorValue("provider.title", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(kp?.entry?.rawTitle ?: bw?.name.orEmpty()) }
    val initial = remember(baseline) {
        if (state.page == ProviderPage.KEEPASS) kp?.fields?.associate { it.name to it.value } ?: linkedMapOf("UserName" to "", "Password" to "", "URL" to "", "Notes" to "")
        else bw?.values ?: linkedMapOf("username" to "", "password" to "", "totp" to "")
    }
    var fields by rememberDesktopEditorValue("provider.fields", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(initial) }
    var notes by rememberDesktopEditorValue("provider.notes", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(bw?.notes.orEmpty()) }
    var itemType by rememberDesktopEditorValue("provider.type", baseline, app.desktopWorkspace.editorGeneration) { mutableIntStateOf(bw?.type ?: 1) }
    var favorite by rememberDesktopEditorValue("provider.favorite", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(bw?.favorite ?: false) }
    var customFields by rememberDesktopEditorValue("provider.custom", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(bw?.customFields.orEmpty()) }
    var uris by rememberDesktopEditorValue("provider.uris", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(bw?.uris.orEmpty()) }
    val originalOptions = kp?.options ?: NativeKeePassEntryOptions()
    var options by rememberDesktopEditorValue("provider.keepass-options", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(originalOptions) }
    var tags by rememberDesktopEditorValue("provider.keepass-tags", baseline, app.desktopWorkspace.editorGeneration) { mutableStateOf(kp?.tags.orEmpty().joinToString("; ")) }
    val tagValues = tags.split(';', ',').map { it.trim() }.filter(String::isNotEmpty).distinct()
    var newField by remember { mutableStateOf(false) }
    var pendingProtectedDraft by remember { mutableStateOf<BitwardenVaultCipherDraft?>(null) }
    val dirty = options != originalOptions || tags != kp?.tags.orEmpty().joinToString("; ") || title != (kp?.entry?.rawTitle ?: bw?.name.orEmpty()) || fields != initial || notes != bw?.notes.orEmpty() || itemType != (bw?.type ?: 1) || favorite != (bw?.favorite ?: false) || customFields != bw?.customFields.orEmpty() || uris != bw?.uris.orEmpty()
    TrackDesktopEditorChanges("provider-native", dirty)
    val saveAllowed = !state.busy && !state.writeFrozen && title.isNotBlank() && (kp?.entry?.writable != false) && (bw == null || bw.editable || bw.protectedEditable)
    val save: () -> Unit = save@{
        if (!saveAllowed) return@save
        if (state.page == ProviderPage.KEEPASS) {
            val patch = fields.map { (name, value) -> NativeKeePassField(name, if (name == "Title") title else value,
                kp?.fields?.firstOrNull { it.name == name }?.protected ?: (name == "Password")) }.let {
                if (it.any { field -> field.name == "Title" }) it else it + NativeKeePassField("Title", title, false)
            }
            state.saveKeePass(identity, kp?.entry?.groupId ?: state.selectedGroup ?: state.keepassWorkspace!!.rootGroupId, NativeKeePassEntryPatch(patch, removedFieldNames = kp?.fields?.map { it.name }?.toSet().orEmpty() - fields.keys - "Title",
                tags = tagValues.takeIf { tags != kp?.tags.orEmpty().joinToString("; ") }, options = options.takeIf { it != originalOptions },
                expectedRevision = kp?.sourceRevision?.takeIf(String::isNotEmpty)), onSaved)
        } else {
            val draft = (bw?.draft() ?: BitwardenVaultCipherDraft(name = title, folderId = state.selectedGroup)).copy(name = title, notes = notes, values = fields, type = itemType, favorite = favorite,
                customFields = customFields.takeIf { it != bw?.customFields.orEmpty() }, uris = uris.takeIf { it != bw?.uris.orEmpty() })
            if (bw?.reprompt == 1) pendingProtectedDraft = draft
            else if (state.bitwardenQueueAvailable) state.bitwardenView?.account?.let {
                state.queueBitwardenCipher(it.providerIdentity(), draft, bw?.revisionDate, onSaved = onSaved)
            }
            else state.mutateBitwarden({ service, account -> service.saveCipher(account, draft, bw?.revisionDate) }, onSaved)
        }
    }
    pendingProtectedDraft?.let { draft -> BitwardenProtectedConfirmation(state,
        onDismiss = { pendingProtectedDraft = null; state.cancelProtectedOperation() },
        operationLabel = stringResource(Res.string.providers_save), onConfirm = { password ->
            state.performProtectedBitwarden(BitwardenProtectedAction.Save(draft), password) { pendingProtectedDraft = null; onSaved() }
        }) }
    RegisterDesktopCommand(DesktopCommand.SAVE, saveAllowed, save)

    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val editorActions: @Composable RowScope.() -> Unit = {
        TextButton(onClick = onCancel, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) }
        Button(
            onClick = save,
            enabled = saveAllowed,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.testTag("provider-save"),
        ) {
            Icon(MonicaIcons.Action.save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.providers_save))
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!isDesktopUi) Surface(color = colors.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Row(
                        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(if (identity == null) Res.string.providers_new_entry else Res.string.providers_edit),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        editorActions()
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (isDesktopUi) Text(
                        stringResource(if (identity == null) Res.string.providers_new_entry else Res.string.providers_edit),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    NativeDetailSectionCard(
                        title = if (state.page == ProviderPage.KEEPASS) "KeePass" else "Bitwarden",
                        icon = if (state.page == ProviderPage.KEEPASS) MonicaIcons.Field.key else MonicaIcons.Navigation.authenticator,
                        headerTrailing = if (state.page == ProviderPage.BITWARDEN && bw == null && allowTypeSelection) {
                            {
                                var expanded by remember { mutableStateOf(false) }
                                Box {
                                    NativeToolChip(
                                        label = bitwardenTypeLabel(itemType),
                                        onClick = { expanded = true },
                                        icon = MonicaIcons.Action.expandMore,
                                        modifier = Modifier.testTag("provider-item-type"),
                                    )
                                    MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.CHOICE) {
                                        (1..5).forEach { type ->
                                            MonicaDropdownMenuItem(
                                                text = { Text(bitwardenTypeLabel(type)) },
                                                selected = itemType == type,
                                                onClick = { itemType = type; fields = bitwardenTypeFields(type); uris = emptyList(); expanded = false },
                                            )
                                        }
                                    }
                                }
                            }
                        } else null,
                    ) {
                        val titleModifier = Modifier.fillMaxWidth().testTag("provider-entry-title")
                        val titleLabel = stringResource(Res.string.providers_name)
                        if (inMonica || isDesktopUi) com.monicapass.kmp.ui.password.PasswordCredentialField(title, { title = it },
                            titleLabel, titleModifier, enabled = !state.busy)
                        else OutlinedTextField(title, { title = it }, titleModifier, label = { Text(titleLabel) },
                            singleLine = true, shape = RoundedCornerShape(16.dp))
                        fields.filterKeys { it != "Title" }.forEach { (name, value) ->
                            val hidden = kp?.fields?.firstOrNull { it.name == name }?.protected == true || sensitiveNativeField(name)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.weight(1f)) {
                                    ProviderInput(value, { fields = fields + (name to it) }, nativeFieldLabel(name), hidden,
                                        useMonicaField = inMonica)
                                }
                                if (state.page == ProviderPage.KEEPASS && name !in setOf("UserName", "Password", "URL", "Notes")) {
                                    IconButton(onClick = { fields = fields - name }) {
                                        Icon(MonicaIcons.Action.delete, stringResource(Res.string.providers_remove_field), tint = colors.error)
                                    }
                                }
                            }
                        }
                    }

                    if (state.page == ProviderPage.BITWARDEN) {
                        NativeDetailSectionCard(title = stringResource(Res.string.providers_notes), icon = MonicaIcons.Field.notes) {
                            com.monicapass.kmp.ui.password.PasswordCredentialField(
                                notes, { notes = it }, stringResource(Res.string.providers_notes),
                                minLines = 3, enabled = !state.busy,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(favorite, { favorite = it })
                                Text(stringResource(Res.string.providers_favorite), style = MaterialTheme.typography.bodyMedium)
                            }
                            if (itemType == 1) {
                                uris.forEachIndexed { index, uri ->
                                    ProviderInput(uri.uri, { value -> uris = uris.mapIndexed { i, old -> if (i == index) old.copy(uri = value) else old } }, stringResource(Res.string.providers_url))
                                }
                                TextButton(onClick = { uris = uris + BitwardenVaultUri("") }) {
                                    Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(Res.string.providers_add_url))
                                }
                            }
                            customFields.forEachIndexed { index, field ->
                                if (field.type == 3) ProviderValue(field.name, field.value, true)
                                else ProviderInput(field.value, { value -> customFields = customFields.mapIndexed { i, old -> if (i == index) old.copy(value = value) else old } }, field.name, field.type == 1)
                            }
                        }
                    }

                    if (state.page == ProviderPage.KEEPASS) {
                        KeePassEntryOptionsEditor(options, { options = it }, tags, { tags = it }, state.keepassWorkspace)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FilledTonalButton(onClick = { newField = true }, shapes = ButtonDefaults.shapes()) {
                            Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.providers_add_field))
                        }
                    }
                    Text(
                        stringResource(Res.string.providers_preserve_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (isDesktopUi) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        if (isDesktopUi) {
            HorizontalDivider(color = desktopHairlineColor())
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = editorActions,
            )
        }
    }
    if (newField) NameDialog(Res.string.providers_add_field, state.busy, { newField = false }) { name ->
        if (state.page == ProviderPage.BITWARDEN) { customFields = customFields + BitwardenVaultCustomField(name, ""); newField = false }
        else if (name !in fields && name.isNotBlank()) { fields = fields + (name to ""); newField = false }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProviderEntryDetail(
    state: ProviderWorkspaceState,
    historyIndex: Int?,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onHistory: (Int?) -> Unit,
    onSteam: (() -> Unit)? = null,
    onProtectedSteam: (() -> Unit)? = null,
    onHistoryReview: (Boolean) -> Unit = {},
    onHistorySaved: () -> Unit = {},
    inMonica: Boolean = false,
) {
    val kp = state.keepassDetail
    val bw = state.bitwardenDetail
    var verification by remember(bw?.id) { mutableStateOf(false) }
    var protectedAction by remember(bw?.id) { mutableStateOf<BitwardenProtectedAction?>(null) }
    var steamPassword by remember(bw?.id) { mutableStateOf(false) }
    var steamCopy by remember(bw?.id) { mutableStateOf(false) }
    val steamClipboard = LocalSensitiveClipboard.current
    DisposableEffect(bw?.id) { onDispose { state.cancelProtectedSteamGuardOperation() } }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, state.protectedDetail) {
        if (!focused && !verification && protectedAction == null && !steamPassword && state.protectedSteamGuard == null) state.clearProtectedDetail()
        if (state.protectedDetail != null) verification = false
    }
    if (steamPassword) BitwardenProtectedConfirmation(state,
        operationLabel = stringResource(if (steamCopy) Res.string.pc_steam_protected_copy else Res.string.pc_steam_protected_open),
        operationNote = stringResource(Res.string.pc_steam_protected_scope),
        onConfirm = { password -> state.readProtectedSteamGuard(password, if (steamCopy) steamClipboard else null) { steamPassword = false } },
        onDismiss = { steamPassword = false; state.cancelProtectedOperation() })
    state.protectedSteamGuard?.let { guard ->
        LaunchedEffect(guard) {
            while (state.protectedSteamGuard === guard) { state.expireProtectedSteamGuard(); kotlinx.coroutines.delay(100) }
        }
        AlertDialog(
            onDismissRequest = state::clearProtectedSteamGuard,
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.pc_steam_protected_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BitwardenSensitiveFocusEffect { state.cancelProtectedOperation() }
                    Text(guard.title, style = MaterialTheme.typography.titleMedium)
                    Text(guard.accountName, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(guard.code, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("bitwarden-steam-protected-code"))
                    Text(stringResource(Res.string.pc_steam_protected_expiry), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(
                    onClick = { state.clearProtectedSteamGuard(); steamCopy = true; steamPassword = true },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("bitwarden-steam-protected-copy"),
                ) { Text(stringResource(Res.string.pc_steam_protected_copy)) }
            },
            dismissButton = {
                TextButton(onClick = state::clearProtectedSteamGuard, modifier = Modifier.testTag("bitwarden-steam-protected-close")) {
                    Text(stringResource(Res.string.close))
                }
            },
        )
    }
    if (verification) BitwardenProtectedConfirmation(state) { verification = false; state.clearProtectedDetail() }
    if (state.protectedAttachmentReady) BitwardenProtectedConfirmation(state,
        operationLabel = stringResource(Res.string.providers_add_attachment),
        onConfirm = { password -> state.uploadProtectedBitwardenAttachment(password) },
        onDismiss = state::cancelProtectedOperation)
    protectedAction?.let { action ->
        BitwardenProtectedConfirmation(
            state = state,
            onDismiss = { protectedAction = null; state.cancelProtectedOperation() },
            operationLabel = stringResource(when (action) {
                is BitwardenProtectedAction.Download -> Res.string.providers_download
                is BitwardenProtectedAction.DeleteAttachment -> Res.string.providers_remove_attachment
                BitwardenProtectedAction.Restore -> Res.string.providers_restore
                else -> Res.string.providers_trash
            }),
            onConfirm = { password -> state.performProtectedBitwarden(action, password) { protectedAction = null } },
        )
    }

    if (kp == null && bw == null) {
        DesktopEmptyDetailPane(
            icon = if (state.page == ProviderPage.KEEPASS) MonicaIcons.Field.key else MonicaIcons.Navigation.authenticator,
            title = stringResource(when {
                state.busy -> Res.string.migration_notes_loading
                if (state.page == ProviderPage.KEEPASS) visibleKeePassEntries(state).isNotEmpty() else visibleBitwardenEntries(state).isNotEmpty() -> Res.string.providers_select_entry
                state.bitwardenRefreshing -> Res.string.providers_bitwarden_refreshing
                state.query.isNotEmpty() || state.selectedGroup != null || state.trash -> Res.string.kmp_ui_no_matching_vault_item
                else -> Res.string.v2_no_items
            }),
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val editable = !state.busy && !state.writeFrozen && historyIndex == null && (kp?.entry?.writable ?: (bw?.editable == true || bw?.protectedEditable == true))
    val trashEnabled = !state.busy && !state.writeFrozen && historyIndex == null && (kp?.entry?.writable ?: (bw?.readOnlyReason == null || bw?.readOnlyReason == BitwardenVaultReadOnlyReason.TRASHED || bw?.protectedEditable == true || bw?.readOnlyReason == BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED && bw.deletedDate != null))
    val isTrashed = kp?.entry?.recycled == true || bw?.deletedDate != null
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val onTrashAction: () -> Unit = {
        if (kp != null) state.mutateKeePass({ if (kp.entry.recycled) it.restoreEntry(kp.entry.id) else it.trashEntry(kp.entry.id) }, clearDetail = true)
        else if (bw != null) {
            if (bw.reprompt == 1) protectedAction = if (bw.deletedDate != null) BitwardenProtectedAction.Restore else BitwardenProtectedAction.Trash
            else state.mutateBitwarden({ service, account -> if (bw.deletedDate != null) service.restoreCipher(account, bw.id, bw.revisionDate) else service.trashCipher(account, bw.id, bw.revisionDate) })
        }
    }
    val itemActionsCompact: @Composable () -> Unit = {
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = onEdit, enabled = editable, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.providers_edit)) }
            TextButton(onClick = onMove, enabled = editable) { Text(stringResource(Res.string.providers_move)) }
            TextButton(onClick = onTrashAction, enabled = trashEnabled) {
                Text(stringResource(if (isTrashed) Res.string.providers_restore else Res.string.providers_trash))
            }
        }
    }

    val scroll = rememberScrollState()
    val entryTitle = kp?.entry?.title ?: bw?.name?.ifBlank { stringResource(Res.string.providers_retained_item) }.orEmpty()
    val entrySubtitle = kp?.entry?.userName?.ifBlank { null } ?: bw?.values?.get("username")?.ifBlank { null }
    val attachmentCount = (kp?.attachments?.size ?: 0) + (bw?.attachments?.size ?: 0)

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 820.dp)
                        .fillMaxWidth()
                        .padding(horizontal = if (desktop) 24.dp else 4.dp, vertical = if (desktop) 20.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    NativeDetailHeader(
                        title = entryTitle,
                        icon = if (kp != null) MonicaIcons.Field.key else MonicaIcons.Navigation.authenticator,
                        badges = {
                            NativeBadgePill(
                                label = if (kp != null) "KeePass" else "Bitwarden",
                                containerColor = colors.secondaryContainer,
                                contentColor = colors.onSecondaryContainer,
                            )
                            if (entrySubtitle != null) {
                                NativeBadgePill(
                                    label = entrySubtitle,
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurfaceVariant,
                                )
                            }
                        },
                    )
                    if (!desktop) itemActionsCompact()

                    if (!editable) {
                        NativeStatusBanner(
                            text = if (bw != null) bitwardenReadOnlyLabel(bw) else stringResource(Res.string.providers_read_only),
                            tone = NativeBannerTone.WARNING,
                            icon = MonicaIcons.Field.security,
                            trailing = if (bw?.readOnlyReason == BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED && state.bitwardenView?.account?.passwordVerification != null) {
                                {
                                    FilledTonalButton(
                                        onClick = { verification = true },
                                        enabled = !state.busy,
                                        shapes = ButtonDefaults.shapes(),
                                        modifier = Modifier.testTag("provider-verify-protected"),
                                    ) {
                                        Text(stringResource(Res.string.providers_bitwarden_verify))
                                    }
                                }
                            } else null,
                        )
                    }
                    if (bw?.readOnlyReason == BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED && state.bitwardenView?.account?.passwordVerification == null) {
                        NativeStatusBanner(
                            text = stringResource(Res.string.providers_bitwarden_verification_missing),
                            tone = NativeBannerTone.INFO,
                        )
                    }

                    if (kp != null) key(state.activeKey, kp.entry.id, kp.sourceRevision, historyIndex) {
                        if (desktop && !kp.historical && !kp.entry.recycled && kp.options.autoType?.enabled == true &&
                            kp.options.autoType?.useClipboard == false && state.autoTypeAvailable) {
                            NativeDetailSectionCard(title = stringResource(Res.string.keepass_native_entry_auto_type_title), icon = MonicaIcons.Field.key) {
                                Text(stringResource(Res.string.kp_auto_help), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        val fields = kp.fields.filterNot { field ->
                            field.value.isEmpty() && field.displayValue.isEmpty() ||
                                field.name == "Title" && !field.protected && field.value == entryTitle && field.displayValue == field.value
                        }.sortedBy { when (it.name) { "UserName" -> 0; "Password" -> 1; "URL" -> 2; else -> 3 } }
                        if (fields.isNotEmpty()) {
                            NativeDetailSectionCard(title = stringResource(Res.string.providers_type_login), icon = MonicaIcons.Field.key) {
                                fields.forEach { field -> key(field.name) { KeePassNativeFieldValue(field) } }
                            }
                        }
                    }

                    if (bw != null && (bw.values.values.any { it.isNotEmpty() } || bw.uris.any { it.uri.isNotEmpty() } ||
                            bw.customFields.any { it.value.isNotEmpty() } || bw.notes.isNotEmpty())) key(state.activeKey, bw.id, bw.revisionDate) {
                        NativeDetailSectionCard(title = bitwardenTypeLabel(bw.type), icon = MonicaIcons.Navigation.authenticator) {
                            bw.values.forEach { (name, value) -> ProviderValue(nativeFieldLabel(name), value, sensitiveNativeField(name)) }
                            bw.uris.forEach { ProviderValue(stringResource(Res.string.providers_url), it.uri, false) }
                            bw.customFields.forEach { ProviderValue(it.name, it.value, it.type == 1) }
                            ProviderValue(stringResource(Res.string.providers_notes), bw.notes, false)
                        }
                    }

                    val hasSteamButtons = (kp != null && historyIndex == null && state.nativeSteamCopyAvailable) ||
                        (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.readable(bw) && state.nativeSteamSourceName != null && onSteam != null) ||
                        (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(bw))
                    if (hasSteamButtons) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (kp != null && historyIndex == null && state.nativeSteamCopyAvailable) {
                                FilledTonalButton(onClick = state::reviewNativeSteam, enabled = !state.busy, shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.testTag("keepass-copy-steam-out")) { Text(stringResource(Res.string.keepass_pc_copy_steam_out)) }
                            }
                            if (kp != null && historyIndex == null && state.nativeSteamCopyAvailable && onSteam != null) {
                                FilledTonalButton(onClick = onSteam, enabled = !state.busy, shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.testTag("keepass-steam-online-source")) { Text(stringResource(Res.string.pc_steam_native_open)) }
                            }
                            if (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.readable(bw) &&
                                state.nativeSteamSourceName != null && onSteam != null) {
                                FilledTonalButton(onClick = onSteam, enabled = !state.busy, shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.testTag("bitwarden-steam-online-source")) { Text(stringResource(Res.string.pc_steam_native_open)) }
                            }
                            if (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(bw)) {
                                FilledTonalButton(onClick = { state.clearProtectedSteamGuard(); steamCopy = false; steamPassword = true }, enabled = !state.busy,
                                    shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("bitwarden-steam-protected-open")) {
                                    Text(stringResource(Res.string.pc_steam_protected_open))
                                }
                            }
                            if (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(bw) && onProtectedSteam != null) {
                                FilledTonalButton(onClick = onProtectedSteam, enabled = !state.busy, shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.testTag("bitwarden-steam-protected-online")) { Text(stringResource(Res.string.pc_steam_online_read_open)) }
                            }
                        }
                    }

                    NativeDetailSectionCard(
                        title = stringResource(Res.string.providers_attachments),
                        icon = MonicaIcons.Field.document,
                        headerTrailing = {
                            NativeBadgePill(
                                label = attachmentCount.toString(),
                                containerColor = colors.surfaceContainerHigh,
                                contentColor = colors.onSurfaceVariant,
                            )
                        },
                    ) {
                        kp?.attachments?.forEach { attachment ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainer,
                            ) {
                                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(MonicaIcons.Field.document, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Text(attachment.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    DesktopTooltip(stringResource(Res.string.providers_download)) {
                                        IconButton(onClick = { state.downloadKeePassAttachment(kp.entry.id, attachment.name, historyIndex) }, enabled = !state.busy) {
                                            Icon(MonicaIcons.Action.importFile, stringResource(Res.string.providers_download), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    DesktopTooltip(stringResource(Res.string.providers_remove_attachment)) {
                                        IconButton(onClick = { state.mutateKeePass({ it.removeAttachment(kp.entry.id, attachment.name) }) }, enabled = editable) {
                                            Icon(MonicaIcons.Action.delete, stringResource(Res.string.providers_remove_attachment), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                        bw?.attachments?.forEach { attachment ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainer,
                            ) {
                                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(MonicaIcons.Field.document, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Text(attachment.fileName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    DesktopTooltip(stringResource(Res.string.providers_download)) {
                                        IconButton(
                                            onClick = {
                                                if (bw.reprompt == 1) protectedAction = BitwardenProtectedAction.Download(attachment.id)
                                                else state.downloadBitwardenAttachment(bw.id, attachment)
                                            },
                                            enabled = !state.busy && (bw.reprompt == 0 || bw.readOnlyReason == BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED),
                                        ) { Icon(MonicaIcons.Action.importFile, stringResource(Res.string.providers_download), modifier = Modifier.size(18.dp)) }
                                    }
                                    DesktopTooltip(stringResource(Res.string.providers_remove_attachment)) {
                                        IconButton(
                                            onClick = {
                                                if (bw.reprompt == 1) protectedAction = BitwardenProtectedAction.DeleteAttachment(attachment.id)
                                                else state.mutateBitwarden({ service, account -> service.deleteAttachment(account, bw.id, bw.revisionDate, attachment.id) })
                                            },
                                            enabled = editable,
                                        ) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.providers_remove_attachment), modifier = Modifier.size(18.dp)) }
                                    }
                                }
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                if (kp != null) state.addKeePassAttachment(kp.entry.id)
                                else bw?.let { if (it.reprompt == 1) state.prepareProtectedBitwardenAttachment(it.id, it.revisionDate) else state.addBitwardenAttachment(it.id, it.revisionDate) }
                            },
                            enabled = editable,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.testTag("provider-add-attachment"),
                        ) {
                            Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.providers_add_attachment))
                        }
                    }

                    if (kp != null && kp.entry.historyCount > 0) key(state.activeKey) {
                        KeePassHistorySection(
                            detail = kp,
                            selectedIndex = historyIndex,
                            busy = state.busy,
                            writable = state.keepassWorkspace?.writable == true && !state.writeFrozen && !kp.entry.recycled,
                            onPreview = onHistory,
                            onReviewVisible = onHistoryReview,
                            page = state.keepassHistoryPage,
                            onPage = { state.showKeePassHistoryPage(it) },
                            onApply = { index, revision, delete, done ->
                                state.applyKeePassHistory(kp.entry.id, index, revision, delete) { done(); onHistorySaved() }
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            if (desktop) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        if (desktop) {
            NativeDetailActionBar(
                primaryLabel = stringResource(Res.string.providers_edit),
                primaryIcon = MonicaIcons.Action.edit,
                primaryEnabled = editable,
                onPrimary = onEdit,
                secondaryActions = listOf(
                    ActionStripItem(MonicaIcons.Action.folder, stringResource(Res.string.providers_move), onMove, enabled = editable),
                    ActionStripItem(
                        if (isTrashed) MonicaIcons.Action.history else MonicaIcons.Action.delete,
                        stringResource(if (isTrashed) Res.string.providers_restore else Res.string.providers_trash),
                        onTrashAction, tint = if (isTrashed) null else colors.error, enabled = trashEnabled,
                    ),
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BitwardenProtectedConfirmation(
    state: ProviderWorkspaceState,
    operationLabel: String? = null,
    onConfirm: ((String) -> Unit)? = null,
    operationNote: String? = null,
    title: String? = null,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf(TextFieldValue()) }
    var reveal by remember { mutableStateOf(false) }
    val policy = remember { VaultPasswordEnterPolicy() }
    fun submit() {
        if (!state.busy && input.text.isNotBlank() && input.composition == null) {
            val password = input.text
            input = TextFieldValue(); reveal = false
            onConfirm?.invoke(password) ?: state.revealProtectedBitwarden(password)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        title = { Text(title ?: stringResource(Res.string.providers_bitwarden_verify)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BitwardenSensitiveFocusEffect { input = TextFieldValue(); reveal = false; onDismiss() }
                Text(state.bitwardenView?.account?.email.orEmpty(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                if (operationLabel != null) {
                    Text(operationLabel, style = MaterialTheme.typography.bodyMedium)
                    Text(operationNote ?: stringResource(Res.string.providers_operation_confirmation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(stringResource(Res.string.providers_bitwarden_password_required), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                MasterPasswordInput(input, { value, _ -> input = value }, stringResource(Res.string.providers_bitwarden_master_password), !state.busy,
                    reveal, { reveal = !reveal }, ::submit, policy, Modifier.testTag("provider-protected-password"))
                if (state.problem != null) Text(stringResource(Res.string.providers_error_auth), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = ::submit,
                enabled = !state.busy && input.text.isNotBlank() && input.composition == null,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("provider-protected-submit"),
            ) { Text(stringResource(Res.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("provider-protected-cancel")) {
                Text(stringResource(Res.string.providers_cancel))
            }
        },
    )
}

/** Dialog focus is distinct from its parent window losing focus to that same dialog. */
@Composable
internal fun BitwardenSensitiveFocusEffect(onBlur: () -> Unit) {
    val focused = LocalWindowInfo.current.isWindowFocused
    var seenFocus by remember { mutableStateOf(false) }
    val callback by rememberUpdatedState(onBlur)
    LaunchedEffect(focused) { if (focused) seenFocus = true else if (seenFocus) callback() }
}

@Composable
private fun ProviderValue(name: String, value: String, hidden: Boolean) {
    if (value.isEmpty()) return
    val active = LocalAppResumed.current && LocalWindowInfo.current.isWindowFocused
    var reveal by remember(name, value, active) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.labelMedium, color = colors.primary, fontWeight = FontWeight.SemiBold)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isDesktopUi) 8.dp else 0.dp),
            ) {
                Text(
                    if (hidden && !reveal) "••••••••••••" else value,
                    modifier = Modifier.weight(1f),
                    style = if (hidden) MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
                    color = if (hidden && !reveal) colors.onSurfaceVariant else colors.onSurface,
                )
                val revealAction = if (hidden) {
                    NativeFieldAction(
                        icon = if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        contentDescription = stringResource(Res.string.providers_reveal),
                        onClick = { reveal = !reveal },
                        active = reveal,
                    )
                } else null
                val copyAction = NativeFieldAction(
                    icon = MonicaIcons.Action.copy,
                    contentDescription = stringResource(Res.string.providers_copy),
                    onClick = { scope.launch { clipboard.copySensitive(value) } },
                )
                NativeFieldActionGroup(
                    actions = listOfNotNull(revealAction, copyAction),
                    mobileIconSize = 18.dp,
                    mobileIconTint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProviderInput(value: String, change: (String) -> Unit, label: String, hidden: Boolean = false,
    enabled: Boolean = true, useMonicaField: Boolean = false) {
    var reveal by remember { mutableStateOf(false) }
    val transform = if (hidden && !reveal) PasswordVisualTransformation() else VisualTransformation.None
    val visibilityButton: (@Composable () -> Unit)? = if (hidden) {
        {
            IconButton(onClick = { reveal = !reveal }, enabled = enabled) {
                Icon(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                    stringResource(Res.string.providers_reveal))
            }
        }
    } else null
    if (useMonicaField || isDesktopUi) {
        com.monicapass.kmp.ui.password.PasswordCredentialField(value, change, label, enabled = enabled,
            visualTransformation = transform, trailing = visibilityButton, singleLine = hidden)
        return
    }
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = hidden,
        enabled = enabled,
        visualTransformation = transform,
        trailingIcon = visibilityButton,
        shape = RoundedCornerShape(16.dp),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NameDialog(title: StringResource, busy: Boolean, onDismiss: () -> Unit, fileName: Boolean = false, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = if (isDesktopUi) DesktopExpressive.dialog else AlertDialogDefaults.shape,
        title = { Text(stringResource(title)) },
        text = { ProviderInput(value, { value = it }, stringResource(Res.string.providers_name)) },
        confirmButton = {
            Button(
                onClick = { onConfirm(value) },
                enabled = !busy && value.isNotBlank() && (!fileName || validRemoteName(value)),
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.providers_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.providers_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WebDavPane(state: ProviderWorkspaceState, onOpen: (WebDavPath) -> Unit, onCreate: () -> Unit, modifier: Modifier) {
    var publishSync by remember { mutableStateOf(false) }
    var nameAction by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf<WebDavEntry?>(null) }
    val restore = state.selectedRemoteBackup
    RegisterDesktopCommand(DesktopCommand.NEW_FOLDER, !state.busy && !state.writeFrozen && nameAction == null && rename == null && restore == null) { nameAction = "folder" }
    PlatformBackHandler(state.directory != WebDavPath.Root && nameAction == null && rename == null && restore == null) {
        if (!state.busy) state.browse(state.directory.parent)
    }

    if (isDesktopUi) {
        WebDavDesktopWorkspace(
            state = state,
            onOpenKeePass = onOpen,
            onUploadBackup = { nameAction = "backup" },
            onNewFolder = { nameAction = "folder" },
            onCreateKeePass = onCreate,
            onPublishSync = { publishSync = true },
            onRename = { rename = it },
            onRestore = state::reviewRemoteBackup,
            modifier = modifier,
        )
    } else {
        val colors = MaterialTheme.colorScheme
        val listState = rememberLazyListState()
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 980.dp).fillMaxSize().padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (state.automaticBackups.available) {
                    AutomaticBackupPanel(state.automaticBackups, state.activeWebDavAccount, state.directory, !state.busy && !state.writeFrozen)
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DesktopTooltip(stringResource(Res.string.providers_parent)) {
                            IconButton(onClick = { state.browse(state.directory.parent) }, enabled = !state.busy && state.directory != WebDavPath.Root) {
                                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.providers_parent), modifier = Modifier.size(18.dp))
                            }
                        }
                        Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                        Text(
                            "/" + state.directory.value,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        DesktopTooltip(stringResource(Res.string.providers_reload)) {
                            IconButton(onClick = { state.browse(state.directory) }, enabled = !state.busy) {
                                Icon(MonicaIcons.Action.refresh, stringResource(Res.string.providers_reload), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                WebDavActionBar(state, onUploadBackup = { nameAction = "backup" },
                    onNewFolder = { nameAction = "folder" }, onCreateKeePass = onCreate, onPublishSync = { publishSync = true })
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(state.webDavEntries, key = { it.path.value }) { entry ->
                            val actions = (if (entry.name.endsWith(".mkv-sync") && state.maintenanceAvailable) listOf(DesktopMenuAction(stringResource(Res.string.kmp_sync_review), MonicaIcons.Action.history,
                                enabled = !state.busy && !state.writeFrozen) { state.previewSync(entry) }) else emptyList()) + if (entry.directory) emptyList() else listOf(
                                DesktopMenuAction(stringResource(Res.string.providers_download), MonicaIcons.Action.importFile, enabled = !state.busy) { state.downloadRemote(entry) },
                                DesktopMenuAction(stringResource(Res.string.providers_rename), MonicaIcons.Action.edit, enabled = !state.busy && !state.writeFrozen) { rename = entry }) +
                                if (entry.name.endsWith(".mkv-backup")) listOf(DesktopMenuAction(stringResource(Res.string.providers_restore_backup), MonicaIcons.Action.history,
                                    enabled = state.remoteRestoreEnabled) { state.reviewRemoteBackup(entry) }) else emptyList()
                            ProviderRow(
                                title = entry.name,
                                detail = if (entry.directory) stringResource(Res.string.providers_folder) else entry.sizeBytes?.let { "$it B" }.orEmpty(),
                                icon = if (entry.directory) MonicaIcons.Action.folder else if (entry.name.endsWith(".kdbx", true)) MonicaIcons.Field.key else MonicaIcons.Field.document,
                                actions = actions,
                                onOpen = {
                                    if (!state.busy) if (entry.directory) state.browse(entry.path) else if (entry.name.endsWith(".mkv-sync")) state.previewSync(entry)
                                    else if (entry.name.endsWith(".kdbx", true)) onOpen(entry.path) else state.downloadRemote(entry)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    if (publishSync) AlertDialog(
        onDismissRequest = { publishSync = false },
        shape = if (isDesktopUi) DesktopExpressive.dialog else AlertDialogDefaults.shape,
        title = { Text(stringResource(Res.string.kmp_sync_publish)) },
        text = { Text(stringResource(Res.string.kmp_sync_publish_scope)) },
        confirmButton = {
            Button(
                onClick = { publishSync = false; state.publishSyncVersion() },
                enabled = !state.busy,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("sync-publish-confirm"),
            ) { Text(stringResource(Res.string.kmp_sync_publish)) }
        },
        dismissButton = { TextButton(onClick = { publishSync = false }) { Text(stringResource(Res.string.providers_cancel)) } },
    )
    nameAction?.let { action ->
        NameDialog(if (action == "folder") Res.string.providers_new_folder else Res.string.providers_backup, state.busy, { nameAction = null }, fileName = true) { name ->
            if (action == "folder") state.createDirectory(name) else state.backup(if (name.endsWith(".mkv-backup")) name else "$name.mkv-backup")
            nameAction = null
        }
    }
    rename?.let { entry -> NameDialog(Res.string.providers_rename, state.busy, { rename = null }, fileName = true) { name -> state.moveRemote(entry, entry.path.parent.child(name)); rename = null } }
    restore?.let { entry ->
        val review = state.remoteBackupReview
        var password by remember(review) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = state::cancelRemoteBackupReview,
            shape = if (isDesktopUi) DesktopExpressive.dialog else AlertDialogDefaults.shape,
            title = { Text(stringResource(Res.string.providers_restore_backup)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.providers_restore_warning))
                    Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (review == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        ProviderInput(password, { password = it }, stringResource(Res.string.providers_password), true)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { if (review != null) state.restoreRemoteBackup(review, password) },
                    enabled = review != null && password.isNotBlank() && state.remoteRestoreEnabled,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(Res.string.providers_restore))
                }
            },
            dismissButton = { TextButton(onClick = state::cancelRemoteBackupReview) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WebDavConnectionsDesktopPane(
    state: ProviderWorkspaceState,
    open: (ConnectionDialog) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val saved = state.connections.webDav
    val listState = rememberLazyListState()

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val compact = maxWidth < 600.dp || fontScale > 1.25f
        val horizontalPadding = if (compact) 16.dp else 28.dp
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = 920.dp).fillMaxSize().padding(end = 10.dp),
                contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (saved.isEmpty()) {
                    item("webdav-empty-hero") {
                        Surface(
                            shape = DesktopExpressive.identity,
                            color = colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .desktopHeroContainer(DesktopExpressive.identity)
                                    .padding(if (compact) 20.dp else 26.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    Surface(
                                        shape = MaterialShapes.Cookie9Sided.toShape(),
                                        color = colors.primaryContainer,
                                        contentColor = colors.onPrimaryContainer,
                                        modifier = Modifier.size(54.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(MonicaIcons.Field.website, contentDescription = null, modifier = Modifier.size(26.dp))
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(Res.string.webdav_backup),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurface,
                                        )
                                        Text(
                                            text = stringResource(Res.string.providers_webdav_intro),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                }
                                Button(
                                    onClick = { open(ConnectionDialog("webdav")) },
                                    enabled = !state.busy,
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("WebDAV")
                                }
                            }
                        }
                    }
                } else {
                    item("webdav-connections-header") {
                        val addButton: @Composable () -> Unit = {
                            Button(
                                onClick = { open(ConnectionDialog("webdav")) },
                                enabled = !state.busy,
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("WebDAV")
                            }
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (compact) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(Res.string.providers_saved),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    NativeBadgePill(
                                        label = saved.size.toString(),
                                        containerColor = colors.surfaceContainerHigh,
                                        contentColor = colors.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = stringResource(Res.string.providers_webdav_intro),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                                addButton()
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = stringResource(Res.string.providers_saved),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            NativeBadgePill(
                                                label = saved.size.toString(),
                                                containerColor = colors.surfaceContainerHigh,
                                                contentColor = colors.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = stringResource(Res.string.providers_webdav_intro),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                    addButton()
                                }
                            }
                        }
                    }
                    itemsIndexed(saved, key = { _, value -> "dav:${value.id}" }) { index, value ->
                        val connectionKey = "webdav:${value.id}"
                        val menuActions = listOf(
                            DesktopMenuAction(
                                label = stringResource(Res.string.providers_open),
                                icon = MonicaIcons.Navigation.forward,
                                shortcut = DesktopMenuShortcut.OPEN,
                                enabled = !state.busy,
                            ) { state.openWebDav(value) },
                            DesktopMenuAction(
                                label = stringResource(Res.string.providers_edit_connection),
                                icon = MonicaIcons.Action.edit,
                                enabled = !state.busy,
                            ) { open(ConnectionDialog("webdav", webDav = value)) },
                            DesktopMenuAction(
                                label = stringResource(Res.string.providers_forget),
                                icon = MonicaIcons.Action.linkOff,
                                destructive = true,
                                enabled = !state.busy && connectionKey !in state.connections.pendingWrites,
                            ) { state.forget(connectionKey) },
                        )
                        WebDavSavedConnectionItem(
                            connection = value,
                            shape = connectedRowShape(index == 0, index == saved.lastIndex),
                            enabled = !state.busy,
                            actions = menuActions,
                            onOpen = { if (!state.busy) state.openWebDav(value) },
                        )
                    }
                }
                item("webdav-cache-note") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = MonicaIcons.Field.security,
                            contentDescription = null,
                            modifier = Modifier.padding(top = 2.dp).size(15.dp),
                            tint = colors.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(Res.string.providers_cache_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
private fun WebDavSavedConnectionItem(
    connection: SavedWebDavConnection,
    shape: Shape,
    enabled: Boolean,
    actions: List<DesktopMenuAction>,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()
    val targetContainer = if (hovered && enabled) colors.surfaceContainerHigh else colors.surfaceContainerLow
    val animatedContainer by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "webdav_saved_connection_container",
    )
    val containerColor = if (motion) animatedContainer else targetContainer
    var menuOpen by remember { mutableStateOf(false) }

    DesktopItemContextMenu(actions) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
        ) {
            ListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .hoverable(interactions, enabled = enabled)
                    .rowMarker(interactions, enabled = enabled)
                    .desktopItemClickable(
                        onClick = onOpen,
                        onDoubleClick = onOpen,
                        enabled = enabled,
                        desktopInteractionSource = interactions,
                    ),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(MonicaIcons.Field.website, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    }
                },
                headlineContent = {
                    Text(
                        text = connection.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = {
                    val endpoint = formatWebDavEndpoint(connection.account)
                    if (endpoint.isNotBlank()) {
                        Text(
                            text = endpoint,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(MonicaIcons.Action.more, stringResource(Res.string.providers_actions), modifier = Modifier.size(18.dp))
                            }
                            MonicaDropdownMenu(menuOpen, { menuOpen = false }) {
                                actions.forEach { action ->
                                    MonicaDropdownMenuItem(
                                        text = { Text(action.label) },
                                        enabled = action.available,
                                        destructive = action.destructive,
                                        leadingIcon = action.icon?.let { vector -> { Icon(vector, null) } },
                                        onClick = { menuOpen = false; action.action() },
                                    )
                                }
                            }
                        }
                        Icon(
                            imageVector = MonicaIcons.Navigation.forward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WebDavDesktopWorkspace(
    state: ProviderWorkspaceState,
    onOpenKeePass: (WebDavPath) -> Unit,
    onUploadBackup: () -> Unit,
    onNewFolder: () -> Unit,
    onCreateKeePass: () -> Unit,
    onPublishSync: () -> Unit,
    onRename: (WebDavEntry) -> Unit,
    onRestore: (WebDavEntry) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val sortedEntries = remember(state.webDavEntries) {
        state.webDavEntries.sortedWith(compareByDescending<WebDavEntry> { it.directory }.thenBy { it.name.lowercase() })
    }
    val listState = rememberLazyListState()

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 780.dp && fontScale <= 1.25f
        if (wide) {
            Row(
                modifier = Modifier
                    .widthIn(max = 1140.dp)
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    WebDavActionBar(
                        state = state,
                        onUploadBackup = onUploadBackup,
                        onNewFolder = onNewFolder,
                        onCreateKeePass = onCreateKeePass,
                        onPublishSync = onPublishSync,
                    )
                    Surface(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        shape = DesktopExpressive.pane,
                        color = colors.surfaceContainerLow,
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            Surface(color = colors.surfaceContainer) {
                                WebDavBreadcrumbHeader(state = state, entryCount = sortedEntries.size)
                            }
                            HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.22f))
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                if (sortedEntries.isEmpty() && !state.busy) {
                                    WebDavEmptyDirectoryContent(Modifier.fillMaxSize())
                                } else {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                                        contentPadding = PaddingValues(vertical = 4.dp),
                                    ) {
                                        itemsIndexed(sortedEntries, key = { _, entry -> entry.path.value }) { index, entry ->
                                            WebDavEntryListItem(
                                                state = state,
                                                entry = entry,
                                                wideRow = true,
                                                onOpenKeePass = onOpenKeePass,
                                                onRename = onRename,
                                                onRestore = onRestore,
                                            )
                                            if (index < sortedEntries.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                                    thickness = 1.dp,
                                                    color = colors.outlineVariant.copy(alpha = 0.16f),
                                                )
                                            }
                                        }
                                    }
                                    DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                                }
                            }
                        }
                    }
                }
                val inspectorScroll = rememberScrollState()
                Box(Modifier.width(316.dp).fillMaxHeight()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(end = 10.dp).verticalScroll(inspectorScroll),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (state.automaticBackups.available) {
                            AutomaticBackupPanel(
                                state = state.automaticBackups,
                                account = state.activeWebDavAccount,
                                directory = state.directory,
                                canConfigure = !state.busy && !state.writeFrozen,
                            )
                        }
                        state.activeWebDavAccount?.let { account ->
                            WebDavConnectionContextCard(account = account, directory = state.directory)
                        }
                    }
                    DesktopContentScrollbar(inspectorScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxSize().padding(end = 10.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item("webdav-actions") {
                        Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                            WebDavActionBar(
                                state = state,
                                onUploadBackup = onUploadBackup,
                                onNewFolder = onNewFolder,
                                onCreateKeePass = onCreateKeePass,
                                onPublishSync = onPublishSync,
                            )
                        }
                    }
                    if (state.automaticBackups.available) {
                        item("webdav-auto-backup") {
                            Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                                AutomaticBackupPanel(
                                    state = state.automaticBackups,
                                    account = state.activeWebDavAccount,
                                    directory = state.directory,
                                    canConfigure = !state.busy && !state.writeFrozen,
                                )
                            }
                        }
                    }
                    item("webdav-path-header") {
                        val headerShape = if (sortedEntries.isEmpty() && state.busy) {
                            RoundedCornerShape(20.dp)
                        } else {
                            RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = headerShape,
                            color = colors.surfaceContainer,
                        ) {
                            WebDavBreadcrumbHeader(state = state, entryCount = sortedEntries.size)
                        }
                    }
                    if (sortedEntries.isEmpty() && !state.busy) {
                        item("webdav-empty") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
                                color = colors.surfaceContainerLow,
                            ) {
                                WebDavEmptyDirectoryContent(Modifier.fillMaxWidth().padding(vertical = 28.dp))
                            }
                        }
                    } else {
                        itemsIndexed(sortedEntries, key = { _, entry -> entry.path.value }) { index, entry ->
                            val rowShape = RoundedCornerShape(
                                topStart = 4.dp,
                                topEnd = 4.dp,
                                bottomStart = if (index == sortedEntries.lastIndex) 20.dp else 4.dp,
                                bottomEnd = if (index == sortedEntries.lastIndex) 20.dp else 4.dp,
                            )
                            WebDavEntryListItem(
                                state = state,
                                entry = entry,
                                wideRow = false,
                                shape = rowShape,
                                onOpenKeePass = onOpenKeePass,
                                onRename = onRename,
                                onRestore = onRestore,
                            )
                        }
                    }
                }
                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WebDavActionBar(
    state: ProviderWorkspaceState,
    onUploadBackup: () -> Unit,
    onNewFolder: () -> Unit,
    onCreateKeePass: () -> Unit,
    onPublishSync: () -> Unit,
) {
    val writable = !state.busy && !state.writeFrozen
    Row(
        modifier = Modifier.fillMaxWidth().monicaContentSizeMotion(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onUploadBackup,
            enabled = writable,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Icon(MonicaIcons.Action.exportFile, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.providers_backup))
        }
        MoreActionsButton(buildList {
            add(ActionStripItem(MonicaIcons.Action.folder, stringResource(Res.string.providers_new_folder), onNewFolder, enabled = writable))
            add(ActionStripItem(MonicaIcons.Field.key, stringResource(Res.string.providers_create_keepass), onCreateKeePass, enabled = writable))
            if (state.maintenanceAvailable) {
                add(ActionStripItem(MonicaIcons.Action.sync, stringResource(Res.string.kmp_sync_publish), onPublishSync,
                    enabled = writable, modifier = Modifier.testTag("sync-publish")))
            }
        }, Modifier.testTag("webdav-more"))
    }
}

@Composable
private fun WebDavBreadcrumbHeader(state: ProviderWorkspaceState, entryCount: Int) {
    val colors = MaterialTheme.colorScheme
    val segments = remember(state.directory) {
        state.directory.value.split('/').filter(String::isNotEmpty)
    }
    val breadcrumbScroll = rememberScrollState()
    // Follow a new directory after layout, without overriding manual scrolling on recomposition.
    LaunchedEffect(state.directory, breadcrumbScroll.maxValue) {
        val end = breadcrumbScroll.maxValue
        if (end != Int.MAX_VALUE) breadcrumbScroll.scrollTo(end)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DesktopTooltip(stringResource(Res.string.providers_parent)) {
            IconButton(
                onClick = { state.browse(state.directory.parent) },
                enabled = !state.busy && state.directory != WebDavPath.Root,
            ) {
                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.providers_parent), modifier = Modifier.size(18.dp))
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .desktopHorizontalWheel(breadcrumbScroll)
                .horizontalScroll(breadcrumbScroll),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val rootClickable = !state.busy && segments.isNotEmpty()
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (segments.isEmpty()) colors.secondaryContainer.copy(alpha = 0.65f) else Color.Transparent,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .then(
                        if (rootClickable) Modifier.clickable(role = Role.Button) { state.browse(WebDavPath.Root) }
                        else Modifier
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = MonicaIcons.Action.folder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.primary,
                    )
                    Text(
                        text = "/",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (segments.isEmpty()) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (segments.isEmpty()) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
            segments.forEachIndexed { index, segment ->
                if (index > 0) {
                    Text(
                        text = "/",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
                val isCurrent = index == segments.lastIndex
                val target = WebDavPath(segments.take(index + 1).joinToString("/"))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isCurrent) colors.secondaryContainer.copy(alpha = 0.65f) else Color.Transparent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (!isCurrent && !state.busy) Modifier.clickable(role = Role.Button) { state.browse(target) }
                            else Modifier
                        ),
                ) {
                    Text(
                        text = segment,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }
        }
        if (entryCount > 0) {
            NativeBadgePill(
                label = entryCount.toString(),
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurfaceVariant,
            )
        }
        DesktopTooltip(stringResource(Res.string.providers_reload)) {
            IconButton(onClick = { state.browse(state.directory) }, enabled = !state.busy) {
                Icon(MonicaIcons.Action.refresh, stringResource(Res.string.providers_reload), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun WebDavEntryListItem(
    state: ProviderWorkspaceState,
    entry: WebDavEntry,
    wideRow: Boolean,
    onOpenKeePass: (WebDavPath) -> Unit,
    onRename: (WebDavEntry) -> Unit,
    onRestore: (WebDavEntry) -> Unit,
    shape: Shape? = null,
    border: BorderStroke? = null,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()
    val restingContainer = if (shape != null) colors.surfaceContainerLow else Color.Transparent
    val targetContainer = if (hovered && !state.busy) colors.surfaceContainerHigh else restingContainer
    val animatedContainer by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "webdav_entry_row_container",
    )
    val containerColor = if (motion) animatedContainer else targetContainer

    val isBackup = !entry.directory && entry.name.endsWith(".mkv-backup")
    val isSync = !entry.directory && entry.name.endsWith(".mkv-sync")
    val isKeePass = !entry.directory && entry.name.endsWith(".kdbx", ignoreCase = true)
    val restoreEnabled = state.remoteRestoreEnabled

    val actions = (if (isSync && state.maintenanceAvailable) listOf(
        DesktopMenuAction(
            label = stringResource(Res.string.kmp_sync_review),
            icon = MonicaIcons.Action.history,
            enabled = !state.busy && !state.writeFrozen,
        ) { state.previewSync(entry) },
    ) else emptyList()) + if (entry.directory) emptyList() else listOf(
        DesktopMenuAction(
            label = stringResource(Res.string.providers_download),
            icon = MonicaIcons.Action.importFile,
            enabled = !state.busy,
        ) { state.downloadRemote(entry) },
        DesktopMenuAction(
            label = stringResource(Res.string.providers_rename),
            icon = MonicaIcons.Action.edit,
            enabled = !state.busy && !state.writeFrozen,
        ) { onRename(entry) },
    ) + if (isBackup) listOf(
        DesktopMenuAction(
            label = stringResource(Res.string.providers_restore_backup),
            icon = MonicaIcons.Action.history,
            enabled = restoreEnabled,
        ) { onRestore(entry) },
    ) else emptyList()

    val onActivate: () -> Unit = {
        if (!state.busy) {
            if (entry.directory) state.browse(entry.path)
            else if (isSync) state.previewSync(entry)
            else if (isKeePass) onOpenKeePass(entry.path)
            else state.downloadRemote(entry)
        }
    }

    val iconVector = when {
        entry.directory -> MonicaIcons.Action.folder
        isBackup -> MonicaIcons.Field.security
        isKeePass -> MonicaIcons.Field.key
        isSync -> MonicaIcons.Action.sync
        else -> MonicaIcons.Field.document
    }
    val iconContainer = when {
        entry.directory -> colors.primaryContainer
        isBackup || isSync -> colors.secondaryContainer
        isKeePass -> colors.tertiaryContainer
        else -> colors.surfaceContainerHigh
    }
    val iconTint = when {
        entry.directory -> colors.onPrimaryContainer
        isBackup || isSync -> colors.onSecondaryContainer
        isKeePass -> colors.onTertiaryContainer
        else -> colors.onSurfaceVariant
    }
    val detailText = if (entry.directory) stringResource(Res.string.providers_folder) else formatWebDavSize(entry.sizeBytes)
    var menuOpen by remember { mutableStateOf(false) }

    val rowShape = shape ?: RoundedCornerShape(0.dp)
    DesktopItemContextMenu(actions) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = rowShape,
            color = containerColor,
            border = border,
        ) {
            ListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .hoverable(interactions, enabled = !state.busy)
                    .rowMarker(interactions, enabled = !state.busy)
                    .desktopItemClickable(
                        onClick = onActivate,
                        onDoubleClick = onActivate,
                        enabled = !state.busy,
                        desktopInteractionSource = interactions,
                    ),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Surface(
                        modifier = Modifier.size(38.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = iconContainer,
                        contentColor = iconTint,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(iconVector, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    }
                },
                headlineContent = {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (entry.directory || isBackup) FontWeight.Medium else FontWeight.Normal,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = if (detailText.isNotEmpty()) {
                    {
                        Text(
                            text = detailText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else null,
                trailingContent = {
                    if (actions.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (wideRow && isBackup) {
                                DesktopTooltip(stringResource(Res.string.providers_restore_backup)) {
                                    IconButton(
                                        onClick = { onRestore(entry) },
                                        enabled = restoreEnabled,
                                    ) {
                                        Icon(
                                            imageVector = MonicaIcons.Action.history,
                                            contentDescription = stringResource(Res.string.providers_restore_backup),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(
                                        imageVector = MonicaIcons.Action.more,
                                        contentDescription = stringResource(Res.string.providers_actions),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                MonicaDropdownMenu(menuOpen, { menuOpen = false }) {
                                    actions.forEach { action ->
                                        MonicaDropdownMenuItem(
                                            text = { Text(action.label) },
                                            enabled = action.available,
                                            destructive = action.destructive,
                                            leadingIcon = action.icon?.let { vector -> { Icon(vector, null) } },
                                            onClick = { menuOpen = false; action.action() },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Icon(
                            imageVector = MonicaIcons.Navigation.forward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun WebDavEmptyDirectoryContent(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Surface(
            modifier = Modifier.size(48.dp),
            shape = RoundedCornerShape(14.dp),
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }
        Text(
            text = stringResource(Res.string.webdav_no_backups),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun WebDavConnectionContextCard(account: WebDavAccount, directory: WebDavPath) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesktopExpressive.pane,
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(Res.string.webdav_config),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
            )
            displayWebDavUri(account.endpoint)?.let { endpoint ->
                WebDavContextRow(
                    icon = MonicaIcons.Field.website,
                    label = stringResource(Res.string.providers_server),
                    value = endpoint.toString(),
                )
            }
            if (account.username.isNotBlank()) {
                WebDavContextRow(
                    icon = MonicaIcons.Field.account,
                    label = stringResource(Res.string.providers_account),
                    value = account.username,
                )
            }
            WebDavContextRow(
                icon = MonicaIcons.Action.folder,
                label = stringResource(Res.string.providers_folder),
                value = "/" + directory.value,
                monospace = true,
            )
        }
    }
}

@Composable
private fun WebDavContextRow(icon: ImageVector, label: String, value: String, monospace: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
            tint = colors.onSurfaceVariant,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = value,
                style = if (monospace) MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// Older or externally restored connection metadata may not have passed the current
// client's validation. The read-only summary must never show URL credentials or tokens.
private fun displayWebDavUri(endpoint: String?): URI? = endpoint?.let { value ->
    runCatching { URI(value.trim()) }.getOrNull()?.takeIf { uri ->
        (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
            uri.rawAuthority?.takeIf { it.isNotBlank() && '@' !in it } != null &&
            uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
    }
}

private fun formatWebDavHost(endpoint: String?): String? = displayWebDavUri(endpoint)?.rawAuthority

private fun formatWebDavEndpoint(account: WebDavAccount): String =
    listOfNotNull(displayWebDavUri(account.endpoint)?.toString()?.trimEnd('/'), account.username.trim().takeIf { it.isNotEmpty() })
        .joinToString(" · ")

internal fun formatWebDavSize(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return ""
    val kib = 1024L
    val mib = kib * 1024
    val gib = mib * 1024
    if (bytes < kib) return "$bytes B"
    val (unit, suffix) = when {
        bytes >= gib -> gib to "GB"
        bytes >= mib -> mib to "MB"
        else -> kib to "KB"
    }
    return "${bytes / unit}.${bytes % unit * 10 / unit} $suffix"
}

private fun validRemoteName(value: String) = value.isNotBlank() && value !in setOf(".", "..") && value.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ConnectionEditor(state: ProviderWorkspaceState, dialog: ConnectionDialog, onDismiss: () -> Unit) {
    val selectFile = dialog.mode == "local-open" && dialog.local == null
    var selection by remember(dialog) { mutableStateOf<LocalKeePassSelection?>(null) }
    val needsFile = selectFile && selection == null
    val reauth = dialog.mode.endsWith("reauth")
    val securityRecovery = dialog.mode == "bitwarden-security-reauth"
    fun authenticate(password: String, captcha: String?) {
        if (securityRecovery) state.recoverBitwardenAccountSecurity(password, captcha) else state.reauthenticateBitwarden(password, captcha)
    }
    var name by remember { mutableStateOf(dialog.local?.name ?: dialog.webDav?.name ?: if (dialog.mode == "remote-open") dialog.remotePath?.name.orEmpty() else "") }
    var server by remember { mutableStateOf(if (reauth) state.bitwardenView?.account?.vaultUrl.orEmpty() else dialog.webDav?.account?.endpoint ?: if (dialog.mode == "bitwarden") "https://vault.bitwarden.com" else "") }
    var account by remember { mutableStateOf(if (reauth) state.bitwardenView?.account?.email.orEmpty() else dialog.webDav?.account?.username.orEmpty()) }
    var password by remember { mutableStateOf(dialog.webDav?.account?.password.orEmpty()) }
    var keyFile by remember { mutableStateOf<com.monicapass.kmp.exchange.ExchangeFile?>(null) }
    var code by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf(0) }
    var allowHttp by remember { mutableStateOf(dialog.webDav?.account?.allowInsecureHttp ?: false) }
    var trust by remember { mutableStateOf(false) }
    var captcha by remember { mutableStateOf("") }
    var reauthInput by remember { mutableStateOf(TextFieldValue()) }
    var reveal by remember { mutableStateOf(false) }
    val policy = remember { VaultPasswordEnterPolicy() }
    DisposableEffect(Unit) { onDispose { keyFile?.bytes?.fill(0) } }
    val initialRevision = remember { state.navigationRevision }
    LaunchedEffect(state.navigationRevision, state.busy) { if (state.navigationRevision != initialRevision && !state.busy) onDismiss() }
    val kp = dialog.mode.contains("local") || dialog.mode.contains("remote")
    val create = dialog.mode.endsWith("create")
    val loginChallenge = state.challenge
    LaunchedEffect(loginChallenge?.pendingSessionId) {
        code = ""
        if (loginChallenge != null) { password = ""; reauthInput = TextFieldValue(); provider = loginChallenge.providers.firstOrNull() ?: 0 }
    }
    AlertDialog(
        onDismissRequest = { if (!state.busy || reauth) onDismiss() },
        shape = if (isDesktopUi && dialog.mode == "webdav") DesktopExpressive.dialog else AlertDialogDefaults.shape,
        title = { Text(if (kp) "KeePass" else if (dialog.mode == "webdav") "WebDAV" else "Bitwarden / Vaultwarden") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BitwardenSensitiveFocusEffect { password = ""; reauthInput = TextFieldValue(); code = ""; captcha = ""; reveal = false; state.cancelLogin() }
                if (selectFile) {
                    FilledTonalButton({ state.selectKeePassFile {
                        selection = it; password = ""; keyFile?.bytes?.fill(0); keyFile = null
                    } }, enabled = !state.busy, modifier = Modifier.testTag("provider-select-file")) {
                        Icon(MonicaIcons.Action.folder, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.import_data_select_file))
                    }
                }
                (selection?.location ?: dialog.local?.location ?: dialog.remotePath?.value)?.let { path ->
                    Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (create || dialog.mode == "webdav") ProviderInput(name, { name = it }, stringResource(Res.string.providers_name))
                if (dialog.mode == "bitwarden" && loginChallenge == null) {
                    val us = "https://vault.bitwarden.com"
                    val eu = "https://vault.bitwarden.eu"
                    var custom by remember { mutableStateOf("") }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((target, label) in listOf(us to Res.string.kmp_send_server_us, eu to Res.string.kmp_send_server_eu,
                            null to Res.string.kmp_send_server_self_hosted)) {
                            FilterChip(selected = if (target == null) server != us && server != eu else server == target,
                                onClick = {
                                    if (server != us && server != eu) custom = server
                                    val next = target ?: custom
                                    if (server != next) {
                                        server = next
                                        password = ""; captcha = ""; trust = false
                                    }
                                }, enabled = !state.busy, border = null, label = { Text(stringResource(label)) })
                        }
                    }
                }
                if (!kp) ProviderInput(server, {
                    if (server != it && dialog.mode == "bitwarden") { password = ""; captcha = "" }
                    server = it; trust = false
                }, stringResource(Res.string.providers_server), enabled = !state.busy && !reauth && loginChallenge == null)
                if (!kp) ProviderInput(account, { account = it }, stringResource(if (dialog.mode == "webdav") Res.string.webdav_username_optional else Res.string.providers_account), enabled = !reauth && loginChallenge == null)
                if (loginChallenge == null && !needsFile) {
                    if (reauth) MasterPasswordInput(reauthInput, { value, _ -> reauthInput = value }, stringResource(Res.string.providers_bitwarden_master_password), !state.busy,
                        reveal, { reveal = !reveal }, {
                            if (!state.busy && reauthInput.text.isNotBlank() && reauthInput.composition == null) {
                                authenticate(reauthInput.text, captcha.ifBlank { null }); reauthInput = TextFieldValue(); reveal = false
                            }
                        }, policy, Modifier.testTag("provider-reauth-password"))
                    else ProviderInput(password, { password = it }, stringResource(if (dialog.mode == "webdav") Res.string.webdav_password_optional else Res.string.providers_password), true)
                }
                if (kp && !needsFile) {
                    FilledTonalButton(
                        onClick = { state.chooseKeyFile { file -> keyFile?.bytes?.fill(0); keyFile = file } },
                        enabled = !state.busy,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(MonicaIcons.Field.key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(keyFile?.displayName ?: stringResource(Res.string.providers_key_file))
                    }
                }
                if (dialog.mode == "webdav") {
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(allowHttp, { allowHttp = it }); Text(stringResource(Res.string.providers_allow_http)) }
                    state.certificate?.let { cert ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Text(cert.host + "\n" + cert.fingerprintSha256, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(trust, { trust = it }); Text(stringResource(Res.string.providers_trust_certificate)) }
                    }
                }
                loginChallenge?.let { challenge ->
                    Text(stringResource(Res.string.providers_mfa), style = MaterialTheme.typography.titleSmall)
                    ProviderInput(code, { code = it }, stringResource(Res.string.providers_code))
                    challenge.providers.forEach { number ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(provider == number, { provider = number })
                            Text(stringResource(when (number) {
                                0 -> Res.string.providers_mfa_authenticator
                                1 -> Res.string.providers_mfa_email
                                com.monicapass.kmp.send.BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL -> Res.string.providers_mfa_new_device
                                else -> Res.string.providers_error_unsupported
                            }))
                        }
                    }
                    if (1 in challenge.providers) TextButton(onClick = state::emailTwoFactor, enabled = !state.busy) { Text(stringResource(Res.string.providers_email_code)) }
                }
                if (state.captchaSiteKey != null) {
                    Text(stringResource(Res.string.providers_captcha))
                    ProviderInput(captcha, { captcha = it }, stringResource(Res.string.providers_captcha_token))
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.problem?.let { Text(stringResource(if (it == ProviderProblem.AUTHENTICATION) Res.string.providers_error_auth else Res.string.providers_error_failed), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = !state.busy && !needsFile && (kp || (dialog.mode == "webdav" || account.isNotBlank()) && server.isNotBlank()) && (dialog.mode != "remote-create" || validRemoteName(name)) &&
                    (!reauth || loginChallenge != null || reauthInput.text.isNotBlank() && reauthInput.composition == null),
                shapes = ButtonDefaults.shapes(),
                onClick = {
                    val bytes = keyFile?.bytes?.copyOf()
                    when {
                        dialog.mode == "local-copy" -> state.copyKeePassForEditing(password, bytes)
                        dialog.mode == "local-open" && dialog.local != null -> state.openSavedKeePass(dialog.local, password, bytes)
                        selectFile -> state.openSelectedKeePass(checkNotNull(selection), password, bytes)
                        dialog.mode.startsWith("local") -> state.chooseKeePass(create, name, password, bytes)
                        dialog.mode.startsWith("remote") -> {
                            val path = if (create) dialog.remotePath!!.child(if (name.endsWith(".kdbx", true)) name else "$name.kdbx") else dialog.remotePath!!
                            state.openRemoteKeePass(path, password, create, name, bytes, dialog.remoteAccountId)
                        }
                        dialog.mode == "webdav" -> state.connectWebDav(name, WebDavAccount(server, account, password, allowHttp, dialog.webDav?.account?.trustedCertificateSha256), if (trust) state.certificate?.fingerprintSha256 else null)
                        loginChallenge != null -> state.submitTwoFactor(code, if (provider in loginChallenge.providers) provider else loginChallenge.providers.first())
                        reauth -> { authenticate(reauthInput.text, captcha.ifBlank { null }); reauthInput = TextFieldValue(); reveal = false }
                        else -> state.loginBitwarden(server, account, password, captcha.ifBlank { null })
                    }
                },
            ) { Text(stringResource(if (create) Res.string.providers_create else Res.string.providers_connect)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy || reauth) { Text(stringResource(Res.string.providers_cancel)) } },
    )
}
