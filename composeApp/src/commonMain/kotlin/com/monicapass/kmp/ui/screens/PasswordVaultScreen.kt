package com.monicapass.kmp.ui.screens

import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.material3.*
import androidx.compose.ui.platform.testTag

import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import com.monicapass.kmp.presentation.PasswordSourceFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import com.monicapass.kmp.ui.secondary.DesktopVaultToolbar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.navigation.CompactVaultNavigation
import com.monicapass.kmp.ui.navigation.ExpandedVaultNavigation
import com.monicapass.kmp.ui.navigation.LocalDestinationContent
import com.monicapass.kmp.ui.navigation.PasswordAddButton
import com.monicapass.kmp.ui.navigation.VaultShellDialogs
import com.monicapass.kmp.ui.password.PasswordDetailPane
import com.monicapass.kmp.ui.password.PasswordEditorPane
import com.monicapass.kmp.ui.password.LocalPasswordEmbeddedEditorState
import com.monicapass.kmp.ui.password.PasswordListPane
import com.monicapass.kmp.ui.password.PasswordListActions
import com.monicapass.kmp.ui.password.PasswordMoreButton
import com.monicapass.kmp.ui.password.passwordListTitle
import com.monicapass.kmp.ui.components.DesktopPageToolbar
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import androidx.compose.ui.text.style.TextOverflow
import com.monicapass.kmp.ui.password.rememberPasswordDetailSecurityIssues
import com.monicapass.kmp.ui.password.resolvePasswordDetailScope
import com.monicapass.kmp.presentation.PasswordContentEditSession
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion

@Composable
fun PasswordVaultScreen(state: VaultAppState) {
    val passwordListStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val workspace = LocalDesktopWorkspace.current
    val currentDestination = state.navigationPolicy.resolveRoute(state.currentDestination)
    val settingsNavigation = remember(state) { com.monicapass.kmp.ui.settings.SettingsNavigationState() }
    androidx.compose.runtime.LaunchedEffect(currentDestination) {
        if (currentDestination != VaultDestination.SETTINGS) settingsNavigation.clear()
    }
    val aggregate = currentDestination == VaultDestination.VAULT_V2 || state.returnToUnifiedVault
    val navigationDestination = if (aggregate) VaultDestination.VAULT_V2 else currentDestination
    var compactDetailVisible by remember(currentDestination) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(state.requestedPasswordDetailId) {
        val requested = state.requestedPasswordDetailId
        if (requested != null && state.isUnlocked && state.selectedEntryId == requested) compactDetailVisible = true
        state.consumePasswordDetailRequest()
    }
    var editingEntryId by rememberDesktopEditorValue("shell.editingEntryId") { mutableStateOf<String?>(null) }
    var contentEdit by rememberDesktopEditorValue("shell.contentEdit") { mutableStateOf<PasswordContentEditSession?>(null) }
    var editorEpoch by rememberDesktopEditorValue("shell.editorEpoch") { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(state.selectedEntryId, state.entries) {
        if (state.selectedEntryId == null || state.entries.any { it.id == state.selectedEntryId && it.isDeleted }) compactDetailVisible = false
    }

    fun startEditor(entryId: String?) {
        state.closeNativeRecord()
        val edit = entryId?.let { id -> state.entries.firstOrNull { it.id == id }?.let {
            state.beginPasswordContentEdit(resolvePasswordDetailScope(it, state.entries))
        } }
        if (entryId != null && edit == null) return
        workspace?.resetEditors()
        contentEdit = edit
        editingEntryId = entryId
        editorEpoch++
        state.isAddDialogOpen = true
    }

    var choosingTarget by remember { mutableStateOf(false) }
    val providers = state.providers
    val activeSource = when (currentDestination) {
        VaultDestination.VAULT_V2 -> state.unifiedVaultSource
        VaultDestination.PASSWORDS -> state.passwordFolderFilter?.sourceKey ?: state.selectedPasswordSourceKey
        else -> null
    }
    val canRefresh = isDesktopUi && state.isUnlocked && !providers.visible && !providers.busy &&
        providers.bitwardenView != null && (activeSource == null || activeSource == providers.activeKey) &&
        (currentDestination == VaultDestination.VAULT_V2 || currentDestination == VaultDestination.PASSWORDS &&
            (state.selectedPasswordSource == PasswordSourceFilter.ALL || state.selectedPasswordSource == PasswordSourceFilter.BITWARDEN)) &&
        state.currentNativeRecord == null && !state.isAddDialogOpen && !compactDetailVisible && !choosingTarget &&
        providers.passwordSourceRequest == null && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused &&
        com.monicapass.kmp.ui.platform.LocalAppResumed.current
    androidx.compose.runtime.DisposableEffect(providers, canRefresh, currentDestination, activeSource, providers.activeKey) {
        val owner = if (canRefresh) providers.beginBitwardenPageRefresh(inMonica = true, periodic = true) else null
        onDispose { owner?.let(providers::endBitwardenPageRefresh) }
    }
    fun openEditor(entryId: String?) {
        fun open() {
            val targetKey = state.passwordFolderFilter?.sourceKey ?: state.selectedPasswordSourceKey
            if (entryId == null && isDesktopUi && targetKey == null &&
                state.selectedPasswordSource == PasswordSourceFilter.ALL &&
                state.providers.connections.defaultLoginSource != null) {
                choosingTarget = true
                return
            }
            if (entryId == null && isDesktopUi && targetKey != null && targetKey != "local") {
                val tile = state.providers.sourceTiles().singleOrNull { it.key == targetKey }
                if (tile != null && state.providers.canCreateLoginIn(tile)) { state.startNativePassword(tile, state.passwordFolderFilter?.id); return }
            }
            if (entryId == null && (state.selectedPasswordSourceKey?.let { it != "local" } == true ||
                    state.passwordFolderFilter?.sourceKey?.let { it != "local" } == true ||
                    state.selectedPasswordSource !in setOf(PasswordSourceFilter.ALL,
                        PasswordSourceFilter.LOCAL))) choosingTarget = true
            else startEditor(entryId)
        }
        workspace?.requestLeave { open() } ?: open()
    }
    if (choosingTarget) {
        val sourceKey = state.passwordFolderFilter?.sourceKey ?: state.selectedPasswordSourceKey
        val targets = state.providers.sourceTiles().filter { tile ->
            if (sourceKey != null) tile.key == sourceKey else state.selectedPasswordSource.name == "ALL" || tile.kind.name == state.selectedPasswordSource.name
        }.sortedByDescending { it.key == state.providers.connections.defaultLoginSource }
        val dialogColors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { choosingTarget = false },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.ux_new_location)) },
            text = {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    for (tile in targets) {
                        if (tile.key == state.providers.connections.defaultLoginSource) Text(stringResource(Res.string.mdbx_default_badge),
                            style = MaterialTheme.typography.labelMedium, color = dialogColors.primary)
                        val targetLabel = if (state.providers.canCreateLoginIn(tile)) tile.name else stringResource(Res.string.ux_open_for_create, tile.name)
                        if (isDesktopUi) {
                            Surface(
                                onClick = {
                                    choosingTarget = false
                                    state.startNativePassword(tile, state.passwordFolderFilter?.id)
                                },
                                enabled = !state.providers.busy,
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                                color = dialogColors.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        if (tile.open) com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder else com.monicapass.kmp.ui.icons.MonicaIcons.Navigation.passwords,
                                        contentDescription = null,
                                        tint = dialogColors.primary,
                                    )
                                    Text(targetLabel, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        } else {
                            TextButton(onClick = {
                                choosingTarget = false
                                state.providers.startLoginIn(tile, state.passwordFolderFilter?.id)
                            }, enabled = !state.providers.busy) {
                                Text(targetLabel)
                            }
                        }
                    }
                    if (isDesktopUi) {
                        Surface(
                            onClick = {
                                choosingTarget = false
                                state.clearFilters()
                                state.searchQuery = ""
                                startEditor(null)
                            },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            color = dialogColors.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    com.monicapass.kmp.ui.icons.MonicaIcons.Field.source,
                                    contentDescription = null,
                                    tint = dialogColors.primary,
                                )
                                Text(stringResource(Res.string.ux_local_vault), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    } else {
                        TextButton(onClick = {
                            choosingTarget = false
                            state.clearFilters()
                            state.searchQuery = ""
                            startEditor(null)
                        }) { Text(stringResource(Res.string.ux_local_vault)) }
                    }
                }
            },
            confirmButton = { TextButton({ choosingTarget = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    androidx.compose.runtime.LaunchedEffect(state.newLocalLoginRequested, currentDestination) {
        if (state.newLocalLoginRequested && state.isUnlocked && currentDestination == VaultDestination.PASSWORDS) {
            state.consumeNewLocalLogin()
            startEditor(null)
        }
    }

    fun closeEditor() {
        state.cancelPasswordAuthenticatorScan()
        editingEntryId = null
        contentEdit = null
        state.isAddDialogOpen = false
        workspace?.resetEditors()
    }

    RegisterDesktopCommand(DesktopCommand.NEW, currentDestination in setOf(VaultDestination.PASSWORDS, VaultDestination.NOTES, VaultDestination.WALLET, VaultDestination.AUTHENTICATOR) && !state.editorSaveBusy) {
        if (currentDestination == VaultDestination.PASSWORDS) openEditor(null)
        else workspace?.requestLeave { workspace.resetEditors(); state.openSecondaryEditor(null) } ?: state.openSecondaryEditor(null)
    }
    val canNavigate = !state.editorSaveBusy && !state.exchangeBusy && !state.isBusy && !state.settingsConnectionsBusy &&
        !(state.currentNativeRecord != null && (state.providers.busy || state.providers.mdbx.busy))
    fun navigate(destination: VaultDestination) {
        if (state.settingsConnectionsBusy) return
        val action = { closeEditor(); compactDetailVisible = false; state.selectDestination(destination) }
        workspace?.requestLeave(action) ?: action()
    }
    val extensions = com.monicapass.kmp.ui.LocalExtensions.current
    var toolboxVisible by remember(state.desktopSessionVersion) { mutableStateOf(false) }
    val openToolbox: (() -> Unit)? = if (extensions == null) null else ({ toolboxVisible = true })
    if (toolboxVisible && state.isUnlocked && extensions != null) {
        extensions.Toolbox(state, onManage = {
            toolboxVisible = false
            val manage = {
                closeEditor()
                compactDetailVisible = false
                state.openSettingsPage("EXTENSIONS")
            }
            workspace?.requestLeave(manage) ?: manage()
        }, onClose = { toolboxVisible = false })
    }
    val destinations = com.monicapass.kmp.ui.navigation.localDestinationItems(state.visibleDestinations)
    DesktopCommand.destinations.forEachIndexed { index, command ->
        val item = destinations.getOrNull(index)
        com.monicapass.kmp.ui.desktop.RegisterLabeledDesktopCommand(command,
            item?.let { org.jetbrains.compose.resources.stringResource(it.fullLabel) }, canNavigate && item != null) {
            destinations.getOrNull(index)?.let { navigate(it.destination) }
        }
    }
    RegisterDesktopCommand(DesktopCommand.NEXT_PAGE, canNavigate) {
        val index = destinations.indexOfFirst { it.destination == LocalNavigationPolicy.dockDestination(navigationDestination) }
        destinations.getOrNull((index + 1).mod(destinations.size))?.let { navigate(it.destination) }
    }
    RegisterDesktopCommand(DesktopCommand.PREVIOUS_PAGE, canNavigate) {
        val index = destinations.indexOfFirst { it.destination == LocalNavigationPolicy.dockDestination(navigationDestination) }
        destinations.getOrNull((index - 1).mod(destinations.size))?.let { navigate(it.destination) }
    }
    RegisterDesktopCommand(DesktopCommand.SETTINGS, canNavigate) { navigate(VaultDestination.SETTINGS) }
    RegisterDesktopCommand(DesktopCommand.CONNECTIONS, canNavigate && state.providers.available && !state.settingsConnectionsOpen) {
        val action = { closeEditor(); state.closeSecondaryEditor(); workspace?.resetEditors(); state.providers.show() }
        workspace?.requestLeave(action) ?: action()
    }
    RegisterDesktopCommand(DesktopCommand.EDIT, canNavigate && !state.isAddDialogOpen && !state.isSecondaryEditorOpen &&
        (currentDestination == VaultDestination.PASSWORDS && state.selectedEntry?.isDeleted == false ||
            currentDestination in setOf(VaultDestination.NOTES, VaultDestination.WALLET, VaultDestination.AUTHENTICATOR) && state.secondaryDetailItemId != null)) {
        if (currentDestination == VaultDestination.PASSWORDS) openEditor(state.selectedEntryId)
        else state.secondaryDetailItemId?.let { state.openSecondaryEditor(it) }
    }
    val passwordEditorContent = remember(state) {
        movableContentOf<Modifier> { contentModifier ->
            androidx.compose.runtime.DisposableEffect(state) {
                onDispose { state.cancelPasswordAuthenticatorScan() }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalPasswordEmbeddedEditorState provides state) {
            val edit = contentEdit
            androidx.compose.runtime.key(edit, editingEntryId, editorEpoch, workspace?.editorGeneration) {
            PasswordEditorPane(
                entry = edit?.detailScope?.contentOwner,
                projectEntries = edit?.detailScope?.projectEntries.orEmpty(),
                preservePrivateRows = edit != null,
                relatedEntries = state.entries.filterNot { it.isDeleted },
                availableNotes = state.secureItems.filter { !it.isDeleted && it.itemType == VaultSecureItemType.NOTE },
                availableWalletItems = state.secureItems.filterNot { it.isDeleted },
                categories = state.categoryRecords,
                createId = state::createItemId,
                onSaveProject = { drafts, removed, expected -> state.savePasswordProject(drafts, removed, expected, contentEdit = edit) },
                onSaveIndependent = { drafts, expected -> state.saveIndependentPasswordCredentials(drafts, expected, contentEdit = edit) },
                onPrepareAttachment = { owner -> if (edit == null) state.preparePasswordAttachmentDraft(owner)
                    else state.preparePasswordContentAttachment(edit, owner) },
                onLoadAttachmentPreview = { owner, id -> if (edit == null) state.loadPasswordDraftAttachmentBytes(owner, id)
                    else state.loadPasswordContentEditorAttachment(edit, owner, id) },
                onDiscardAttachmentDrafts = state::discardPasswordAttachmentDrafts,
                onPrepareWalletCopy = state::prepareLocalEmbeddedWalletCopy,
                onDiscardWalletCopy = state::discardLocalEmbeddedWalletCopy,
                onBack = ::closeEditor,
                onSave = { draft -> if (edit == null) state.saveEntry(null, draft) else
                    state.savePasswordProject(listOf(edit.detailScope.contentOwner.id to draft),
                        expectedEntries = edit.detailScope.projectEntries, contentEdit = edit) },
                onGeneratePassword = state::generatePassword,
                appDiscoveryAvailable = state.appDiscoveryAvailable,
                faviconDiscoveryAvailable = state.faviconDiscoveryAvailable,
                onDiscoverApps = state::discoverApps,
                onDiscoverFavicon = state::discoverFavicon,
                modifier = contentModifier,
                customization = state.uiCustomizationPreferences,
                reduceAnimations = state.reduceAnimations,
                commonAccountTemplates = state.commonAccountTemplates,
                commonBillingAddress = state.commonBillingAddress,
                onImportContentText = state::importPasswordContentText,
                onExportContentText = state::exportPasswordContentText,
                onScanOtp = if (state.qrScanAvailable) ({ accept ->
                    state.scanPasswordAuthenticatorForEditor { item ->
                        item.authenticator?.let { otp ->
                            require(com.monicapass.kmp.domain.supportsOtpAuthExport(otp)) {
                                "This authenticator cannot be represented as an OTP URI without losing its parameters"
                            }
                            accept(com.monicapass.kmp.domain.buildOtpAuthUri(otp))
                        }
                    }
                }) else null,
                saveBusy = state.editorSaveBusy || (edit != null && !state.isPasswordContentEditCurrent(edit)),
            )
            }
            }
        }
    }
    val secondaryContent = remember(state) {
        movableContentOf<Modifier> { contentModifier ->
            // Settings owns its page history. Clearing editor drafts during navigation must
            // not recreate that history immediately after a settings row selects a page.
            val contentKey = if (state.currentDestination == VaultDestination.SETTINGS) VaultDestination.SETTINGS
                else workspace?.editorGeneration
            androidx.compose.runtime.key(contentKey) {
            LocalDestinationContent(state, contentModifier, settingsNavigation)
            }
        }
    }

    val aggregateSavedState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val aggregateScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val aggregateList = remember(state) {
        movableContentOf<Modifier> { contentModifier ->
            aggregateSavedState.SaveableStateProvider("aggregate-list") {
            com.monicapass.kmp.ui.secondary.VaultV2Screen(state, contentModifier, listState = aggregateScroll, onOpen = { row ->
                val session = state.desktopSessionVersion
                val open = {
                    if (state.isUnlocked && state.desktopSessionVersion == session && !state.editorSaveBusy) {
                        closeEditor()
                        state.openUnifiedVaultItem(row)
                    }
                }
                workspace?.requestLeave(open) ?: open()
            })
            }
        }
    }
    fun returnToAggregate() {
        val back = { closeEditor(); state.select(null); state.selectDestination(VaultDestination.VAULT_V2) }
        workspace?.requestLeave(back) ?: back()
    }

    androidx.compose.runtime.LaunchedEffect(state.returnToUnifiedVault, currentDestination, state.isSecondaryEditorOpen,
        state.secondaryDetailItemId, state.passkeyDetailItemId) {
        if (state.returnToUnifiedVault && currentDestination != VaultDestination.PASSWORDS &&
            !state.isSecondaryEditorOpen && state.secondaryDetailItemId == null && state.passkeyDetailItemId == null) {
            state.selectDestination(VaultDestination.VAULT_V2)
        }
    }

    val passwordRouteKey = when {
        state.isAddDialogOpen -> "editor:${editingEntryId.orEmpty()}"
        !isDesktopUi && compactDetailVisible -> "detail:${state.selectedEntryId.orEmpty()}"
        else -> "list"
    }
    val passwordMotion = rememberCurrentPageMotion(passwordRouteKey, enabled = !state.reduceAnimations)
    if (isDesktopUi) com.monicapass.kmp.ui.providers.MonicaDatabaseUnlockDialog(state)
    val destinationMotion = com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(navigationDestination, !state.reduceAnimations)
    var listWidth by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(420f) }
    var aggregateListWidth by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(420f) }
    var sidebarCollapsed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Measure viewport constraints synchronously so shell chrome (DesktopDock vs bottom bar)
    // and nested master-detail panes switch in the exact same frame, while keeping secondary,
    // list and editor subtrees in stable composition slots so resize never tears down or
    // reparents live content.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportWidth = maxWidth
        val expanded = viewportWidth >= com.monicapass.kmp.ui.desktop.DESKTOP_SHELL_EXPANDED_WIDTH
        val canExpandSidebar = viewportWidth >= com.monicapass.kmp.ui.navigation.DESKTOP_SIDEBAR_EXPAND_MIN_VIEWPORT
        val passwordEditorOpen = currentDestination == VaultDestination.PASSWORDS && state.isAddDialogOpen
        val nativeDetail = state.currentNativeRecord
        val nativeDetailOpen = nativeDetail != null && (aggregate || currentDestination == VaultDestination.PASSWORDS)
        val passwordDetailOpen = currentDestination == VaultDestination.PASSWORDS && !expanded && compactDetailVisible
        val secondaryDetailOpen = state.secondaryDetailItemId != null || state.passkeyDetailItemId != null
        val hideNavigation = (!aggregate && com.monicapass.kmp.ui.desktop.isDesktopUi && currentDestination == VaultDestination.NOTES &&
            (state.isSecondaryEditorOpen || state.secondaryDetailItemId != null)) ||
            (!com.monicapass.kmp.ui.desktop.isDesktopUi && (state.shouldAutoHideBottomNavigation ||
                (currentDestination == VaultDestination.SETTINGS && state.settingsDetailVisible)))
        val showCompactBottomBar = !expanded && !passwordEditorOpen && !passwordDetailOpen && nativeDetail == null &&
            !hideNavigation && !state.isSecondaryEditorOpen && !secondaryDetailOpen && !state.settingsConnectionsOpen
        PlatformBackHandler(
            enabled = nativeDetail != null || passwordDetailOpen || (currentDestination == VaultDestination.PASSWORDS && !state.isAddDialogOpen && state.selectedEntryId != null) || state.isSecondaryEditorOpen ||
                secondaryDetailOpen,
        ) {
            when {
                nativeDetail != null -> if (!state.providers.busy && !state.providers.mdbx.busy) {
                    state.desktopWorkspace.requestLeave(state::closeNativeRecord)
                }
                passwordDetailOpen -> if (state.returnToUnifiedVault) returnToAggregate() else compactDetailVisible = false
                currentDestination == VaultDestination.PASSWORDS && !state.isAddDialogOpen -> state.select(null)
                state.isSecondaryEditorOpen -> if (!state.editorSaveBusy) workspace?.requestLeave { state.closeSecondaryEditor() } ?: state.closeSecondaryEditor()
                secondaryDetailOpen -> state.closeSecondaryDetail()
            }
        }

        // Original MainScreenFab uses 116dp with an 80dp dock, or 24dp without it.
        androidx.compose.runtime.CompositionLocalProvider(
            com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly provides state.returnToUnifiedVault,
            com.monicapass.kmp.ui.desktop.LocalDesktopShellExpanded provides expanded,
            com.monicapass.kmp.ui.navigation.LocalGeneratorFabBottomPadding provides
                (if (expanded || state.shouldAutoHideBottomNavigation) 24.dp else 36.dp),
        ) {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                if (canRefresh && providers.syncIssue != null) {
                    com.monicapass.kmp.ui.providers.ProviderIssueBanner(providers, allowRetry = true)
                }
                if (state.returnToUnifiedVault && !expanded) UnifiedVaultReturnAction(!state.editorSaveBusy, ::returnToAggregate)
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (expanded && !hideNavigation) {
                        if (com.monicapass.kmp.ui.desktop.isDesktopUi) {
                            com.monicapass.kmp.ui.navigation.DesktopDock(
                                state = state,
                                onSelect = ::navigate,
                                current = navigationDestination,
                                onLeaveEditor = ::closeEditor,
                                canExpand = canExpandSidebar,
                                collapsed = sidebarCollapsed,
                                onToggleCollapsed = { sidebarCollapsed = !sidebarCollapsed },
                                onToolbox = openToolbox,
                            )
                        } else {
                            ExpandedVaultNavigation(
                                current = navigationDestination,
                                destinations = state.visibleDestinations,
                                onSelect = {
                                    workspace?.requestLeave { closeEditor(); state.selectDestination(it) } ?: run { closeEditor(); state.selectDestination(it) }
                                },
                            )
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f))
                        }
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                        val contentWidth = maxWidth
                        if (aggregate || currentDestination == VaultDestination.PASSWORDS) {
                            val compactShowingAggregateSecondary = !expanded && state.returnToUnifiedVault &&
                                currentDestination != VaultDestination.PASSWORDS && currentDestination != VaultDestination.VAULT_V2
                            val showMaster = expanded || (!nativeDetailOpen && !passwordEditorOpen && !passwordDetailOpen && !compactShowingAggregateSecondary)
                            val showDetail = expanded || nativeDetailOpen || passwordEditorOpen || passwordDetailOpen || compactShowingAggregateSecondary
                            val showSplit = showMaster && showDetail
                            val available = (contentWidth - 10.dp).coerceAtLeast(0.dp)
                            val splitWidth = if (com.monicapass.kmp.ui.desktop.isDesktopUi) {
                                com.monicapass.kmp.ui.desktop.desktopSplitWidth((if (aggregate) aggregateListWidth else listWidth).dp, available)
                            } else 420.dp
                            val paneColors = MaterialTheme.colorScheme
                            val actions = remember(state.desktopSessionVersion, aggregate, showMaster) { PasswordListActions() }
                            val moreButton: @Composable () -> Unit = {
                                PasswordMoreButton(
                                    state, actions,
                                    onOpenCommonAccounts = {
                                        workspace?.requestLeave { closeEditor(); state.openSettingsPage("COMMON_ACCOUNTS") }
                                            ?: state.openSettingsPage("COMMON_ACCOUNTS")
                                    },
                                    onOpenSettings = { navigate(VaultDestination.SETTINGS) },
                                )
                            }
                            val addSecondary: (VaultDestination) -> Unit = { destination ->
                                val create: () -> Unit = {
                                    closeEditor()
                                    state.selectDestination(destination)
                                    state.openSecondaryEditor(null)
                                }
                                workspace?.requestLeave(create) ?: create()
                            }
                            VaultWorkspacePanes(toolbar = {
                                if (isDesktopUi && showMaster) {
                                    if (aggregate) {
                                        DesktopVaultToolbar(state, if (state.returnToUnifiedVault) ::returnToAggregate else null)
                                    } else {
                                        DesktopPasswordToolbar(state, { openEditor(null) }, addSecondary, moreButton)
                                    }
                                }
                            }) {
                                if (showMaster) {
                                    val masterModifier = if (showSplit) {
                                        Modifier.width(splitWidth).fillMaxHeight()
                                            .background(paneColors.surface)
                                            .clipToBounds()
                                            .testTag(if (aggregate) "vault-master-pane" else "password-master-pane")
                                            .then(destinationMotion)
                                    } else {
                                        Modifier.fillMaxSize().background(paneColors.surface).clipToBounds()
                                    }
                                    Box(masterModifier) {
                                        if (aggregate) aggregateList(Modifier.fillMaxSize()) else {
                                            passwordListStates.SaveableStateProvider("password-list") {
                                                PasswordListPane(
                                                    state = state,
                                                    onEntrySelected = { id ->
                                                        if (expanded) {
                                                            if (state.isAddDialogOpen) workspace?.requestLeave { closeEditor(); state.select(id) } ?: run { closeEditor(); state.select(id) }
                                                            else state.select(id)
                                                        } else {
                                                            state.select(id)
                                                            compactDetailVisible = true
                                                        }
                                                    },
                                                    immediateMouseSelection = isDesktopUi && showSplit,
                                                    onEditEntry = { openEditor(it) },
                                                    actions = actions,
                                                    moreButton = moreButton,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                            if (!isDesktopUi) PasswordAddButton(
                                                state = state,
                                                onAddPassword = { openEditor(null) },
                                                onAddSecondary = addSecondary,
                                                modifier = Modifier.align(Alignment.BottomEnd).padding(if (showSplit) 20.dp else 16.dp),
                                            )
                                        }
                                    }
                                }
                                if (showSplit) {
                                    com.monicapass.kmp.ui.desktop.DesktopSplitHandle(
                                        splitWidth,
                                        available,
                                        { if (aggregate) aggregateListWidth = it.value else listWidth = it.value },
                                    )
                                }
                                if (showDetail) {
                                    val detailBg = if (showSplit) paneColors.surfaceContainerLowest else paneColors.surface
                                    val detailModifier = if (showSplit) {
                                        Modifier.weight(1f).fillMaxHeight()
                                            .background(detailBg)
                                            .clipToBounds()
                                            .testTag(if (aggregate) "vault-detail-pane" else "password-detail-pane")
                                    } else {
                                        Modifier.weight(1f).fillMaxHeight().background(detailBg).clipToBounds()
                                    }
                                    androidx.compose.foundation.layout.Column(detailModifier) {
                                        if (!isDesktopUi && showSplit && state.returnToUnifiedVault) UnifiedVaultReturnAction(!state.editorSaveBusy, ::returnToAggregate)
                                        Box(Modifier.weight(1f).fillMaxSize()) {
                                            val hasAggregateDetail = state.returnToUnifiedVault && (state.isAddDialogOpen || state.selectedEntryId != null && currentDestination == VaultDestination.PASSWORDS ||
                                                state.isSecondaryEditorOpen || state.secondaryDetailItemId != null || state.passkeyDetailItemId != null)
                                            if (nativeDetail != null) {
                                                com.monicapass.kmp.ui.providers.MonicaNativeRecordPane(state, nativeDetail)
                                            } else if (aggregate && !hasAggregateDetail) {
                                                com.monicapass.kmp.ui.secondary.UnifiedVaultEmptyDetail(state, Modifier.fillMaxSize())
                                            } else if (currentDestination != VaultDestination.PASSWORDS) {
                                                secondaryContent(Modifier.fillMaxSize())
                                            } else if (state.isAddDialogOpen) {
                                                passwordEditorContent(Modifier.fillMaxSize().then(passwordMotion))
                                            } else {
                                                val entry = state.selectedEntry
                                                val entries = state.entries
                                                val detailScope = remember(entry, entries) {
                                                    entry?.let { resolvePasswordDetailScope(it, entries) }
                                                }
                                                val relatedEntries = remember(entries) { entries.filterNot { it.isDeleted } }
                                                val secureItems = state.secureItems
                                                val availableNotes = remember(secureItems) {
                                                    secureItems.filter { !it.isDeleted && it.itemType == VaultSecureItemType.NOTE }
                                                }
                                                val showSecurityAnalysis = state.uiCustomizationPreferences.passwordDetailSecurityAnalysisEnabled
                                                val securityIssues = if (isDesktopUi) {
                                                    if (showSecurityAnalysis && entry != null) {
                                                        rememberPasswordDetailSecurityIssues(state, entry.id)
                                                    } else emptySet()
                                                } else if (showSecurityAnalysis && entry != null) {
                                                    state.passwordSecurityReport.findings.firstOrNull { it.entryId == entry.id }?.issues.orEmpty()
                                                } else emptySet()
                                                PasswordDetailPane(
                                                    entry = entry,
                                                    detailScope = detailScope,
                                                    embeddedWalletState = state,
                                                    relatedEntries = relatedEntries,
                                                    availableNotes = availableNotes,
                                                    onClearPasswordHistory = { state.selectedEntryId?.let(state::clearEntryPasswordHistory) },
                                                    onDeletePasswordHistory = { historyId -> state.selectedEntryId?.let { state.deleteEntryPasswordHistory(it, historyId) } },
                                                    onOpenRelatedEntry = state::select,
                                                    onExportContentText = state::exportPasswordContentText,
                                                    onOpenNote = { id -> state.selectDestination(VaultDestination.NOTES); state.openSecondaryDetail(id) },
                                                    onBindNote = { id -> detailScope?.let { state.bindPasswordContentNote(it, id) } },
                                                    onBack = if (showSplit) null else ({ if (state.returnToUnifiedVault) returnToAggregate() else compactDetailVisible = false }),
                                                    onToggleFavorite = state::toggleFavorite,
                                                    onEdit = { openEditor(state.selectedEntryId) },
                                                    onToggleArchive = state::toggleArchived,
                                                    onDelete = state::deleteSelected,
                                                    modifier = Modifier.fillMaxSize().then(if (isDesktopUi) Modifier else passwordMotion),
                                                    securityIssues = securityIssues,
                                                    separateUsernameAccountEnabled = state.uiCustomizationPreferences.separateUsernameAccountEnabled,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            secondaryContent(Modifier.fillMaxSize().clipToBounds().then(destinationMotion))
                        }
                    }
                }
                if (showCompactBottomBar) {
                    CompactVaultNavigation(
                        onToolbox = openToolbox,
                        current = navigationDestination,
                        destinations = state.visibleDestinations,
                        onSelect = {
                            workspace?.requestLeave { closeEditor(); state.selectDestination(it); compactDetailVisible = false } ?: run {
                                closeEditor(); state.selectDestination(it); compactDetailVisible = false
                            }
                        },
                    )
                }
            }
        }
    }
    VaultShellDialogs(state)
}

@Composable
private fun DesktopPasswordToolbar(
    state: VaultAppState,
    onAddPassword: () -> Unit,
    onAddSecondary: (VaultDestination) -> Unit,
    moreButton: @Composable () -> Unit,
) {
    DesktopPageToolbar(
        tag = "password-toolbar",
        leading = { _, wide ->
            if (wide) Text(passwordListTitle(state), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        search = { wide ->
            DesktopToolbarSearch(state.searchQuery, { state.searchQuery = it }, stringResource(Res.string.search), wide)
        },
        actions = { _, wide ->
            PasswordAddButton(
                state, onAddPassword, onAddSecondary,
                compact = !wide || LocalDensity.current.fontScale > 1f,
            )
            moreButton()
        },
    )
}

@Composable
private fun VaultWorkspacePanes(
    toolbar: @Composable () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        toolbar()
        Row(Modifier.weight(1f).fillMaxWidth(), content = content)
    }
}

@Composable
private fun UnifiedVaultReturnAction(enabled: Boolean, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceContainerLow,
    ) {
        androidx.compose.foundation.layout.Column {
            androidx.compose.material3.TextButton(
                onClick = onBack,
                enabled = enabled,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp).testTag("return-to-unified-vault"),
            ) {
                androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Navigation.back, null)
                androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(Res.string.nav_v2_vault_short))
            }
            androidx.compose.material3.HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.28f))
        }
    }
}
