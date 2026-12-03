package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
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
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.screens.MasterPasswordInput
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch

private data class ConnectionDialog(val mode: String, val local: SavedKeePassConnection? = null, val remotePath: WebDavPath? = null, val webDav: SavedWebDavConnection? = null)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProviderWorkspaceScreen(app: VaultAppState, modifier: Modifier = Modifier) {
    val state = app.providers
    fun closeWorkspace() {
        val fromSettings = state.settingsConnections != null
        state.hide()
        if (fromSettings && !state.visible) app.openSettingsPage(com.monicapass.kmp.ui.settings.SettingsPage.DATA.name)
    }
    if (state.cloud.visible) {
        CloudWorkspaceScreen(state.cloud, modifier, reduceAnimations = app.reduceAnimations, onLock = app::lock)
        return
    }
    if (state.mdbx.visible) {
        MdbxWorkspaceScreen(state.mdbx, modifier, reduceAnimations = app.reduceAnimations, app = app,
            onClose = { state.mdbx.hide(); if (state.settingsConnections == SettingsConnections.MDBX) closeWorkspace() })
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
            state.connections.localKeePass.singleOrNull { "keepass:${it.id}" == tile.key }?.let {
                connectionDialog = ConnectionDialog("local-open", local = it)
            }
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
    val noDialog = state.comparisonTarget == null && !historyReviewOpen && app.protectedSteamOnlineReview == null && !state.steamReplacementHistoryVisible && state.steamReplacementRecoveryReview == null && state.localSteamSources == null && state.nativeSteamCopy == null && !state.maintenanceVisible && state.syncReview == null && !state.searchVisible && connectionDialog == null && !groupDialog && !moveDialog && !attachmentRecoveryDialog && accountSecurityKind == null && !accountSecurityMenu
    val focused = LocalWindowInfo.current.isWindowFocused
    val resumed = LocalAppResumed.current
    DisposableEffect(state, state.page, state.activeKey, state.visible, editing, noDialog, state.bitwardenDetailId, focused, resumed) {
        val owner = if (resumed && focused && !editing && noDialog && state.visible && state.page == ProviderPage.BITWARDEN && state.bitwardenDetailId == null)
            state.beginBitwardenPageRefresh() else null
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
    accountSecurityKind?.let { kind -> BitwardenAccountSecurityDialog(state, kind) { accountSecurityKind = null } }
    fun reload() {
        if (state.page == ProviderPage.BITWARDEN) state.syncBitwarden()
        else if (state.page == ProviderPage.WEBDAV) state.browse(state.directory)
        else if (state.cloudNative) state.reopenCloud()
        else if (state.remoteKeePass) connectionDialog = ConnectionDialog("remote-open", remotePath = state.remotePath)
        else state.localConnection?.let { connectionDialog = ConnectionDialog("local-open", local = it) }
    }
    RegisterDesktopCommand(DesktopCommand.SEARCH, entryPage && !editing && noDialog) { searchRequest++ }
    LaunchedEffect(searchRequest) { if (searchRequest > 0 && entryPage && !editing) searchFocus.requestFocus() }
    RegisterDesktopCommand(DesktopCommand.REFRESH, state.page != ProviderPage.CONNECTIONS && !state.busy && !editing && noDialog) { reload() }
    RegisterDesktopCommand(DesktopCommand.SETTINGS, !state.busy && noDialog) { leave { state.hide(); app.selectDestination(VaultDestination.SETTINGS) } }
    RegisterDesktopCommand(DesktopCommand.CONNECTIONS, !state.busy && noDialog) { leave {
        if (state.settingsConnections != null) state.showSettingsConnections(SettingsConnections.ALL) else state.home()
    } }
    RegisterDesktopCommand(DesktopCommand.EDIT, entryPage && !editing && !state.busy && !state.writeFrozen && noDialog &&
        (state.keepassDetail?.entry?.let { it.writable && !it.recycled } == true || state.bitwardenDetail?.let { it.editable || it.protectedEditable } == true)) { editing = true }
    RegisterDesktopCommand(DesktopCommand.HISTORY, !editing && noDialog && !state.busy && state.keepassDetail?.entry?.historyCount?.let { it > 0 } == true) {
        state.keepassDetail?.let { detail -> detail.historyVersions.newestFirst().firstOrNull()?.let { version ->
            state.selectKeePassEntry(detail.entry.id, version.index) { historyIndex = version.index }
        } }
    }
    LaunchedEffect(state.createLoginTarget) {
        val target = state.createLoginTarget ?: return@LaunchedEffect
        state.consumeCreateLogin()
        if (target == state.activeKey && entryPage && noDialog && !state.busy && !state.writeFrozen) {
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
    Scaffold(modifier.testTag("provider-workspace"), topBar = {
        TopAppBar(title = { Column {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (state.activeName.isNotEmpty()) Text(state.activeName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } }, navigationIcon = {
            IconButton(onClick = { leave { closeWorkspace() } }, enabled = !state.busy) {
                Icon(MonicaIcons.Navigation.back, stringResource(if (state.settingsConnections == null) Res.string.providers_back_local else Res.string.back))
            }
        }, actions = {
            if (state.maintenanceAvailable) IconButton(onClick = { leave { state.openMaintenance() } }, enabled = !state.busy && noDialog,
                modifier = Modifier.testTag("maintenance-open")) { Icon(MonicaIcons.Action.history, stringResource(Res.string.kmp_maintenance_title)) }
            IconButton(onClick = { leave { state.searchConnectedVaults() } }, enabled = !state.busy && noDialog,
                modifier = Modifier.testTag("provider-search-open")) { Icon(MonicaIcons.Action.search, stringResource(Res.string.providers_search_all)) }
            if (state.page != ProviderPage.CONNECTIONS) IconButton(onClick = { leave { state.home() } }, enabled = !state.busy) { Icon(MonicaIcons.Action.folder, title) }
            IconButton(onClick = app::lock) { Icon(MonicaIcons.Navigation.passwords, stringResource(Res.string.providers_lock)) }
        })
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy || state.bitwardenRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("provider-progress"))
            if (state.bitwardenRefreshing) Text(stringResource(Res.string.providers_bitwarden_refreshing), Modifier.padding(horizontal = 16.dp).testTag("provider-sync-status"))
            if (state.page == ProviderPage.BITWARDEN && !editing) {
                BitwardenOutboxPanel(state)
                NativeWorkspaceTools(stringResource(Res.string.providers_account_security)) {
                    TextButton(onClick = { connectionDialog = ConnectionDialog(if (state.accountSecurityRecoveryAvailable) "bitwarden-security-reauth" else "bitwarden-reauth") },
                        enabled = !state.busy && state.bitwardenView?.account?.serverDeleted != true, modifier = Modifier.testTag("provider-reauthenticate")) {
                        Text(stringResource(if (state.accountSecurityRecoveryAvailable) Res.string.providers_account_recover else Res.string.providers_bitwarden_reauthenticate))
                    }
                    Box {
                        TextButton(onClick = { accountSecurityMenu = true }, enabled = !state.busy && state.accountSecurityAvailable, modifier = Modifier.testTag("provider-account-security")) { Text(stringResource(Res.string.providers_account_security)) }
                        DropdownMenu(accountSecurityMenu, { accountSecurityMenu = false }) {
                            BitwardenAccountSecurityKind.entries.forEach { kind -> MonicaDropdownMenuItem(text = { Text(stringResource(when (kind) {
                                BitwardenAccountSecurityKind.PASSWORD -> Res.string.providers_account_password
                                BitwardenAccountSecurityKind.KDF -> Res.string.providers_account_kdf
                                BitwardenAccountSecurityKind.DELETE -> Res.string.providers_account_delete
                            })) }, enabled = !state.busy && state.accountSecurityAvailable, onClick = { accountSecurityMenu = false; accountSecurityKind = kind }) }
                        }
                    }
                }
                if (state.accountSecurityExportAvailable) TextButton(onClick = state::exportBitwardenAccountRecovery, enabled = !state.busy,
                    modifier = Modifier.testTag("provider-account-export")) { Text(stringResource(Res.string.providers_account_export)) }
                if (!state.accountSecurityAvailable && !state.writeFrozen) Text(stringResource(Res.string.providers_account_unsupported), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            }
            state.problem?.let { error ->
                val resource = when (error) {
                    ProviderProblem.AUTHENTICATION -> Res.string.providers_error_auth
                    ProviderProblem.CONFLICT -> Res.string.providers_error_conflict
                    ProviderProblem.UNCERTAIN -> Res.string.providers_error_uncertain
                    ProviderProblem.READ_ONLY -> Res.string.providers_read_only
                    ProviderProblem.CERTIFICATE -> Res.string.providers_error_certificate
                    ProviderProblem.UNSUPPORTED -> Res.string.providers_error_unsupported
                    ProviderProblem.LOCAL_SAVE -> Res.string.providers_error_cache
                    ProviderProblem.FAILED -> Res.string.providers_error_failed
                }
                Text(stringResource(resource), Modifier.fillMaxWidth().padding(16.dp).testTag("provider-error"), color = MaterialTheme.colorScheme.error)
            }
            if (state.writeFrozen) Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (state.bitwardenView?.account?.serverDeleted == true) Res.string.providers_account_deleted_local
                        else if (state.accountSecurityRecord != null) Res.string.providers_account_paused else Res.string.providers_error_uncertain), Modifier.weight(1f))
                    if (state.activeKey in state.connections.pendingWebDavWrites) TextButton(onClick = state::acknowledgeReviewedWrites, enabled = !state.busy) { Text(stringResource(Res.string.providers_reviewed)) }
                    if (state.attachmentRecoveryAvailable) TextButton(onClick = {
                        if (state.attachmentRecoveryRequiresPassword) {
                            state.connections.pendingBitwardenAttachments[state.activeKey]?.let { state.selectBitwarden(it.cipherId) }
                            attachmentRecoveryDialog = true
                        } else state.recoverBitwardenAttachment()
                    }, enabled = !state.busy,
                        modifier = Modifier.testTag("provider-recover-attachment")) { Text(stringResource(Res.string.providers_recover_attachment)) }
                }
            }
            if (state.message) Text(stringResource(Res.string.providers_completed), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary)
            if (!editing) com.monicapass.kmp.ui.secondary.SteamReplacementHistoryEntries(state, Modifier.padding(12.dp), activeOnly = true)
            if (!editing) com.monicapass.kmp.ui.secondary.SteamReplacementRecoveryEntries(state, Modifier.padding(12.dp), activeOnly = true)
            if (state.page == ProviderPage.KEEPASS && !editing) NativeWorkspaceTools(stringResource(Res.string.workspace_database_tools)) {
                KeePassComparisonAction(state)
                KeePassWorkspaceProperties(state)
                if (!state.busy && state.localConnection != null) {
                    TextButton(onClick = state::exportLocalKeePass) { Text(stringResource(Res.string.providers_export_keepass)) }
                    if (state.editableKeePassCopyAvailable) TextButton(onClick = { connectionDialog = ConnectionDialog("local-copy", local = state.localConnection) }) {
                        Text(stringResource(Res.string.providers_copy_keepass))
                    }
                }
                TextButton(onClick = state::chooseLocalSteam,
                    enabled = !state.busy && !state.writeFrozen && !state.trash && state.keepassWorkspace?.writable == true,
                    modifier = Modifier.testTag("keepass-copy-steam-in")) { Text(stringResource(Res.string.keepass_pc_copy_steam_in)) }
            }
            if (state.page == ProviderPage.KEEPASS && !editing && state.editableKeePassCopyAvailable)
                Text(stringResource(Res.string.providers_saf_read_only), Modifier.padding(horizontal = 16.dp))
            when (state.page) {
                ProviderPage.CONNECTIONS -> ConnectionsPane(state, { connectionDialog = it }, Modifier.weight(1f))
                ProviderPage.WEBDAV -> WebDavPane(state, onOpen = { connectionDialog = ConnectionDialog("remote-open", remotePath = it) },
                    onCreate = { connectionDialog = ConnectionDialog("remote-create", remotePath = state.directory) }, Modifier.weight(1f))
                ProviderPage.KEEPASS, ProviderPage.BITWARDEN -> {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val wide = maxWidth >= 900.dp
                        Row(Modifier.fillMaxSize()) {
                            if (wide || !editing) {
                                Column(if (wide) Modifier.width(360.dp).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight()) {
                                    OutlinedTextField(state.query, { state.query = it }, Modifier.fillMaxWidth().padding(12.dp).testTag("provider-search").focusRequester(searchFocus), singleLine = true,
                                        label = { Text(stringResource(Res.string.providers_search)) }, shape = MaterialTheme.shapes.extraLarge,
                                        leadingIcon = { Icon(MonicaIcons.Action.search, null) })
                                    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(onClick = { leave { state.clearDetail(); editing = true } }, enabled = !state.busy && !state.writeFrozen,
                                            modifier = Modifier.testTag("provider-new")) { Icon(MonicaIcons.Action.add, null); Text(newLabel) }
                                        DesktopTooltip(stringResource(Res.string.providers_reload) + " · F5") {
                                            IconButton(onClick = { reload() }, enabled = !state.busy && !editing, modifier = Modifier.testTag("provider-reload")) { Icon(MonicaIcons.Action.sync, stringResource(Res.string.providers_reload)) }
                                        }
                                    }
                                    ScopePicker(state)
                                    ProviderEntryList(state, onEdit = { id -> leave {
                                        if (state.page == ProviderPage.KEEPASS) state.selectKeePassEntry(id, onSelected = { editing = true }) else { state.selectBitwarden(id); editing = true }
                                    } }, onSelect = { id -> leave {
                                        historyIndex = null
                                        if (state.page == ProviderPage.KEEPASS) state.selectKeePassEntry(id) else state.selectBitwarden(id)
                                    } }, Modifier.weight(1f))
                                    TextButton(onClick = { groupDialog = true }, enabled = !state.busy && !state.writeFrozen) { Text(stringResource(Res.string.providers_new_folder)) }
                                }
                            }
                            if (wide) VerticalDivider()
                            if (wide || editing) {
                                Column(Modifier.weight(1f).fillMaxHeight().padding(20.dp)) {
                                    if (editing) {
                                        NativeEntryEditor(app, onCancel = { leave { editing = false } }, onSaved = { editing = false })
                                    } else ProviderEntryDetail(state, historyIndex, onEdit = { editing = true }, onMove = { moveDialog = true },
                                        onHistoryReview = { historyReviewOpen = it }, onHistorySaved = { historyIndex = null },
                                        onHistory = { index -> state.keepassDetail?.entry?.id?.let { state.selectKeePassEntry(it, index) { historyIndex = index } } },
                                        onSteam = if (app.steamOnlineAvailable) ({ app.openNativeSteamSource(state.nativeSteamSource()) }) else null,
                                        onProtectedSteam = if (app.steamOnlineAvailable) app::beginProtectedSteamOnline else null)
                                }
                            }
                            if (!wide && !editing && (state.keepassDetail != null || state.bitwardenDetail != null)) {
                                // Compact detail replaces the list inside an independently dismissible dialog.
                                AlertDialog(onDismissRequest = { state.clearDetail() }, confirmButton = { TextButton(onClick = { state.clearDetail() }) { Text(stringResource(Res.string.providers_close)) } },
                                    text = { Column(Modifier.heightIn(max = 520.dp)) {
                                        ProviderEntryDetail(state, historyIndex, onEdit = { editing = true }, onMove = { moveDialog = true },
                                            onHistoryReview = { historyReviewOpen = it }, onHistorySaved = { historyIndex = null },
                                        onHistory = { index -> state.keepassDetail?.entry?.id?.let { state.selectKeePassEntry(it, index) { historyIndex = index } } },
                                            onSteam = if (app.steamOnlineAvailable) ({ app.openNativeSteamSource(state.nativeSteamSource()) }) else null,
                                            onProtectedSteam = if (app.steamOnlineAvailable) app::beginProtectedSteamOnline else null)
                                    } })
                            }
                        }
                    }
                }
            }
        }
    }
    VaultMaintenanceDialogs(state)
    if (state.searchVisible) ConnectedVaultSearch(app, onSource = { source ->
        state.clearSearch()
        when (source.kind) {
            ProviderSearchKind.KEEPASS -> state.connections.localKeePass.firstOrNull { "keepass:${it.id}" == source.sourceId }
                ?.let { connectionDialog = ConnectionDialog("local-open", local = it) }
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
    if (moveDialog) AlertDialog(onDismissRequest = { moveDialog = false }, title = { Text(stringResource(Res.string.providers_move)) },
        confirmButton = { TextButton(onClick = { moveDialog = false }) { Text(stringResource(Res.string.providers_cancel)) } },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            if (state.page == ProviderPage.KEEPASS) state.keepassWorkspace?.groups?.filter { !it.recycled }?.forEach { group ->
                TextButton(onClick = { state.keepassDetail?.entry?.id?.let { id -> state.mutateKeePass({ it.moveEntry(id, group.id) }, onSaved = { moveDialog = false }) } }, enabled = !state.busy) { Text(group.name) }
            } else state.bitwardenView?.folders?.forEach { folder ->
                TextButton(onClick = { state.bitwardenDetail?.let { detail -> state.mutateBitwarden({ service, account -> service.saveCipher(account, detail.draft().copy(folderId = folder.id), detail.revisionDate) }, { moveDialog = false }) } }, enabled = !state.busy) { Text(folder.name) }
            }
        } })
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
            (text.isBlank() || listOf(result.title, result.username, result.website, result.sourceName).any { it.contains(text.trim(), true) })
    }
    AlertDialog(onDismissRequest = state::clearSearch,
        title = { Text(stringResource(Res.string.providers_search_all)) },
        confirmButton = { TextButton(onClick = state::clearSearch) { Text(stringResource(Res.string.providers_close)) } },
        text = { Column(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            OutlinedTextField(text, { text = it.take(256) }, singleLine = true,
                label = { Text(stringResource(Res.string.search)) },
                modifier = Modifier.fillMaxWidth().testTag("provider-search-all"))
            Box {
                TextButton(onClick = { expanded = true }, modifier = Modifier.testTag("provider-search-source")) {
                    Text(sources.firstOrNull { it.first to it.second == source }?.third ?: stringResource(Res.string.providers_all))
                }
                MonicaDropdownMenu(expanded, { expanded = false }) {
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_all)) }, selected = source == null,
                        onClick = { source = null; expanded = false })
                    sources.forEach { value -> MonicaDropdownMenuItem(text = { Text(value.third) }, selected = source == value.first to value.second,
                        onClick = { source = value.first to value.second; expanded = false }) }
                }
            }
            if (state.searchBusy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("provider-search-progress"))
            if (state.searchComplete && results.isEmpty()) Text(stringResource(Res.string.providers_search_empty), modifier = Modifier.padding(vertical = 12.dp))
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.identity }) { result ->
                    ProviderRow(result.title, listOf(result.sourceName.ifBlank { localName }, result.username, result.website).filter(String::isNotBlank).joinToString(" · "),
                        MonicaIcons.Navigation.passwords, onOpen = { state.openSearchResult(result, app::openLocalSearchResult, {}) })
                }
                items(state.searchSources.filter { source == null || source == it.kind to it.sourceId }, key = { "issue:${it.kind}:${it.sourceId}" }) { issue ->
                    ProviderRow(issue.name, stringResource(when (issue.issue) {
                        ProviderSearchIssue.LOCKED -> Res.string.providers_search_locked
                        ProviderSearchIssue.UNAVAILABLE -> Res.string.providers_search_unavailable
                        ProviderSearchIssue.REAUTHENTICATE -> Res.string.providers_search_reauthenticate
                        ProviderSearchIssue.PROTECTED -> Res.string.providers_search_protected
                    }), MonicaIcons.Navigation.passwords, onOpen = { onSource(issue) })
                }
            }
        } })
}

@Composable
private fun ConnectionsPane(state: ProviderWorkspaceState, open: (ConnectionDialog) -> Unit, modifier: Modifier) {
    val section = state.settingsConnections
    val all = section == null || section == SettingsConnections.ALL
    val keepass = all || section == SettingsConnections.KEEPASS
    val bitwarden = all || section == SettingsConnections.BITWARDEN
    val webDav = all || section == SettingsConnections.WEBDAV
    var draftAccount by remember { mutableStateOf<String?>(null) }
    draftAccount?.let { id ->
        state.connections.bitwarden.singleOrNull { it.account.providerIdentity() == id }?.let { saved ->
            BitwardenClosedLoginDialog(state, saved) { draftAccount = null }
        }
    }
    LazyColumn(modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        if (all) item { Text(stringResource(Res.string.providers_intro), style = MaterialTheme.typography.headlineSmall) }
        if (all) item { Text(stringResource(Res.string.providers_cache_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (keepass) item { ProviderRow("KeePass", stringResource(Res.string.providers_keepass_intro), MonicaIcons.Action.generate, onOpen = { open(ConnectionDialog("local-open")) }) }
        if (all && state.mdbx.available) item { ProviderRow("MDBX", stringResource(Res.string.mdbx_pc_intro), MonicaIcons.Action.folder, onOpen = state.mdbx::show) }
        if (all && state.cloud.available) item { ProviderRow(stringResource(Res.string.cloud_title), stringResource(Res.string.cloud_intro), MonicaIcons.Action.folder, onOpen = state.cloud::show) }
        if (webDav) item { ProviderRow("WebDAV", stringResource(Res.string.providers_webdav_intro), MonicaIcons.Action.folder, onOpen = { open(ConnectionDialog("webdav")) }) }
        if (bitwarden) item { ProviderRow("Bitwarden / Vaultwarden", stringResource(Res.string.providers_bitwarden_intro), MonicaIcons.Navigation.authenticator, onOpen = { open(ConnectionDialog("bitwarden")) }) }
        if (keepass) item { FilledTonalButton(onClick = { open(ConnectionDialog("local-create")) }, enabled = !state.busy) { Text(stringResource(Res.string.providers_create_keepass)) } }
        item { Text(stringResource(Res.string.providers_saved), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp)) }
        if (all) items(state.connections.cloudLibraries, key = { "cloud:${it.key.identity}" }) { value ->
            ProviderRow(value.name, value.description.ifBlank { stringResource(Res.string.cloud_title) }, MonicaIcons.Action.generate,
                actions = listOf(
                    DesktopMenuAction(stringResource(Res.string.providers_open), shortcut = DesktopMenuShortcut.OPEN, enabled = !state.busy) { state.cloud.showLibrary(value.key) },
                    DesktopMenuAction(stringResource(Res.string.providers_edit_connection), MonicaIcons.Action.edit, enabled = !state.busy) { state.cloud.showLibrary(value.key, forceCredentials = true) },
                    DesktopMenuAction(stringResource(Res.string.providers_forget), MonicaIcons.Action.linkOff, enabled = !state.busy) { state.cloud.showForgetLibrary(value.key) }),
                onOpen = { state.cloud.showLibrary(value.key) })
        }
        if (keepass) items(state.connections.localKeePass, key = { "kp:${it.id}" }) { value ->
            ProviderRow(value.name, "KeePass", MonicaIcons.Action.generate, actions = connectionActions(state, "keepass:${value.id}"), onOpen = { open(ConnectionDialog("local-open", local = value)) })
        }
        if (webDav) items(state.connections.webDav, key = { "dav:${it.id}" }) { value ->
            ProviderRow(value.name, "WebDAV", MonicaIcons.Action.folder, actions = connectionActions(state, "webdav:${value.id}") +
                DesktopMenuAction(stringResource(Res.string.providers_edit_connection), MonicaIcons.Action.edit, enabled = !state.busy) { open(ConnectionDialog("webdav", webDav = value)) }, onOpen = { state.openWebDav(value) })
        }
        if (bitwarden) items(state.connections.bitwarden, key = { "bw:${it.account.providerIdentity()}" }) { value ->
            ProviderRow(value.account.email, value.account.vaultUrl, MonicaIcons.Navigation.authenticator,
                actions = connectionActions(state, "bitwarden:${value.account.providerIdentity()}") +
                        if (state.bitwardenQueueAvailable) listOf(DesktopMenuAction(stringResource(Res.string.bw_outbox_login),
                            enabled = !state.busy && !value.account.serverDeleted && !value.account.requiresReconciliation &&
                                value.account.securityOperationId == null && "bitwarden:${value.account.providerIdentity()}" !in state.connections.pendingWrites) {
                            draftAccount = value.account.providerIdentity()
                        }) else emptyList(), onOpen = { state.openBitwarden(value) })
        }
    }
}

@Composable
private fun connectionActions(state: ProviderWorkspaceState, key: String) = listOf(
    DesktopMenuAction(stringResource(Res.string.providers_forget), MonicaIcons.Action.linkOff, enabled = !state.busy && key !in state.connections.pendingWrites) { state.forget(key) })

@Composable
private fun ProviderRow(title: String, detail: String, icon: ImageVector, actions: List<DesktopMenuAction> = emptyList(), onOpen: () -> Unit) {
    DesktopItemContextMenu(actions) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().desktopItemClickable(onClick = onOpen, onDoubleClick = onOpen)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) { Icon(icon, null, Modifier.padding(12.dp)) }
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (actions.isNotEmpty()) {
                    var menu by remember { mutableStateOf(false) }
                    Box { IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.providers_actions)) }
                        MonicaDropdownMenu(menu, { menu = false }) { actions.forEach { action -> MonicaDropdownMenuItem(text = { Text(action.label) },
                            enabled = action.available, destructive = action.destructive, leadingIcon = action.icon?.let { vector -> { Icon(vector, null) } }, onClick = { menu = false; action.action() }) } }
                    }
                } else Icon(MonicaIcons.Navigation.forward, null)
            }
        }
    }
}

@Composable
private fun ScopePicker(state: ProviderWorkspaceState) {
    var expanded by remember { mutableStateOf(false) }
    val groups = if (state.page == ProviderPage.KEEPASS) state.keepassWorkspace?.groups?.filter { !it.recycled }?.map { it.id to it.name }.orEmpty()
        else state.bitwardenView?.folders?.map { it.id to it.name }.orEmpty()
    Box(Modifier.padding(12.dp)) {
        TextButton(onClick = { expanded = true }) { Icon(MonicaIcons.Action.folder, null); Text(if (state.trash) stringResource(Res.string.providers_trash) else
            groups.firstOrNull { it.first == state.selectedGroup }?.second ?: stringResource(Res.string.providers_all)) }
        MonicaDropdownMenu(expanded, { expanded = false }) {
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_all)) }, selected = !state.trash && state.selectedGroup == null, onClick = { state.selectedGroup = null; state.trash = false; expanded = false })
            groups.forEach { (id, name) -> MonicaDropdownMenuItem(text = { Text(name) }, selected = !state.trash && state.selectedGroup == id, onClick = { state.selectedGroup = id; state.trash = false; expanded = false }) }
            HorizontalDivider()
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.providers_trash)) }, selected = state.trash, onClick = { state.trash = true; state.selectedGroup = null; expanded = false })
        }
    }
}

@Composable
private fun ProviderEntryList(state: ProviderWorkspaceState, onEdit: (String) -> Unit, onSelect: (String) -> Unit, modifier: Modifier) {
    val edit = stringResource(Res.string.providers_edit)
    val open = stringResource(Res.string.providers_open)
    val keepassEntries = state.keepassWorkspace?.entries.orEmpty().filter { it.recycled == state.trash && (state.selectedGroup == null || it.groupId == state.selectedGroup) &&
        (it.title.contains(state.query, true) || it.userName.contains(state.query, true) || it.url.contains(state.query, true)) }
    val bitwardenEntries = state.bitwardenView?.ciphers.orEmpty().filter { (it.deletedDate != null) == state.trash && (state.selectedGroup == null || it.folderId == state.selectedGroup) &&
        (it.name.contains(state.query, true) || it.values["username"].orEmpty().contains(state.query, true)) }
    val ids = if (state.page == ProviderPage.KEEPASS) keepassEntries.map { it.id } else bitwardenEntries.map { it.id }
    var active by remember(state.activeKey, state.page) { mutableStateOf<String?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(modifier.padding(horizontal = 12.dp).testTag("provider-entry-list")
        .desktopListKeyboardNavigation(ids, active, onActiveChange = { id -> active = id
            scope.launch { val index = ids.indexOf(id); if (index >= 0) listState.animateScrollToItem(index) } },
            onOpen = { id -> if (!state.busy) onSelect(id) }, onEdit = { id ->
                val writable = if (state.page == ProviderPage.KEEPASS) keepassEntries.any { it.id == id && it.writable && !it.recycled }
                    else bitwardenEntries.any { it.id == id && it.editable }
                if (writable && !state.busy && !state.writeFrozen) onEdit(id)
            }), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.page == ProviderPage.KEEPASS) {
            items(keepassEntries, key = { it.id }) { entry ->
                ProviderRow(entry.title, entry.userName, MonicaIcons.Action.generate, actions = listOf(
                    DesktopMenuAction(open, MonicaIcons.Navigation.forward, shortcut = DesktopMenuShortcut.OPEN) { onSelect(entry.id) },
                    DesktopMenuAction(edit, MonicaIcons.Action.edit, shortcut = DesktopMenuShortcut.EDIT, enabled = entry.writable && !entry.recycled && !state.busy && !state.writeFrozen) { onEdit(entry.id) }), onOpen = { onSelect(entry.id) })
            }
        } else items(bitwardenEntries, key = { it.id }) { entry ->
            ProviderRow(entry.name.ifBlank { stringResource(Res.string.providers_retained_item) },
                if (entry.name.isBlank()) bitwardenReadOnlyLabel(entry) else entry.values["username"].orEmpty(), MonicaIcons.Navigation.authenticator, actions = listOf(
                DesktopMenuAction(open, MonicaIcons.Navigation.forward, shortcut = DesktopMenuShortcut.OPEN) { onSelect(entry.id) },
                DesktopMenuAction(edit, MonicaIcons.Action.edit, shortcut = DesktopMenuShortcut.EDIT, enabled = entry.editable && !state.busy && !state.writeFrozen) { onEdit(entry.id) }), onOpen = { onSelect(entry.id) })
        }
    }
}

@Composable
private fun NativeEntryEditor(app: VaultAppState, onCancel: () -> Unit, onSaved: () -> Unit) {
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
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.providers_edit), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onCancel, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) }
            Button(onClick = save, enabled = saveAllowed, modifier = Modifier.testTag("provider-save")) { Text(stringResource(Res.string.providers_save)) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.page == ProviderPage.BITWARDEN && bw == null) {
                var expanded by remember { mutableStateOf(false) }
                Box { TextButton(onClick = { expanded = true }, modifier = Modifier.testTag("provider-item-type")) { Text(bitwardenTypeLabel(itemType)) }
                    MonicaDropdownMenu(expanded, { expanded = false }) { (1..5).forEach { type ->
                        MonicaDropdownMenuItem(text = { Text(bitwardenTypeLabel(type)) }, selected = itemType == type, onClick = {
                            itemType = type; fields = bitwardenTypeFields(type); uris = emptyList(); expanded = false
                        })
                    } }
                }
            }
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().testTag("provider-entry-title"), label = { Text(stringResource(Res.string.providers_name)) }, singleLine = true)
            fields.filterKeys { it != "Title" }.forEach { (name, value) ->
                val hidden = kp?.fields?.firstOrNull { it.name == name }?.protected == true || sensitiveNativeField(name)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ProviderInput(value, { fields = fields + (name to it) }, nativeFieldLabel(name), hidden) }
                    if (state.page == ProviderPage.KEEPASS && name !in setOf("UserName", "Password", "URL", "Notes")) IconButton(onClick = { fields = fields - name }) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.providers_remove_field)) }
                }
            }
            if (state.page == ProviderPage.BITWARDEN) {
                OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.providers_notes)) }, minLines = 3)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(favorite, { favorite = it }); Text(stringResource(Res.string.providers_favorite)) }
                if (itemType == 1) {
                    uris.forEachIndexed { index, uri -> ProviderInput(uri.uri, { value -> uris = uris.mapIndexed { i, old -> if (i == index) old.copy(uri = value) else old } }, stringResource(Res.string.providers_url)) }
                    TextButton(onClick = { uris = uris + BitwardenVaultUri("") }) { Text(stringResource(Res.string.providers_add_url)) }
                }
                customFields.forEachIndexed { index, field ->
                    if (field.type == 3) ProviderValue(field.name, field.value, true)
                    else ProviderInput(field.value, { value -> customFields = customFields.mapIndexed { i, old -> if (i == index) old.copy(value = value) else old } }, field.name, field.type == 1)
                }
            }
            if (state.page == ProviderPage.KEEPASS) KeePassEntryOptionsEditor(options, { options = it }, tags, { tags = it }, state.keepassWorkspace)
            TextButton(onClick = { newField = true }) { Text(stringResource(Res.string.providers_add_field)) }
            Text(stringResource(Res.string.providers_preserve_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (newField) NameDialog(Res.string.providers_add_field, state.busy, { newField = false }) { name ->
        if (state.page == ProviderPage.BITWARDEN) { customFields = customFields + BitwardenVaultCustomField(name, ""); newField = false }
        else if (name !in fields && name.isNotBlank()) { fields = fields + (name to ""); newField = false }
    }
}

@Composable
private fun ProviderEntryDetail(state: ProviderWorkspaceState, historyIndex: Int?, onEdit: () -> Unit, onMove: () -> Unit, onHistory: (Int?) -> Unit,
    onSteam: (() -> Unit)? = null, onProtectedSteam: (() -> Unit)? = null, onHistoryReview: (Boolean) -> Unit = {}, onHistorySaved: () -> Unit = {}) {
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
        AlertDialog(onDismissRequest = state::clearProtectedSteamGuard,
            title = { Text(stringResource(Res.string.pc_steam_protected_title)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BitwardenSensitiveFocusEffect { state.cancelProtectedOperation() }
                Text(guard.title, style = MaterialTheme.typography.titleMedium)
                Text(guard.accountName)
                Text(guard.code, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.testTag("bitwarden-steam-protected-code"))
                Text(stringResource(Res.string.pc_steam_protected_expiry))
            } },
            confirmButton = { TextButton(onClick = { state.clearProtectedSteamGuard(); steamCopy = true; steamPassword = true },
                modifier = Modifier.testTag("bitwarden-steam-protected-copy")) { Text(stringResource(Res.string.pc_steam_protected_copy)) } },
            dismissButton = { TextButton(onClick = state::clearProtectedSteamGuard,
                modifier = Modifier.testTag("bitwarden-steam-protected-close")) { Text(stringResource(Res.string.close)) } })
    }
    if (verification) BitwardenProtectedConfirmation(state) { verification = false; state.clearProtectedDetail() }
    if (state.protectedAttachmentReady) BitwardenProtectedConfirmation(state,
        operationLabel = stringResource(Res.string.providers_add_attachment),
        onConfirm = { password -> state.uploadProtectedBitwardenAttachment(password) },
        onDismiss = state::cancelProtectedOperation)
    protectedAction?.let { action -> BitwardenProtectedConfirmation(state,
        onDismiss = { protectedAction = null; state.cancelProtectedOperation() },
        operationLabel = stringResource(when (action) {
            is BitwardenProtectedAction.Download -> Res.string.providers_download
            is BitwardenProtectedAction.DeleteAttachment -> Res.string.providers_remove_attachment
            BitwardenProtectedAction.Restore -> Res.string.providers_restore
            else -> Res.string.providers_trash
        }), onConfirm = { password -> state.performProtectedBitwarden(action, password) { protectedAction = null } }) }
    if (kp == null && bw == null) { Text(stringResource(Res.string.providers_select_entry), style = MaterialTheme.typography.titleMedium); return }
    val editable = !state.busy && !state.writeFrozen && historyIndex == null && (kp?.entry?.writable ?: (bw?.editable == true || bw?.protectedEditable == true))
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val itemActions: @Composable () -> Unit = {
        FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onEdit, enabled = editable) { Text(stringResource(Res.string.providers_edit)) }
            TextButton(onClick = onMove, enabled = editable) { Text(stringResource(Res.string.providers_move)) }
            TextButton(onClick = {
                if (kp != null) state.mutateKeePass({ if (kp.entry.recycled) it.restoreEntry(kp.entry.id) else it.trashEntry(kp.entry.id) }, clearDetail = true)
                else if (bw != null) {
                    if (bw.reprompt == 1) protectedAction = if (bw.deletedDate != null) BitwardenProtectedAction.Restore else BitwardenProtectedAction.Trash
                    else state.mutateBitwarden({ service, account -> if (bw.deletedDate != null) service.restoreCipher(account, bw.id, bw.revisionDate) else service.trashCipher(account, bw.id, bw.revisionDate) })
                }
            }, enabled = !state.busy && !state.writeFrozen && historyIndex == null && (kp?.entry?.writable ?: (bw?.readOnlyReason == null || bw?.readOnlyReason == BitwardenVaultReadOnlyReason.TRASHED || bw?.protectedEditable == true || bw?.readOnlyReason == BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED && bw.deletedDate != null))) {
                Text(stringResource(if (kp?.entry?.recycled == true || bw?.deletedDate != null) Res.string.providers_restore else Res.string.providers_trash))
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(kp?.entry?.title ?: bw?.name?.ifBlank { stringResource(Res.string.providers_retained_item) }.orEmpty(), style = MaterialTheme.typography.headlineSmall)
            if (!desktop) itemActions()
            if (!editable) Text(if (bw != null) bitwardenReadOnlyLabel(bw) else stringResource(Res.string.providers_read_only), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (kp != null && historyIndex == null && state.nativeSteamCopyAvailable) OutlinedButton(
                onClick = state::reviewNativeSteam, enabled = !state.busy,
                modifier = Modifier.testTag("keepass-copy-steam-out")) { Text(stringResource(Res.string.keepass_pc_copy_steam_out)) }
            if (kp != null && historyIndex == null && state.nativeSteamCopyAvailable && onSteam != null) OutlinedButton(
                onClick = onSteam, enabled = !state.busy, modifier = Modifier.testTag("keepass-steam-online-source")) {
                Text(stringResource(Res.string.pc_steam_native_open))
            }
            if (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.readable(bw) &&
                state.nativeSteamSourceName != null && onSteam != null) OutlinedButton(
                onClick = onSteam, enabled = !state.busy, modifier = Modifier.testTag("bitwarden-steam-online-source")) {
                Text(stringResource(Res.string.pc_steam_native_open))
            }
            if (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(bw)) OutlinedButton(
                onClick = { state.clearProtectedSteamGuard(); steamCopy = false; steamPassword = true }, enabled = !state.busy,
                modifier = Modifier.testTag("bitwarden-steam-protected-open")) { Text(stringResource(Res.string.pc_steam_protected_open)) }
            if (bw != null && com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(bw) && onProtectedSteam != null) OutlinedButton(
                onClick = onProtectedSteam, enabled = !state.busy, modifier = Modifier.testTag("bitwarden-steam-protected-online")) {
                Text(stringResource(Res.string.pc_steam_online_read_open))
            }
            if (bw?.readOnlyReason == BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED) {
                if (state.bitwardenView?.account?.passwordVerification == null) Text(stringResource(Res.string.providers_bitwarden_verification_missing))
                else FilledTonalButton(onClick = { verification = true }, enabled = !state.busy, modifier = Modifier.testTag("provider-verify-protected")) {
                    Text(stringResource(Res.string.providers_bitwarden_verify))
                }
            }
            if (kp != null) key(kp.entry.id, kp.sourceRevision, historyIndex) {
                kp.fields.forEach { field -> key(field.name) { KeePassNativeFieldValue(field) } }
            }
            if (bw != null) {
                bw.values.forEach { (name, value) -> ProviderValue(nativeFieldLabel(name), value, sensitiveNativeField(name)) }
                bw.customFields.forEach { ProviderValue(it.name, it.value, it.type == 1) }
                bw.uris.forEach { ProviderValue(stringResource(Res.string.providers_url), it.uri, false) }
                ProviderValue(stringResource(Res.string.providers_notes), bw.notes, false)
            }
            HorizontalDivider()
            Text(stringResource(Res.string.providers_attachments), style = MaterialTheme.typography.titleMedium)
            kp?.attachments?.forEach { attachment ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(attachment.name, Modifier.weight(1f))
                    IconButton(onClick = { state.downloadKeePassAttachment(kp.entry.id, attachment.name, historyIndex) }, enabled = !state.busy) { Icon(MonicaIcons.Action.importFile, stringResource(Res.string.providers_download)) }
                    IconButton(onClick = { state.mutateKeePass({ it.removeAttachment(kp.entry.id, attachment.name) }) }, enabled = editable) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.providers_remove_attachment)) }
                }
            }
            bw?.attachments?.forEach { attachment ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(attachment.fileName, Modifier.weight(1f))
                    IconButton(onClick = {
                        if (bw.reprompt == 1) protectedAction = BitwardenProtectedAction.Download(attachment.id) else state.downloadBitwardenAttachment(bw.id, attachment)
                    }, enabled = !state.busy && (bw.reprompt == 0 || bw.readOnlyReason == BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED)) { Icon(MonicaIcons.Action.importFile, stringResource(Res.string.providers_download)) }
                    IconButton(onClick = {
                        if (bw.reprompt == 1) protectedAction = BitwardenProtectedAction.DeleteAttachment(attachment.id)
                        else state.mutateBitwarden({ service, account -> service.deleteAttachment(account, bw.id, bw.revisionDate, attachment.id) })
                    }, enabled = editable) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.providers_remove_attachment)) }
                }
            }
            TextButton(onClick = {
                if (kp != null) state.addKeePassAttachment(kp.entry.id)
                else bw?.let { if (it.reprompt == 1) state.prepareProtectedBitwardenAttachment(it.id, it.revisionDate) else state.addBitwardenAttachment(it.id, it.revisionDate) }
            }, enabled = editable, modifier = Modifier.testTag("provider-add-attachment")) { Text(stringResource(Res.string.providers_add_attachment)) }
            if (kp != null && kp.historyVersions.isNotEmpty()) key(state.activeKey) {
                KeePassHistorySection(kp, historyIndex, state.busy,
                    writable = state.keepassWorkspace?.writable == true && !state.writeFrozen && !kp.entry.recycled,
                    onPreview = onHistory, onReviewVisible = onHistoryReview,
                    onApply = { index, revision, delete, done ->
                        state.applyKeePassHistory(kp.entry.id, index, revision, delete) { done(); onHistorySaved() }
                    })
            }
        }
        if (desktop) Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { itemActions() }
    }
}

@Composable
internal fun BitwardenProtectedConfirmation(state: ProviderWorkspaceState, operationLabel: String? = null, onConfirm: ((String) -> Unit)? = null,
    operationNote: String? = null, title: String? = null, onDismiss: () -> Unit) {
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
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title ?: stringResource(Res.string.providers_bitwarden_verify)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BitwardenSensitiveFocusEffect { input = TextFieldValue(); reveal = false; onDismiss() }
            Text(state.bitwardenView?.account?.email.orEmpty())
            if (operationLabel != null) { Text(operationLabel); Text(operationNote ?: stringResource(Res.string.providers_operation_confirmation)) }
            else Text(stringResource(Res.string.providers_bitwarden_password_required))
            MasterPasswordInput(input, { value, _ -> input = value }, stringResource(Res.string.providers_bitwarden_master_password), !state.busy,
                reveal, { reveal = !reveal }, ::submit, policy, Modifier.testTag("provider-protected-password"))
            if (state.problem != null) Text(stringResource(Res.string.providers_error_auth), color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = { TextButton(onClick = ::submit, enabled = !state.busy && input.text.isNotBlank() && input.composition == null,
            modifier = Modifier.testTag("provider-protected-submit")) { Text(stringResource(Res.string.confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("provider-protected-cancel")) { Text(stringResource(Res.string.providers_cancel)) } })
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
    var reveal by remember(value) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (hidden && !reveal) "••••••••••••" else value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (hidden) IconButton(onClick = { reveal = !reveal }) { Icon(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, stringResource(Res.string.providers_reveal)) }
            IconButton(onClick = { scope.launch { clipboard.copySensitive(value) } }) { Icon(MonicaIcons.Action.copy, stringResource(Res.string.providers_copy)) }
        }
    }
}

@Composable
private fun ProviderInput(value: String, change: (String) -> Unit, label: String, hidden: Boolean = false, enabled: Boolean = true) {
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = hidden, enabled = enabled,
        visualTransformation = if (hidden && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (hidden) {{ IconButton(onClick = { reveal = !reveal }) { Icon(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, stringResource(Res.string.providers_reveal)) } }} else null,
        shape = MaterialTheme.shapes.large)
}

@Composable
private fun NameDialog(title: StringResource, busy: Boolean, onDismiss: () -> Unit, fileName: Boolean = false, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(stringResource(title)) },
        text = { ProviderInput(value, { value = it }, stringResource(Res.string.providers_name)) },
        confirmButton = { TextButton(onClick = { onConfirm(value) }, enabled = !busy && value.isNotBlank() && (!fileName || validRemoteName(value))) { Text(stringResource(Res.string.providers_save)) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.providers_cancel)) } })
}

@Composable
private fun WebDavPane(state: ProviderWorkspaceState, onOpen: (WebDavPath) -> Unit, onCreate: () -> Unit, modifier: Modifier) {
    var publishSync by remember { mutableStateOf(false) }
    var nameAction by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf<WebDavEntry?>(null) }
    var restore by remember { mutableStateOf<WebDavEntry?>(null) }
    RegisterDesktopCommand(DesktopCommand.NEW_FOLDER, !state.busy && !state.writeFrozen && nameAction == null && rename == null && restore == null) { nameAction = "folder" }
    PlatformBackHandler(state.directory != WebDavPath.Root && nameAction == null && rename == null && restore == null) {
        if (!state.busy) state.browse(state.directory.parent)
    }
    Column(modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.automaticBackups.available) AutomaticBackupPanel(state.automaticBackups, state.activeWebDavAccount, state.directory, !state.busy && !state.writeFrozen)
        if (state.maintenanceAvailable) OutlinedButton(onClick = { publishSync = true }, enabled = !state.busy && !state.writeFrozen,
            modifier = Modifier.testTag("sync-publish")) { Text(stringResource(Res.string.kmp_sync_publish)) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = { state.browse(state.directory.parent) }, enabled = !state.busy && state.directory != WebDavPath.Root) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.providers_parent)) }
            Text("/" + state.directory.value, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { state.browse(state.directory) }, enabled = !state.busy) { Icon(MonicaIcons.Action.refresh, stringResource(Res.string.providers_reload)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { nameAction = "folder" }, enabled = !state.busy && !state.writeFrozen) { Text(stringResource(Res.string.providers_new_folder)) }
            FilledTonalButton(onClick = onCreate, enabled = !state.busy && !state.writeFrozen) { Text(stringResource(Res.string.providers_create_keepass)) }
            OutlinedButton(onClick = { nameAction = "backup" }, enabled = !state.busy && !state.writeFrozen) { Text(stringResource(Res.string.providers_backup)) }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.webDavEntries, key = { it.path.value }) { entry ->
                val actions = (if (entry.name.endsWith(".mkv-sync") && state.maintenanceAvailable) listOf(DesktopMenuAction(stringResource(Res.string.kmp_sync_review), MonicaIcons.Action.history,
                    enabled = !state.busy && !state.writeFrozen) { state.previewSync(entry) }) else emptyList()) + if (entry.directory) emptyList() else listOf(
                    DesktopMenuAction(stringResource(Res.string.providers_download), MonicaIcons.Action.importFile, enabled = !state.busy) { state.downloadRemote(entry) },
                    DesktopMenuAction(stringResource(Res.string.providers_rename), MonicaIcons.Action.edit, enabled = !state.busy && !state.writeFrozen) { rename = entry }) +
                    if (entry.name.endsWith(".mkv-backup")) listOf(DesktopMenuAction(stringResource(Res.string.providers_restore_backup), MonicaIcons.Action.history,
                        enabled = !state.busy && !state.automaticBackups.busy && state.automaticBackups.config.pending == null && state.connections.pendingWrites.isEmpty()) { restore = entry }) else emptyList()
                ProviderRow(entry.name, if (entry.directory) stringResource(Res.string.providers_folder) else entry.sizeBytes?.let { "$it B" }.orEmpty(),
                    if (entry.directory) MonicaIcons.Action.folder else MonicaIcons.Action.generate, actions) {
                    if (!state.busy) if (entry.directory) state.browse(entry.path) else if (entry.name.endsWith(".mkv-sync")) state.previewSync(entry)
                    else if (entry.name.endsWith(".kdbx", true)) onOpen(entry.path) else state.downloadRemote(entry)
                }
            }
        }
    }
    if (publishSync) AlertDialog(onDismissRequest = { publishSync = false }, title = { Text(stringResource(Res.string.kmp_sync_publish)) },
        text = { Text(stringResource(Res.string.kmp_sync_publish_scope)) },
        confirmButton = { TextButton(onClick = { publishSync = false; state.publishSyncVersion() }, enabled = !state.busy,
            modifier = Modifier.testTag("sync-publish-confirm")) { Text(stringResource(Res.string.kmp_sync_publish)) } },
        dismissButton = { TextButton(onClick = { publishSync = false }) { Text(stringResource(Res.string.providers_cancel)) } })
    nameAction?.let { action -> NameDialog(if (action == "folder") Res.string.providers_new_folder else Res.string.providers_backup, state.busy, { nameAction = null }, fileName = true) { name ->
        if (action == "folder") state.createDirectory(name) else state.backup(if (name.endsWith(".mkv-backup")) name else "$name.mkv-backup")
        nameAction = null
    } }
    rename?.let { entry -> NameDialog(Res.string.providers_rename, state.busy, { rename = null }, fileName = true) { name -> state.moveRemote(entry, entry.path.parent.child(name)); rename = null } }
    restore?.let { entry ->
        var password by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!state.busy) restore = null }, title = { Text(stringResource(Res.string.providers_restore_backup)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(stringResource(Res.string.providers_restore_warning)); Text(entry.name)
                ProviderInput(password, { password = it }, stringResource(Res.string.providers_password), true) } },
            confirmButton = { TextButton(onClick = { state.restoreRemoteBackup(entry, password) }, enabled = !state.busy) { Text(stringResource(Res.string.providers_restore)) } },
            dismissButton = { TextButton(onClick = { restore = null }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
    }
}

private fun validRemoteName(value: String) = value.isNotBlank() && value !in setOf(".", "..") && value.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }

@Composable
private fun ConnectionEditor(state: ProviderWorkspaceState, dialog: ConnectionDialog, onDismiss: () -> Unit) {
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
    AlertDialog(onDismissRequest = { if (!state.busy || reauth) onDismiss() }, title = { Text(if (kp) "KeePass" else if (dialog.mode == "webdav") "WebDAV" else "Bitwarden / Vaultwarden") },
        text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BitwardenSensitiveFocusEffect { password = ""; reauthInput = TextFieldValue(); code = ""; captcha = ""; reveal = false; state.cancelLogin() }
            if (create || dialog.mode == "webdav") ProviderInput(name, { name = it }, stringResource(Res.string.providers_name))
            if (!kp) ProviderInput(server, { server = it; trust = false }, stringResource(Res.string.providers_server), enabled = !reauth && loginChallenge == null)
            if (!kp) ProviderInput(account, { account = it }, stringResource(Res.string.providers_account), enabled = !reauth && loginChallenge == null)
            if (loginChallenge == null) {
                if (reauth) MasterPasswordInput(reauthInput, { value, _ -> reauthInput = value }, stringResource(Res.string.providers_bitwarden_master_password), !state.busy,
                    reveal, { reveal = !reveal }, { if (!state.busy && reauthInput.text.isNotBlank() && reauthInput.composition == null) {
                        authenticate(reauthInput.text, captcha.ifBlank { null }); reauthInput = TextFieldValue(); reveal = false
                    } }, policy, Modifier.testTag("provider-reauth-password"))
                else ProviderInput(password, { password = it }, stringResource(Res.string.providers_password), true)
            }
            if (kp) TextButton(onClick = { state.chooseKeyFile { file -> keyFile?.bytes?.fill(0); keyFile = file } }, enabled = !state.busy) { Text(keyFile?.displayName ?: stringResource(Res.string.providers_key_file)) }
            if (dialog.mode == "webdav") {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(allowHttp, { allowHttp = it }); Text(stringResource(Res.string.providers_allow_http)) }
                state.certificate?.let { cert ->
                    Text(cert.host + "\n" + cert.fingerprintSha256, style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(trust, { trust = it }); Text(stringResource(Res.string.providers_trust_certificate)) }
                }
            }
            loginChallenge?.let { challenge ->
                Text(stringResource(Res.string.providers_mfa))
                ProviderInput(code, { code = it }, stringResource(Res.string.providers_code))
                challenge.providers.forEach { number -> Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(provider == number, { provider = number }); Text(stringResource(when (number) {
                        0 -> Res.string.providers_mfa_authenticator
                        1 -> Res.string.providers_mfa_email
                        com.monicapass.kmp.send.BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL -> Res.string.providers_mfa_new_device
                        else -> Res.string.providers_error_unsupported
                    }))
                } }
                if (1 in challenge.providers) TextButton(onClick = state::emailTwoFactor, enabled = !state.busy) { Text(stringResource(Res.string.providers_email_code)) }
            }
    if (state.captchaSiteKey != null) { Text(stringResource(Res.string.providers_captcha)); ProviderInput(captcha, { captcha = it }, stringResource(Res.string.providers_captcha_token)) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.problem?.let { Text(stringResource(if (it == ProviderProblem.AUTHENTICATION) Res.string.providers_error_auth else Res.string.providers_error_failed), color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = !state.busy && (kp || account.isNotBlank() && server.isNotBlank()) && (dialog.mode != "remote-create" || validRemoteName(name)) &&
            (!reauth || loginChallenge != null || reauthInput.text.isNotBlank() && reauthInput.composition == null), onClick = {
            val bytes = keyFile?.bytes?.copyOf()
            when {
                dialog.mode == "local-copy" -> state.copyKeePassForEditing(password, bytes)
                dialog.mode == "local-open" && dialog.local != null -> state.openSavedKeePass(dialog.local, password, bytes)
                dialog.mode.startsWith("local") -> state.chooseKeePass(create, name, password, bytes)
                dialog.mode.startsWith("remote") -> {
                    val path = if (create) dialog.remotePath!!.child(if (name.endsWith(".kdbx", true)) name else "$name.kdbx") else dialog.remotePath!!
                    state.openRemoteKeePass(path, password, create, name, bytes)
                }
                dialog.mode == "webdav" -> state.connectWebDav(name, WebDavAccount(server, account, password, allowHttp, dialog.webDav?.account?.trustedCertificateSha256), if (trust) state.certificate?.fingerprintSha256 else null)
                loginChallenge != null -> state.submitTwoFactor(code, if (provider in loginChallenge.providers) provider else loginChallenge.providers.first())
                reauth -> { authenticate(reauthInput.text, captcha.ifBlank { null }); reauthInput = TextFieldValue(); reveal = false }
                else -> state.loginBitwarden(server, account, password, captcha.ifBlank { null })
            }
        }) { Text(stringResource(if (create) Res.string.providers_create else Res.string.providers_connect)) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy || reauth) { Text(stringResource(Res.string.providers_cancel)) } })
}
