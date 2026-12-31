package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.ActionStripItem

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.components.DesktopEmptyDetailPane
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalAppResumed
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun MdbxWorkspaceScreen(
    state: MdbxWorkspaceState,
    modifier: Modifier = Modifier,
    reduceAnimations: Boolean = false,
    app: VaultAppState? = null,
    allowWorkspaceBackShortcut: Boolean = false,
    onClose: () -> Unit = state::hide,
) {
    var connect by remember { mutableStateOf<Pair<SavedMdbxConnection, Boolean>?>(null) }
    LaunchedEffect(app?.providers?.passwordSourceRequest) {
        val providers = app?.providers ?: return@LaunchedEffect
        providers.passwordSourceRequest?.takeIf { it.kind == com.monicapass.kmp.providers.ProviderSearchKind.MDBX }?.let { tile ->
            providers.consumePasswordSource()
            providers.connections.localMdbx.singleOrNull { "mdbx:${it.location}" == tile.key }?.let { connect = it to false }
        }
    }
    var createFolder by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    val folderTree = remember(state.folders) { MdbxFolderIndex(state.folders) }
    val providers = app?.providers
    val target = providers?.createLoginTarget
    var selectedForCreate by remember(target) { mutableStateOf(providers?.createLoginFolder) }
    if (providers != null && target != null && !state.busy) {
        val matches = state.unlocked && target == "mdbx:" + state.connection?.location && state.canCreate && !state.trash
        val folder = state.folders.firstOrNull { !it.deleted && it.id == selectedForCreate }
        when {
            !matches -> LaunchedEffect(target) { providers.consumeCreateLogin() }
            folder == null -> AlertDialog(
                onDismissRequest = providers::consumeCreateLogin,
                shape = DesktopExpressive.dialog,
                containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
                title = { Text(stringResource(Res.string.v2_select_folder)) },
                text = {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(state.folders.filterNot { it.deleted }, key = { it.id }) { choice ->
                            NativeSelectableRow(
                                title = folderTree.ancestors(choice.id).joinToString(" / ") { it.title },
                                subtitle = "",
                                icon = MonicaIcons.Action.folder,
                                selected = false,
                                onClick = { selectedForCreate = choice.id },
                            )
                        }
                    }
                },
                confirmButton = { TextButton(providers::consumeCreateLogin) { Text(stringResource(Res.string.cancel)) } },
            )
            else -> LaunchedEffect(target, folder.id, state.folder, state.problem) {
                if (state.folder == folder) {
                    providers.consumeCreateLogin()
                    state.closeDetail()
                    editor = true
                } else if (state.problem == null) state.select(folder) else providers.consumeCreateLogin()
            }
        }
    }
    val nearby = remember { com.monicapass.kmp.nearby.nearbySync() }
    var showNearby by remember(state.connection) { mutableStateOf(false) }
    if (app != null && nearby != null && showNearby && state.unlocked && app.isUnlocked) {
        com.monicapass.kmp.ui.password.NearbyDialog(app, nearby) { showNearby = false }
    }
    var tokenEditor by remember { mutableStateOf(false) }
    var previewAttachment by remember { mutableStateOf<MdbxAttachment?>(null) }
    var copyNative by remember { mutableStateOf<MdbxDetail?>(null) }
    var deletion by remember { mutableStateOf<MdbxItem?>(null) }
    var remoteConfig by remember(state.connection?.location) { mutableStateOf(false) }
    val focused = LocalAppResumed.current
    val retainSelection = com.monicapass.kmp.ui.platform.LocalRetainMdbxSelection.current
    val keepSelection = retainSelection && state.selectionPending
    val folderIndex = folderTree
    SideEffect { state.updateForeground(focused, retainOwnedSelection = retainSelection) }
    LaunchedEffect(focused, keepSelection) {
        if (!focused && !keepSelection) {
            state.lock(); connect = null; createFolder = false; editor = false; tokenEditor = false; deletion = null; previewAttachment = null; copyNative = null; remoteConfig = false
        }
    }
    val editing = providers?.loginTransfer?.sheet != null || state.loginTransfer.sheet != null || editor || tokenEditor || createFolder || deletion != null || connect != null || previewAttachment != null ||
        copyNative != null || state.detail != null || state.loginProject != null || state.folderReview != null ||
        state.passkeySources != null || state.snapshots != null || state.history != null || remoteConfig
    DisposableEffect(state, editing) { state.remoteEditorActive = editing; onDispose { state.remoteEditorActive = false } }
    DisposableEffect(state) { onDispose { providers?.consumeCreateLogin(); state.releaseView() } }
    if (!focused && !keepSelection) return
    if (state.snapshots != null && state.unlocked) {
        MdbxSnapshotsScreen(state, reduceAnimations)
        return
    }
    if (tokenEditor && state.unlocked) {
        MdbxApiTokenEditor(state, state.detail, app) { tokenEditor = false }
        return
    }
    state.loginProject?.takeIf { state.unlocked }?.let { MdbxLoginProjectEditor(state, it); return }
    if (editor && state.unlocked) {
        MdbxObjectEditor(state, state.detail) { editor = false }
        return
    }
    LoginTransferDialog(state.loginTransfer, state.busy)
    fun select(create: Boolean) { state.choose(create) { connect = it to create } }
    fun navigateBack() {
        when {
            state.detail != null -> state.closeDetail()
            state.folder != null || state.tokenCollection -> state.back()
            else -> onClose()
        }
    }
    val noModalOverlay = providers?.loginTransfer?.sheet == null && state.loginTransfer.sheet == null && !editor && !tokenEditor && !createFolder && deletion == null && connect == null &&
        previewAttachment == null && copyNative == null && state.folderReview == null &&
        state.passkeySources == null && state.snapshots == null && state.history == null && !remoteConfig
    val canNavigateBack = !state.busy && noModalOverlay &&
        (allowWorkspaceBackShortcut || (state.unlocked && state.detail != null))
    com.monicapass.kmp.ui.platform.PlatformBackHandler(canNavigateBack, ::navigateBack)

    val splitThreshold = 860.dp
    val shellStatusVisible = LocalWorkspaceStatusVisible.current
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier) {
        val showList = maxWidth >= splitThreshold || state.detail == null
        val showStandaloneStatusBar = isDesktopUi && shellStatusVisible == null && state.unlocked &&
            workspaceStatusFits(maxWidth, fontScale)
        val desktopStatusBarVisible = isDesktopUi && (shellStatusVisible == true || showStandaloneStatusBar)
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                if (isDesktopUi) {
                    MdbxDesktopToolbar(
                        state = state,
                        app = app,
                        showSearch = state.unlocked && !state.tokenCollection && showList,
                        registerSearchShortcut = noModalOverlay,
                        reduceAnimations = reduceAnimations,
                        onNavigateBack = ::navigateBack,
                        onCreateEntry = { state.closeDetail(); editor = true },
                        onCreateFolder = { createFolder = true },
                        onCreateToken = { state.closeDetail(); tokenEditor = true },
                        onOpenRemoteConfig = { remoteConfig = true },
                        onOpenLoginTransfer = {
                            if (providers == null) state.openLoginTransfer() else providers.openMdbxLoginTransfer()
                        },
                    )
                } else {
                    NativeWorkspaceHeaderBar(
                        title = state.connection?.name ?: stringResource(Res.string.mdbx_pc_title),
                        badge = if (state.unlocked) "MDBX" else null,
                        subtitle = if (state.unlocked && state.connection?.privateWorkingCopy == true) {
                            stringResource(Res.string.mdbx_private_working_copy)
                        } else null,
                        icon = MonicaIcons.Action.archive,
                        navigationIcon = {
                            DesktopTooltip(stringResource(Res.string.back)) {
                                IconButton(
                                    onClick = ::navigateBack,
                                    enabled = !state.busy,
                                    modifier = Modifier.testTag("mdbx-back"),
                                ) {
                                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                                }
                            }
                        },
                        actions = if (state.unlocked) {
                            {
                                if (app != null) {
                                    if (nearby != null && !state.identityRecovery) {
                                        DesktopTooltip(stringResource(Res.string.nearby_menu_sync)) {
                                            IconButton({ showNearby = true }, enabled = state.nearbyDatabase() != null) {
                                                Icon(MonicaIcons.Action.sync, stringResource(Res.string.nearby_menu_sync))
                                            }
                                        }
                                    }
                                    DesktopTooltip(stringResource(Res.string.providers_back_local)) {
                                        IconButton(
                                            onClick = { state.returnToPasswords(); app.providers.hide() },
                                            enabled = !state.busy,
                                        ) {
                                            Icon(MonicaIcons.Navigation.home, stringResource(Res.string.providers_back_local), modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                                if (!state.identityRecovery) {
                                    TextButton(
                                        onClick = { state.showSnapshots() },
                                        enabled = !state.busy,
                                        modifier = Modifier.testTag("mdbx-snapshots-open"),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(stringResource(Res.string.mdbx_pc_snapshots), style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                                DesktopTooltip(stringResource(Res.string.providers_history)) {
                                    IconButton(
                                        onClick = { state.showHistory() },
                                        enabled = !state.busy,
                                        modifier = Modifier.testTag("mdbx-history-open"),
                                    ) {
                                        Icon(MonicaIcons.Action.history, stringResource(Res.string.providers_history), modifier = Modifier.size(20.dp))
                                    }
                                }
                                DesktopTooltip(stringResource(Res.string.providers_reload)) {
                                    IconButton(onClick = state::refresh, enabled = !state.busy) {
                                        Icon(MonicaIcons.Action.refresh, stringResource(Res.string.providers_reload), modifier = Modifier.size(20.dp))
                                    }
                                }
                                TextButton(
                                    onClick = { state.lock() },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(MonicaIcons.Navigation.passwords, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.providers_lock), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        } else null,
                    )
                }
            },
            bottomBar = {
                if (showStandaloneStatusBar) {
                    MdbxStandaloneStatusBar(
                        state = state,
                        folderIndex = folderIndex,
                        reduceAnimations = reduceAnimations,
                        onOpenRemoteConfig = { remoteConfig = true },
                    )
                }
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("mdbx-busy"))

                val hasDatabaseTools = state.remoteSyncAvailable || state.unlocked &&
                    (state.canExportBackup || state.folder != null && !state.tokenCollection)
                if (!isDesktopUi && hasDatabaseTools && (!state.identityRecovery || state.unlocked && state.canExportBackup)) {
                    NativeWorkspaceTools(stringResource(Res.string.workspace_database_tools)) {
                        if (!state.identityRecovery) MdbxRemoteSyncPanel(state) { connect = it to false }
                        if (state.unlocked && state.folder != null && !state.tokenCollection) {
                            NativeToolChip(stringResource(Res.string.migration_title), onClick = { if (providers == null) state.openLoginTransfer() else providers.openMdbxLoginTransfer() },
                                icon = MonicaIcons.Action.exportFile, enabled = !state.busy && !state.trash && !state.recoveryBlocked && state.pendingOperations.isEmpty(),
                                modifier = Modifier.testTag("mdbx-transfer"))
                            NativeToolChip(
                                label = stringResource(Res.string.mdbx_pc_copy_steam_in),
                                onClick = state::chooseLocalSteam,
                                icon = MonicaIcons.Navigation.steam,
                                enabled = !state.busy && !state.trash && state.canCreate,
                                modifier = Modifier.testTag("mdbx-copy-steam-in"),
                            )
                        }
                        if (state.unlocked && state.canExportBackup) {
                            NativeToolChip(
                                label = stringResource(Res.string.mdbx_complete_backup),
                                onClick = state::exportBackup,
                                icon = MonicaIcons.Action.exportFile,
                                enabled = !state.busy,
                                modifier = Modifier.testTag("mdbx-complete-backup"),
                            )
                        }
                    }
                }

                if (!state.unlocked) {
                    MdbxDatabaseHub(
                        state = state,
                        onOpen = { select(false) },
                        onCreate = { select(true) },
                        onSelectSaved = { connect = it to false },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    // Desktop keeps critical warnings/confirmations inline; routine notices live in the bottom status bar.
                    val showCompactSyncError = isDesktopUi && !desktopStatusBarVisible && state.remoteSyncFailed
                    val hasBanners = if (isDesktopUi) {
                        state.problem != null || state.identityRecovery || state.pendingOperations.isNotEmpty() ||
                            state.passkeyIntent != null || showCompactSyncError || state.upgradedFrom != null || state.policyReadOnly
                    } else {
                        state.problem != null || state.identityRecovery || state.pendingOperations.isNotEmpty() ||
                            state.copiedSteam || state.recoveryPath != null || state.exportedBackup != null || state.passkeyIntent != null
                    }
                    if (hasBanners) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = if (isDesktopUi) 20.dp else 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.problem?.let { MdbxError(it) }
                            state.upgradedFrom?.let { path ->
                                MdbxFormatNotice("MDBX-3 · 17", stringResource(Res.string.mdbx_upgraded_path, state.connection!!.location), path, false, null)
                            }
                            if (state.policyReadOnly) {
                                NativeStatusBanner(stringResource(Res.string.mdbx_policy_read_only), NativeBannerTone.WARNING, icon = MonicaIcons.Field.security)
                            }
                            if (state.identityRecovery) {
                                NativeStatusBanner(
                                    text = stringResource(if (state.explicitlyReadOnly) Res.string.providers_read_only else Res.string.mdbx_identity_read_only),
                                    tone = NativeBannerTone.WARNING,
                                    icon = MonicaIcons.Field.security,
                                    modifier = Modifier.testTag("mdbx-identity-read-only"),
                                )
                            }
                            if (state.pendingOperations.isNotEmpty()) MdbxRecoveryOperations(state)
                            if (state.passkeyIntent != null) MdbxPasskeyRecovery(state)
                            if (showCompactSyncError) {
                                NativeStatusBanner(
                                    text = state.remoteLabel + " · " + mdbxRemoteMessage(state),
                                    tone = NativeBannerTone.ERROR,
                                    icon = MonicaIcons.Field.warning,
                                    modifier = Modifier.testTag("mdbx-remote-sync-error"),
                                    trailing = if (state.remoteSyncAvailable && !state.identityRecovery) {
                                        {
                                            TextButton(
                                                onClick = { remoteConfig = true },
                                                enabled = mdbxRemoteSyncActionEnabled(state),
                                            ) {
                                                Text(stringResource(Res.string.mdbx_sync_status_label))
                                            }
                                        }
                                    } else null,
                                )
                            }
                            if (!isDesktopUi) {
                                if (state.copiedSteam) {
                                    NativeStatusBanner(
                                        text = stringResource(Res.string.mdbx_pc_copy_done),
                                        tone = NativeBannerTone.POSITIVE,
                                        icon = MonicaIcons.Action.check,
                                    )
                                }
                                if (state.recoveryPath != null) {
                                    NativeStatusBanner(
                                        text = stringResource(Res.string.mdbx_pc_recovery_saved),
                                        tone = NativeBannerTone.INFO,
                                        icon = MonicaIcons.Field.security,
                                    )
                                }
                                if (state.exportedBackup != null) {
                                    NativeStatusBanner(
                                        text = stringResource(Res.string.mdbx_complete_backup_saved),
                                        tone = NativeBannerTone.POSITIVE,
                                        icon = MonicaIcons.Action.check,
                                        modifier = Modifier.testTag("mdbx-complete-backup-saved"),
                                    )
                                }
                            }
                        }
                    }

                    // Responsive Desktop Master-Detail Split Pane
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val viewportWidth = maxWidth
                        val wide = isDesktopUi && viewportWidth >= splitThreshold
                        var requestedWidth by rememberSaveable { mutableStateOf<Float?>(null) }
                        val initialWidth = (viewportWidth * 0.40f).coerceIn(340.dp, 480.dp)
                        val splitWidth = desktopSplitWidth(requestedWidth?.dp ?: initialWidth, viewportWidth)

                        Row(Modifier.fillMaxSize()) {
                            if (wide || state.detail == null) {
                                Column(
                                    modifier = (if (wide) Modifier.width(splitWidth) else Modifier.weight(1f))
                                        .fillMaxHeight()
                                        .testTag("mdbx-master-pane")
                                        .padding(horizontal = if (isDesktopUi) 16.dp else 12.dp),
                                ) {
                                    if (isDesktopUi) {
                                        MdbxDesktopViewBar(
                                            state = state,
                                            reduceAnimations = reduceAnimations,
                                            modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
                                        )
                                    }
                                    if (state.tokenCollection) {
                                        if (!isDesktopUi) {
                                            FlowRow(
                                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                itemVerticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                MdbxTokenTrashFilter(state, reduceAnimations)
                                                NativeToolChip(
                                                    label = stringResource(Res.string.mdbx_pc_title),
                                                    onClick = state::closeTokenCollection,
                                                    icon = MonicaIcons.Action.folder,
                                                    enabled = !state.busy,
                                                )
                                            }
                                        }
                                        MdbxApiTokenCollection(state, Modifier.weight(1f), reduceAnimations)
                                    } else {
                                        if (!isDesktopUi) {
                                            NativeSearchField(
                                                value = state.query,
                                                onValueChange = { state.query = it.take(256) },
                                                placeholder = stringResource(Res.string.providers_search),
                                                tag = "mdbx-search",
                                                modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
                                            )

                                            FlowRow(
                                                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                itemVerticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                if (state.folder != null) {
                                                    NativeToolChip(
                                                        label = stringResource(Res.string.providers_new_entry),
                                                        onClick = { state.closeDetail(); editor = true },
                                                        icon = MonicaIcons.Action.add,
                                                        enabled = !state.busy && !state.trash && state.canCreate,
                                                        emphasized = true,
                                                    )
                                                }
                                                NativeToolChip(
                                                    label = stringResource(Res.string.providers_new_folder),
                                                    onClick = { createFolder = true },
                                                    icon = MonicaIcons.Action.folder,
                                                    enabled = !state.busy && !state.trash && state.canCreate,
                                                    emphasized = state.folder == null,
                                                )
                                                if (state.folder != null) {
                                                    NativeToolChip(
                                                        label = stringResource(Res.string.mdbx_pc_token_add),
                                                        onClick = { state.closeDetail(); tokenEditor = true },
                                                        icon = MonicaIcons.Action.code,
                                                        enabled = !state.busy && !state.trash && state.canCreate,
                                                        modifier = Modifier.testTag("mdbx-new-token"),
                                                    )
                                                    NativeToolChip(
                                                        label = stringResource(Res.string.passkey),
                                                        onClick = state::choosePasskeys,
                                                        icon = MonicaIcons.Navigation.passkey,
                                                        enabled = !state.busy && !state.trash && state.canCreate && state.passkeyIntent == null,
                                                        modifier = Modifier.testTag("mdbx-passkey-transfer"),
                                                    )
                                                }
                                                if (!state.identityRecovery) {
                                                    NativeToolChip(
                                                        label = stringResource(Res.string.mdbx_token_collection),
                                                        onClick = { state.showTokenCollection() },
                                                        icon = MonicaIcons.Action.list,
                                                        enabled = !state.busy,
                                                        modifier = Modifier.testTag("mdbx-token-collection"),
                                                    )
                                                }
                                                FilterChip(
                                                    selected = state.trash,
                                                    onClick = state::toggleTrash,
                                                    enabled = !state.busy,
                                                    leadingIcon = { Icon(MonicaIcons.Action.delete, null, Modifier.size(16.dp)) },
                                                    label = { Text(stringResource(Res.string.providers_trash)) },
                                                )
                                            }
                                        }

                                        // Interactive Breadcrumb + Tree Transfer Strip
                                        if (isDesktopUi) {
                                            MdbxDesktopBreadcrumb(state, folderIndex, reduceAnimations)
                                        } else {
                                            val pathMotion = if (reduceAnimations || !com.monicapass.kmp.ui.materialMotionEnabled()) Modifier
                                                else Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())
                                            Box(Modifier.fillMaxWidth().then(pathMotion)) {
                                                val currentFolder = state.folder
                                                val showTransfer = !state.identityRecovery &&
                                                    (state.treeIntent != null || !state.trash && currentFolder != null && state.saved.any { it.location != state.connection?.location })
                                                if (currentFolder != null || showTransfer) {
                                                    Surface(
                                                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                                        shape = RoundedCornerShape(14.dp),
                                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                    ) {
                                                        FlowRow(
                                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                                            itemVerticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            if (currentFolder != null) {
                                                                Icon(
                                                                    MonicaIcons.Action.folder,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.size(17.dp),
                                                                    tint = MaterialTheme.colorScheme.primary,
                                                                )
                                                                Text(
                                                                    text = folderIndex.ancestors(currentFolder.id).joinToString(" / ") { it.title },
                                                                    style = MaterialTheme.typography.titleSmall,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = MaterialTheme.colorScheme.onSurface,
                                                                    modifier = Modifier.weight(1f, fill = false),
                                                                )
                                                            }
                                                            if (showTransfer) MdbxTreeTransferActions(state)
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        val folders = (if (state.trash && state.folder == null) state.folders.filter { it.deleted }
                                            else if (state.trash) emptyList()
                                            else folderIndex.children(state.folder?.id)).filter { it.title.contains(state.query, true) }
                                        val entries = if (state.folder == null) emptyList() else state.visibleItems
                                        val listState = rememberLazyListState()

                                        Box(Modifier.weight(1f).fillMaxWidth()) {
                                            LazyColumn(
                                                state = listState,
                                                modifier = Modifier.fillMaxSize().padding(end = if (isDesktopUi) 10.dp else 0.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp),
                                            ) {
                                                if (state.searching) {
                                                    item("search-progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                                                } else if (state.query.isNotEmpty() && folders.isEmpty() && entries.isEmpty() && !state.busy && !state.hasMore) {
                                                    item("empty-search") {
                                                        NativeDetailSectionCard(modifier = Modifier.padding(vertical = 8.dp)) {
                                                            Column(
                                                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                                            ) {
                                                                Icon(MonicaIcons.Action.search, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                Text(stringResource(Res.string.no_results), style = MaterialTheme.typography.titleSmall)
                                                                FilledTonalButton(
                                                                    onClick = { state.query = "" },
                                                                    shapes = ButtonDefaults.shapes(),
                                                                    modifier = Modifier.testTag("mdbx-empty-search-clear"),
                                                                ) {
                                                                    Text(stringResource(Res.string.clear_search))
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                if (!state.trash || state.folder == null) {
                                                    items(folders, key = { "folder:${it.id}" }) { folder ->
                                                        NativeSelectableRow(
                                                            title = folder.title,
                                                            subtitle = stringResource(Res.string.providers_folder),
                                                            icon = MonicaIcons.Action.folder,
                                                            selected = false,
                                                            enabled = !state.busy,
                                                            iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            onClick = {
                                                                if (folder.deleted) state.reviewFolder(folder, MdbxFolderAction.RESTORE)
                                                                else state.select(folder)
                                                            },
                                                            trailing = if (state.canWrite && folder.writeAllowed) {
                                                                { MdbxFolderActions(state, folder) }
                                                            } else null,
                                                        )
                                                    }
                                                }
                                                if (state.folder != null) {
                                                    items(entries, key = { it.id }) { item ->
                                                        val isSelected = state.detail?.item?.id == item.id
                                                        NativeSelectableRow(
                                                            title = item.title,
                                                            subtitle = when {
                                                                !item.knownSchema() -> stringResource(Res.string.mdbx_pc_native_record) + " · " + stringResource(Res.string.providers_read_only)
                                                                !item.writeAllowed && !state.identityRecovery -> stringResource(Res.string.mdbx_policy_read_only)
                                                                else -> mdbxTypeLabel(item.type)
                                                            },
                                                            icon = mdbxTypeIcon(item.type),
                                                            selected = isSelected,
                                                            enabled = !state.busy && item.knownSchema(),
                                                            onClick = { state.reveal(item) },
                                                            trailing = if (state.canWrite && item.writeAllowed) {
                                                                {
                                                                    if (isDesktopUi) {
                                                                        MdbxDesktopRowActionButton(
                                                                            isTrash = state.trash,
                                                                            enabled = !state.busy && item.knownSchema(),
                                                                            reduceAnimations = reduceAnimations,
                                                                            testTag = "mdbx-trash-${item.id}",
                                                                            onClick = { deletion = item },
                                                                        )
                                                                    } else {
                                                                        val actionDesc = stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete)
                                                                        DesktopTooltip(actionDesc) {
                                                                            IconButton(
                                                                                onClick = { deletion = item },
                                                                                enabled = !state.busy && item.knownSchema(),
                                                                                modifier = Modifier.testTag("mdbx-trash-${item.id}"),
                                                                            ) {
                                                                                Icon(
                                                                                    imageVector = if (state.trash) MonicaIcons.Action.refresh else MonicaIcons.Action.delete,
                                                                                    contentDescription = actionDesc,
                                                                                    modifier = Modifier.size(19.dp),
                                                                                    tint = if (!state.busy && item.knownSchema()) {
                                                                                        if (state.trash) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                                                                    } else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                                                                )
                                                                            }
                                                                        }
                                                                    }
                                                                }
                                                            } else null,
                                                        )
                                                    }
                                                }
                                                if (state.hasMore) {
                                                    item("load-more") {
                                                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                                            FilledTonalButton(
                                                                onClick = state::more,
                                                                enabled = !state.busy,
                                                                shapes = ButtonDefaults.shapes(),
                                                            ) {
                                                                Text(stringResource(Res.string.mdbx_pc_more))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (isDesktopUi) {
                                                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                                            }
                                        }
                                    }
                                }
                            }

                            if (wide) {
                                DesktopSplitHandle(splitWidth, viewportWidth, { requestedWidth = it.value })
                            }

                            if (wide || state.detail != null) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(if (wide) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface)
                                        .testTag("mdbx-detail-pane"),
                                ) {
                                    val detail = state.detail
                                    if (detail == null) {
                                        DesktopEmptyDetailPane(
                                            icon = if (state.folder != null) MonicaIcons.Field.key else MonicaIcons.Action.folder,
                                            title = stringResource(Res.string.providers_select_entry),
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        MdbxInlineDetailPane(
                                            state = state,
                                            detail = detail,
                                            folderIndex = folderIndex,
                                            app = app,
                                            compact = !wide,
                                            onEditToken = { tokenEditor = true },
                                            onEditObject = { editor = true },
                                            onPreviewAttachment = { previewAttachment = it },
                                            onCopyNativeSteam = { copyNative = detail },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (remoteConfig && state.unlocked && state.remoteSyncAvailable && !state.identityRecovery) {
        MdbxRemoteSyncDialog(
            state = state,
            onDismiss = { remoteConfig = false },
            importReady = { connect = it to false },
        )
    }

    state.detail?.let { detail ->
        previewAttachment?.takeIf { it in detail.attachments }?.let { attachment ->
            com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog(
                file = com.monicapass.kmp.domain.VaultAttachment(
                    attachment.id, "MDBX", attachment.name,
                    attachment.mimeType ?: "application/octet-stream", attachment.size, attachment.sha256,
                    createdAtEpochMillis = 0, updatedAtEpochMillis = 0,
                ),
                ownerKey = detail.item.id,
                unlocked = state.unlocked,
                read = { state.readAttachment(detail, attachment) },
                isCurrent = { state.detail === detail && focused },
                onSave = null,
                onDismiss = { previewAttachment = null },
                allowExternal = false,
            )
        }
    }
    state.passkeySources?.let { MdbxPasskeyPicker(state, it) }
    state.folderReview?.let { review -> key(review) { MdbxFolderReviewDialog(state, review) } }
    connect?.let { (value, create) -> MdbxConnectDialog(state, value, create, onDismiss = { connect = null }) }
    if (createFolder && state.unlocked) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!state.busy) createFolder = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.providers_new_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(Res.string.providers_name)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("mdbx-folder-name"),
                )
            },
            dismissButton = { TextButton(onClick = { createFolder = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { state.saveFolder(name) { createFolder = false } },
                    enabled = !state.busy && name.isNotBlank(),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-folder-save"),
                ) { Text(stringResource(Res.string.providers_save)) }
            },
        )
    }
    state.linkedReview?.let { MdbxLinkedEntriesDialog(state, it) }
    state.localSteamSources?.let { sources ->
        var selected by remember(sources) { mutableStateOf<com.monicapass.kmp.domain.VaultSecureItem?>(null) }
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { if (!state.busy) state.closeSteamCopy() },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.mdbx_pc_copy_steam_in)) },
            text = {
                Column(Modifier.widthIn(max = 560.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.folder?.title?.takeIf { it.isNotBlank() }?.let {
                        NativeBadgePill(label = it, icon = MonicaIcons.Action.folder)
                    }
                    Text(stringResource(Res.string.mdbx_pc_copy_scope), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    state.problem?.let { MdbxError(it) }
                    if (sources.isEmpty()) Text(stringResource(Res.string.mdbx_pc_no_steam), color = colors.onSurfaceVariant)
                    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        sources.forEach { source ->
                            val isSelected = selected == source
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("mdbx-copy-source-${source.id}")
                                    .selectable(selected = isSelected, enabled = !state.busy, role = Role.RadioButton) { selected = source },
                            ) {
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(isSelected, onClick = null, enabled = !state.busy)
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(source.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(source.authenticator?.accountName.orEmpty(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = state::closeSteamCopy, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { selected?.let(state::copyLocalSteam) },
                    enabled = selected != null && !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-copy-confirm"),
                ) { Text(stringResource(Res.string.providers_copy)) }
            },
        )
    }
    copyNative?.takeIf { state.detail === it }?.let { MdbxCopySteamOutDialog(state, it) { copyNative = null } }
    state.history?.let { commits ->
        MdbxHistoryDialog(state, commits)
    }
    deletion?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!state.busy) deletion = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete)) },
            text = { Text(stringResource(Res.string.mdbx_pc_change_review, item.title)) },
            dismissButton = { TextButton(onClick = { deletion = null }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { state.trashItem(item) { deletion = null } },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    colors = if (state.trash) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete)) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun MdbxDatabaseHub(
    state: MdbxWorkspaceState,
    onOpen: () -> Unit,
    onCreate: () -> Unit,
    onSelectSaved: (SavedMdbxConnection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 980.dp)
                .fillMaxSize()
                .padding(horizontal = if (isDesktopUi) 28.dp else 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            state.problem?.let { MdbxError(it) }

            // Expressive Hero Card with connected Open / Create desktop actions
            val heroModifier = if (isDesktopUi) {
                Modifier.fillMaxWidth().desktopHeroContainer(DesktopExpressive.identity)
            } else {
                Modifier.fillMaxWidth()
            }
            Surface(
                modifier = heroModifier,
                shape = if (isDesktopUi) DesktopExpressive.identity else RoundedCornerShape(28.dp),
                color = if (isDesktopUi) androidx.compose.ui.graphics.Color.Transparent else colors.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(if (isDesktopUi) 24.dp else 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(56.dp),
                            shape = MaterialShapes.Cookie9Sided.toShape(),
                            color = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(MonicaIcons.Action.archive, contentDescription = null, modifier = Modifier.size(28.dp))
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(Res.string.mdbx_pc_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface,
                            )
                            Text(
                                text = stringResource(Res.string.mdbx_pc_intro),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onOpen,
                            enabled = !state.busy,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.heightIn(min = 44.dp).testTag("mdbx-open"),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.providers_open))
                        }
                        Button(
                            onClick = onCreate,
                            enabled = !state.busy,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.heightIn(min = 44.dp).testTag("mdbx-create"),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.providers_create))
                        }
                        if (isDesktopUi && state.remoteSyncAvailable && !state.identityRecovery) {
                            MdbxRemoteSyncPanel(state, onSelectSaved)
                        }
                    }
                }
            }

            // Saved MDBX Databases Grid
            if (state.saved.isEmpty()) {
                DesktopEmptyDetailPane(
                    icon = MonicaIcons.Action.folder,
                    title = stringResource(Res.string.mdbx_pc_intro),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.providers_saved),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    NativeBadgePill(
                        label = state.saved.size.toString(),
                        containerColor = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                    )
                }
                val gridState = rememberLazyGridState()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive((260.dp * fontScale).coerceAtMost(420.dp)),
                        modifier = Modifier.fillMaxSize().padding(end = if (isDesktopUi) 10.dp else 0.dp),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.saved, key = { it.location }) { saved ->
                            val interactions = remember { MutableInteractionSource() }
                            Card(
                                onClick = { onSelectSaved(saved) },
                                enabled = !state.busy,
                                interactionSource = interactions,
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(24.dp))
                                    .rowMarker(interactions, !state.busy)
                                    .testTag("mdbx-saved-${saved.name}"),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(42.dp),
                                            shape = RoundedCornerShape(14.dp),
                                            color = colors.primaryContainer,
                                            contentColor = colors.onPrimaryContainer,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(22.dp))
                                            }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        NativeBadgePill(
                                            label = "MDBX",
                                            containerColor = colors.secondaryContainer,
                                            contentColor = colors.onSecondaryContainer,
                                        )
                                        NativeBadgePill(
                                            label = stringResource(Res.string.mdbx_pc_locked),
                                            icon = MonicaIcons.Navigation.passwords,
                                            containerColor = colors.surfaceContainerHigh,
                                            contentColor = colors.onSurfaceVariant,
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = saved.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (saved.location.isNotBlank() && saved.location != saved.name) {
                                            Text(
                                                text = saved.location,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (isDesktopUi) {
                        DesktopGridScrollbar(gridState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun MdbxInlineDetailPane(
    state: MdbxWorkspaceState,
    detail: MdbxDetail,
    folderIndex: MdbxFolderIndex,
    app: VaultAppState?,
    compact: Boolean,
    onEditToken: () -> Unit,
    onEditObject: () -> Unit,
    onPreviewAttachment: (MdbxAttachment) -> Unit,
    onCopyNativeSteam: () -> Unit,
    onMoveRecord: (() -> Unit)? = null,
    onTrashRecord: (() -> Unit)? = null,
) {
    val decoded = remember(detail) { runCatching { MdbxLoginPayload.decode(detail) }.getOrNull() }
    val token = remember(detail) { if (detail.item.type == "api-token" && detail.item.schema == 1u) MdbxApiTokenPayload.decode(detail.payload) else null }
    val structured = remember(detail) { MdbxSecureFields.read(detail) }
    val tokenEditable = token != null && detail.tokenMetadata?.let { MdbxApiTokenMetadata.valid(it.payload) } == true
    val canEdit = state.canWrite && detail.item.writeAllowed && !detail.item.deleted && !state.trash && (decoded != null || tokenEditable || structured != null)
    val folderPath = remember(detail.item.folderId, folderIndex) {
        folderIndex.ancestors(detail.item.folderId).joinToString(" / ") { it.title }
    }
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize()) {
        if (compact && !isDesktopUi) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = state::closeDetail) {
                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                }
                Text(
                    text = detail.item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.22f))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = if (isDesktopUi) 24.dp else 16.dp, vertical = 18.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = if (isDesktopUi) DesktopExpressive.maxDetailWidth else 1000.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                NativeDetailHeader(
                    title = detail.item.title,
                    icon = mdbxTypeIcon(detail.item.type),
                ) {
                    NativeBadgePill(
                        label = mdbxTypeLabel(detail.item.type),
                        containerColor = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                    )
                    if (folderPath.isNotBlank()) {
                        NativeBadgePill(
                            label = folderPath,
                            icon = MonicaIcons.Action.folder,
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
                    if (!canEdit) {
                        NativeBadgePill(
                            label = stringResource(when {
                                state.identityRecovery -> Res.string.mdbx_identity_read_only
                                state.policyReadOnly || !detail.item.writeAllowed -> Res.string.mdbx_policy_read_only
                                else -> Res.string.providers_read_only
                            }),
                            containerColor = colors.tertiaryContainer,
                            contentColor = colors.onTertiaryContainer,
                        )
                    }
                }

                if (tokenEditable) {
                    MdbxApiTokenDetail(detail, state, app)
                } else if (decoded != null) {
                    key(detail) { MdbxLoginDetail(state, detail, decoded) }
                    FilledTonalButton(
                        onClick = { state.reviewLinked(detail) },
                        enabled = canEdit && !state.busy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.testTag("mdbx-linked-open"),
                    ) {
                        Icon(MonicaIcons.Action.link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.password_bound_note_title) + " / " + stringResource(Res.string.authenticator))
                    }
                } else if (structured != null) {
                    key(detail) { MdbxStructuredDetail(structured) }
                } else {
                    NativeDetailSectionCard(
                        title = stringResource(Res.string.mdbx_pc_native_record),
                        icon = MonicaIcons.Field.security,
                    ) {
                        Text(mdbxTypeLabel(detail.item.type), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(Res.string.providers_read_only), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        Text(stringResource(Res.string.migration_content_block_preserved), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }

                if (state.canWrite && detail.item.writeAllowed && detail.item.type == "steam-mafile" && detail.item.schema == 1u && !detail.item.deleted) {
                    NativeDetailSectionCard(
                        title = stringResource(Res.string.nav_steam),
                        icon = MonicaIcons.Navigation.steam,
                    ) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (app?.steamOnlineAvailable == true) {
                                FilledTonalButton(
                                    onClick = { app.openNativeSteamSource(state.nativeSteamSource()) },
                                    enabled = !state.busy,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.testTag("mdbx-steam-online-source"),
                                ) {
                                    Text(stringResource(Res.string.pc_steam_native_open))
                                }
                            }
                            OutlinedButton(
                                onClick = onCopyNativeSteam,
                                enabled = !state.busy,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.testTag("mdbx-copy-steam-out"),
                            ) {
                                Text(stringResource(Res.string.mdbx_pc_copy_steam_out))
                            }
                        }
                    }
                }

                if (detail.attachments.isNotEmpty()) {
                    NativeDetailSectionCard(
                        title = stringResource(Res.string.providers_attachments),
                        icon = MonicaIcons.Field.document,
                        headerTrailing = {
                            NativeBadgePill(
                                label = detail.attachments.size.toString(),
                                containerColor = colors.surfaceContainerHigh,
                                contentColor = colors.onSurfaceVariant,
                            )
                        },
                    ) {
                        detail.attachments.forEach { attachment ->
                            Surface(
                                onClick = { onPreviewAttachment(attachment) },
                                enabled = !state.busy && state.canWrite && detail.item.writeAllowed,
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainer,
                                modifier = Modifier.fillMaxWidth().testTag("mdbx-attachment-${attachment.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(MonicaIcons.Field.document, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(attachment.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${attachment.size} B", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    Icon(MonicaIcons.Navigation.forward, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                }
            }
            if (isDesktopUi) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }

        NativeDetailActionBar(
            primaryLabel = if (canEdit) stringResource(Res.string.providers_edit) else null,
            primaryIcon = MonicaIcons.Action.edit,
            primaryEnabled = !state.busy,
            primaryTag = "mdbx-detail-edit",
            onPrimary = if (canEdit) {
                {
                    if (detail.item.type == "api-token") onEditToken()
                    else if (decoded != null && MdbxLoginPayload.groupId(detail) != null) state.editProject(detail)
                    else onEditObject()
                }
            } else null,
            secondaryActions = listOfNotNull(
                if (canEdit && onMoveRecord != null) ActionStripItem(MonicaIcons.Action.folder,
                    stringResource(Res.string.providers_move), onMoveRecord, enabled = !state.busy) else null,
                if (canEdit && onTrashRecord != null) ActionStripItem(MonicaIcons.Action.delete,
                    stringResource(Res.string.providers_trash), onTrashRecord, tint = colors.error, enabled = !state.busy) else null,
                if (!canEdit || onMoveRecord == null && onTrashRecord == null) ActionStripItem(MonicaIcons.Action.clear,
                    stringResource(Res.string.providers_close), state::closeDetail) else null,
            ),
        )
    }
}

@Composable
private fun MdbxHistoryDialog(state: MdbxWorkspaceState, commits: List<MdbxCommit>) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = state::closeHistory,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(MonicaIcons.Action.history, contentDescription = null, tint = colors.primary)
                Text(stringResource(Res.string.providers_history))
            }
        },
        confirmButton = { TextButton(onClick = state::closeHistory) { Text(stringResource(Res.string.providers_close)) } },
        text = {
            LazyColumn(
                modifier = Modifier.widthIn(max = 560.dp).heightIn(max = 560.dp).testTag("mdbx-history"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(commits, key = { it.id }) { commit ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(colors.primary),
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = remember(commit.time) {
                                            runCatching {
                                                java.time.OffsetDateTime.parse(commit.time).atZoneSameInstant(java.time.ZoneId.systemDefault())
                                                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                                            }.getOrDefault(commit.time)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    NativeBadgePill(
                                        label = stringResource(Res.string.mdbx_pc_change_count, commit.changes.size),
                                        containerColor = colors.secondaryContainer,
                                        contentColor = colors.onSecondaryContainer,
                                    )
                                }
                                val names = commit.changes.mapNotNull { change ->
                                    state.items.find { it.id == change.id }?.title
                                        ?: state.folders.find { it.id == change.id }?.title
                                }.distinct()
                                if (names.isNotEmpty()) {
                                    Text(
                                        text = names.joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (state.hasMoreHistory) {
                    item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { state.showHistory(more = true) }, enabled = !state.busy) {
                                Text(stringResource(Res.string.mdbx_pc_more))
                            }
                        }
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxConnectDialog(state: MdbxWorkspaceState, value: SavedMdbxConnection, create: Boolean, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf<ByteArray?>(null) }
    var glitter by remember { mutableStateOf(false) }
    var reader by remember(value) { mutableStateOf(false) }
    var checking by remember(value, create) { mutableStateOf(!create && isDesktopUi) }
    var review by remember(value) { mutableStateOf<MdbxFormatReview?>(null) }
    var approved by remember(value) { mutableStateOf(false) }
    LaunchedEffect(value, create) {
        if (checking) {
            review = state.inspect(value)
            checking = false
        }
    }
    val migration = review?.takeIf { it.needsUpgrade }
    val downloaded = value.remoteSync?.bootstrapDigest != null
    val blocked = review?.kind == MdbxFileKind.UNSUPPORTED || migration != null && downloaded
    DisposableEffect(Unit) { onDispose { key?.fill(0); key = null; password = "" } }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!state.busy) onDismiss() },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Navigation.passwords, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
                Text(value.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.widthIn(max = 560.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.problem?.let { MdbxError(it) }
                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                review?.let { format ->
                    val version = when (format.kind) {
                        MdbxFileKind.CURRENT -> "MDBX-3"
                        MdbxFileKind.LEGACY_V1 -> "MDBX-1"
                        MdbxFileKind.SEALED_V2 -> "MDBX-2 · " + stringResource(Res.string.mdbx_sealed)
                        MdbxFileKind.UNSEALED_V2 -> "MDBX-2 · " + stringResource(Res.string.mdbx_unsealed)
                        MdbxFileKind.UNSUPPORTED -> "MDBX"
                    }
                    val message = when {
                        format.kind == MdbxFileKind.UNSUPPORTED -> stringResource(Res.string.mdbx_unsupported_format)
                        blocked -> stringResource(Res.string.mdbx_download_current)
                        migration != null -> stringResource(Res.string.mdbx_pc_migration)
                        else -> null
                    }
                    val prefix = if (downloaded) stringResource(Res.string.mdbx_downloaded) + " · " else ""
                    MdbxFormatNotice(prefix + version + format.schema?.let { " · $it" }.orEmpty(), message,
                        value.location.takeIf { migration != null }, approved,
                        if (migration != null && !blocked) { checked -> if (!state.busy) approved = checked } else null,
                        blocked = blocked)
                }
                if (!create && !checking && !blocked && migration == null && !downloaded) {
                    FilterChip(
                        selected = reader,
                        onClick = { reader = !reader },
                        enabled = !state.busy,
                        leadingIcon = { Icon(MonicaIcons.Action.visibility, null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(Res.string.providers_read_only)) },
                        modifier = Modifier.testTag("mdbx-open-read-only"),
                    )
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(Res.string.providers_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }, enabled = !state.busy) {
                            Icon(
                                if (passwordVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                stringResource(if (passwordVisible) Res.string.hide_password else Res.string.show_password),
                            )
                        }
                    },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().testTag("mdbx-unlock-password"),
                    shape = RoundedCornerShape(16.dp),
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(MonicaIcons.Field.key, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                        TextButton(
                            onClick = { state.chooseKey { key?.fill(0); key = it } },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f).testTag("mdbx-key-select"),
                        ) {
                            Text(
                                stringResource(if (key == null) Res.string.providers_key_file else Res.string.mdbx_pc_key_selected),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (key != null) {
                            TextButton(onClick = { key?.fill(0); key = null }, enabled = !state.busy) {
                                Text(stringResource(Res.string.mdbx_pc_remove_key))
                            }
                        }
                    }
                }
                if (create && isDesktopUi) {
                    Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerLow) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(glitter, { glitter = it }, enabled = !state.busy)
                            Text(stringResource(Res.string.mdbx_pc_glitter), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = {
            Button(
                onClick = {
                    if (migration != null && approved) state.connectUpgradedCopy(value, migration, password, key, onDismiss)
                    else if (reader) state.connectReadOnly(value, password, key, onDismiss)
                    else state.connect(value, password, key, create, glitter, onDismiss)
                },
                enabled = !state.busy && !checking && !blocked && (migration == null || approved) &&
                    (password.isNotEmpty() || !create && key != null) && (!glitter || key != null),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("mdbx-connect-confirm"),
            ) {
                Text(stringResource(if (create) Res.string.providers_create else Res.string.providers_open))
            }
        },
    )
}

@Composable
internal fun MdbxError(problem: MdbxProblem) {
    NativeStatusBanner(
        text = stringResource(when (problem) {
            MdbxProblem.MIGRATION_REQUIRED -> Res.string.mdbx_pc_migration
            MdbxProblem.POLICY -> Res.string.mdbx_pc_policy
            MdbxProblem.CHANGED -> Res.string.providers_error_conflict
            MdbxProblem.LOCKED -> Res.string.mdbx_pc_locked
            MdbxProblem.UNSUPPORTED -> Res.string.providers_error_unsupported
            MdbxProblem.UNCERTAIN -> Res.string.mdbx_pc_uncertain
            MdbxProblem.RECOVERY -> Res.string.mdbx_pc_recovery_failed
            MdbxProblem.SAVED_REFRESH -> Res.string.mdbx_operation_saved_refresh
            MdbxProblem.FAILED -> Res.string.providers_error_failed
        }),
        tone = NativeBannerTone.ERROR,
        icon = MonicaIcons.Field.security,
    )
}

@Composable
internal fun MdbxLinkedEntriesDialog(state: MdbxWorkspaceState, review: MdbxWorkspaceState.LinkedReview, onOpen: (MdbxItem) -> Unit = { state.openLinked(review, it) }) {
    AlertDialog(
        onDismissRequest = state::closeLinkedReview,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(review.owner.item.title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (review.rows.isEmpty()) Text(stringResource(Res.string.no_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (row in review.rows) {
                    NativeSelectableRow(
                        title = row.title,
                        subtitle = stringResource(if (row.type == "note") Res.string.notes else Res.string.authenticator),
                        icon = if (row.type == "note") MonicaIcons.Navigation.notes else MonicaIcons.Navigation.authenticator,
                        selected = false,
                        enabled = !state.busy,
                        onClick = { onOpen(row) },
                        modifier = Modifier.testTag("mdbx-linked-" + row.id),
                    )
                }
                state.problem?.let { MdbxError(it) }
            }
        },
        confirmButton = { TextButton(state::closeLinkedReview) { Text(stringResource(Res.string.providers_close)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxCopySteamOutDialog(state: MdbxWorkspaceState, source: MdbxDetail, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!state.busy) onDismiss() },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.mdbx_pc_copy_steam_out)) },
            text = {
                Column(Modifier.widthIn(max = 560.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(source.item.title, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(Res.string.mdbx_pc_copy_scope), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(Res.string.mdbx_pc_copy_local_conflict), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.problem?.let { MdbxError(it) }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { state.copyNativeSteam(source) },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-copy-confirm"),
                ) { Text(stringResource(Res.string.providers_copy)) }
            },
        )
}
