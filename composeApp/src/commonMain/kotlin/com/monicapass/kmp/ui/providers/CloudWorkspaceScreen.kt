package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.rememberConnectedRowShape
import com.monicapass.kmp.ui.components.selectionBadgeShape
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.screens.MasterPasswordInput
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CloudWorkspaceScreen(state: CloudWorkspaceState, modifier: Modifier = Modifier, reduceAnimations: Boolean = false, onLock: () -> Unit = state::lock) {
    var opening by remember { mutableStateOf<CloudFileMetadata?>(null) }
    var details by remember { mutableStateOf<CloudFileMetadata?>(null) }
    var disconnecting by remember { mutableStateOf<CloudAccountView?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    val focused = LocalAppResumed.current
    SideEffect { state.updateFocused(focused) }
    DisposableEffect(state) { onDispose { state.releaseView() } }
    LaunchedEffect(focused, state.visible) {
        if (!focused || !state.visible) { opening = null; details = null; disconnecting = null; newFolder = false }
    }
    if (!focused) return
    fun activate(file: CloudFileMetadata) {
        if (state.busy) return
        if (file.kind == CloudFileKind.FOLDER) state.navigate(file)
        else if (file.kind == CloudFileKind.FILE && file.name.endsWith(".kdbx", ignoreCase = true)) opening = file
        else details = file
    }
    val noDialog = opening == null && details == null && disconnecting == null && !newFolder && state.folderReview == null && state.savedOpening == null && state.transientOpening == null && state.forgettingLibrary == null
    RegisterDesktopCommand(DesktopCommand.REFRESH, !state.busy && noDialog) { state.refresh() }
    RegisterDesktopCommand(DesktopCommand.NEW_FOLDER, state.canCreateFolder && noDialog) { newFolder = true }
    PlatformBackHandler(true) { if (noDialog) state.back() }
    val colors = MaterialTheme.colorScheme

    Scaffold(
        modifier = modifier.testTag("cloud-workspace"),
        containerColor = colors.surface,
        topBar = {
            val backButton: @Composable () -> Unit = {
                DesktopTooltip(stringResource(Res.string.back)) {
                    IconButton(onClick = state::back, modifier = Modifier.testTag("cloud-back")) {
                        Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                    }
                }
            }
            if (isDesktopUi) {
                CloudDesktopToolbar(state, backButton, onLock, onNewFolder = { newFolder = true })
            } else NativeWorkspaceHeaderBar(
                title = stringResource(Res.string.cloud_title),
                subtitle = state.activeAccount?.email,
                badge = state.activeAccount?.provider?.let { if (it == CloudProvider.ONEDRIVE) "OneDrive" else "Google Drive" },
                icon = MonicaIcons.Action.sync,
                navigationIcon = {
                    backButton()
                },
                actions = {
                    TextButton(onClick = onLock, modifier = Modifier.testTag("cloud-lock")) {
                        Text(stringResource(Res.string.providers_lock))
                    }
                },
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            Row(Modifier.fillMaxSize().padding(horizontal = if (wide) 20.dp else 14.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                if (wide) {
                    CloudAccounts(state, Modifier.width(284.dp).fillMaxHeight(), onDisconnect = { disconnecting = it })
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val accountsOnly = !wide && state.activeAccount == null
                    if (isDesktopUi || !accountsOnly) {
                        // Keep this container mounted when the path or status disappears. Only the
                        // measured height animates, so removed account data leaves composition immediately.
                        Column(
                            modifier = Modifier.fillMaxWidth().testTag("cloud-browser-header").monicaContentSizeMotion(reduceAnimations),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (state.path.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = colors.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        FlowRow(
                                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            state.path.forEachIndexed { index, folder ->
                                                if (index > 0) {
                                                    Icon(MonicaIcons.Navigation.forward, null, modifier = Modifier.size(16.dp).align(Alignment.CenterVertically), tint = colors.onSurfaceVariant)
                                                }
                                                TextButton(
                                                    onClick = { state.navigate(folder) },
                                                    enabled = !state.busy,
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                ) {
                                                    Text(folder.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                        if (isDesktopUi) {
                                            val label = stringResource(Res.string.cloud_open_selected)
                                            DesktopTooltip(label) {
                                                FilledTonalIconButton(
                                                    onClick = { state.selected?.let(::activate) },
                                                    enabled = !state.busy && state.selected != null,
                                                    modifier = Modifier.padding(end = 6.dp).testTag("cloud-open-selected"),
                                                ) { Icon(MonicaIcons.Navigation.forward, label) }
                                            }
                                        }
                                    }
                                }
                            }
                            if (!isDesktopUi) {
                                NativeSearchField(
                                    value = state.query,
                                    onValueChange = state::updateQuery,
                                    placeholder = stringResource(Res.string.cloud_search),
                                    enabled = !state.busy && state.folder != null,
                                    tag = "cloud-search",
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilledTonalButton(
                                        onClick = { state.selected?.let(::activate) },
                                        enabled = !state.busy && state.selected != null,
                                        shapes = ButtonDefaults.shapes(),
                                        modifier = Modifier.testTag("cloud-open-selected"),
                                    ) { Text(stringResource(Res.string.cloud_open_selected)) }
                                    FilledTonalButton(
                                        onClick = { newFolder = true },
                                        enabled = state.canCreateFolder,
                                        shapes = ButtonDefaults.shapes(),
                                        modifier = Modifier.testTag("cloud-new-folder"),
                                    ) { Text(stringResource(Res.string.providers_new_folder)) }
                                    FilledTonalButton(
                                        onClick = state::refresh,
                                        enabled = !state.busy,
                                        shapes = ButtonDefaults.shapes(),
                                        modifier = Modifier.testTag("cloud-refresh"),
                                    ) { Text(stringResource(Res.string.providers_reload)) }
                                }
                                if (state.busy) {
                                    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLow) {
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                            Text(stringResource(if (state.authenticating) Res.string.cloud_authorizing else Res.string.cloud_loading), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium)
                                            TextButton(onClick = state::cancel, modifier = Modifier.testTag("cloud-cancel")) { Text(stringResource(Res.string.providers_cancel)) }
                                        }
                                    }
                                }
                            }
                            state.problem?.let { CloudProblem(it) }
                            state.pendingHere?.let { intent ->
                                NativeStatusBanner(
                                    text = "${stringResource(Res.string.cloud_folder_uncertain)} · ${intent.name}",
                                    tone = NativeBannerTone.WARNING,
                                    icon = MonicaIcons.Field.security,
                                    trailing = {
                                        FilledTonalButton(onClick = { state.inspectFolder(intent) }, enabled = !state.busy, shapes = ButtonDefaults.shapes(),
                                            modifier = Modifier.testTag("cloud-inspect-folder")) { Text(stringResource(Res.string.cloud_inspect)) }
                                    },
                                )
                            }
                        }
                    }
                    if (accountsOnly) {
                        CloudAccounts(state, Modifier.weight(1f).fillMaxWidth(), onDisconnect = { disconnecting = it })
                    } else {
                        if (state.activeAccount == null) {
                            DesktopEmptyDetailPane(
                                icon = MonicaIcons.Action.sync,
                                title = stringResource(Res.string.cloud_choose_account),
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        } else {
                            val list = rememberLazyListState()
                            val files = state.displayed
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                LazyColumn(
                                    state = list,
                                    modifier = Modifier.fillMaxSize().padding(end = 12.dp).testTag("cloud-files"),
                                    contentPadding = PaddingValues(bottom = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(if (isDesktopUi) 2.dp else 6.dp),
                                ) {
                                    if (files.isEmpty() && !state.busy && (!isDesktopUi || state.problem == null)) {
                                        item {
                                            Text(stringResource(Res.string.cloud_empty), Modifier.padding(16.dp), color = colors.onSurfaceVariant)
                                        }
                                    }
                                    itemsIndexed(files, key = { _, file -> file.key.identity }) { index, file ->
                                        val rowFocus = remember { FocusRequester() }
                                        val interactions = remember { MutableInteractionSource() }
                                        val hovered by interactions.collectIsHoveredAsState()
                                        val isSelected = state.selection == file.key
                                        val rowShape = if (isDesktopUi) rememberConnectedRowShape(
                                            index, files.size, interactions, isSelected, innerRadius = 4.dp,
                                            reduceAnimations = reduceAnimations,
                                        ) else RoundedCornerShape(16.dp)
                                        val openLabel = stringResource(Res.string.providers_open)
                                        val detailLabel = stringResource(Res.string.cloud_details)
                                        val actions = listOf(
                                            DesktopMenuAction(openLabel, MonicaIcons.Navigation.forward, shortcut = DesktopMenuShortcut.OPEN, enabled = !state.busy && file.kind != CloudFileKind.UNSUPPORTED) { activate(file) },
                                            DesktopMenuAction(detailLabel, enabled = !state.busy) { details = file },
                                        )
                                        DesktopItemContextMenu(actions) {
                                            Surface(
                                                shape = rowShape,
                                                color = vaultRowColor(selected = isSelected, hovered = hovered),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(rowShape)
                                                    .testTag("cloud-file-${file.key.itemId}")
                                                    .focusRequester(rowFocus)
                                                    .semantics { selected = isSelected }
                                                    .rowMarker(interactions, !state.busy)
                                                    .onPreviewKeyEvent {
                                                        if (it.key == Key.Enter && !state.busy) { if (it.type == KeyEventType.KeyUp) activate(file); true } else false
                                                    }
                                                    .desktopItemClickable(
                                                        onClick = {
                                                            if (isDesktopUi) rowFocus.requestFocus()
                                                            state.select(file.key)
                                                        },
                                                        onDoubleClick = { activate(file) },
                                                        enabled = !state.busy,
                                                        desktopInteractionSource = interactions,
                                                    ),
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().vaultSelectionMark(isSelected).padding(horizontal = 14.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    Surface(
                                                        shape = if (isDesktopUi) selectionBadgeShape(isSelected || hovered) else RoundedCornerShape(12.dp),
                                                        color = if (isSelected) colors.primaryContainer else colors.secondaryContainer.copy(alpha = 0.75f),
                                                        contentColor = if (isSelected) colors.onPrimaryContainer else colors.onSecondaryContainer,
                                                        modifier = Modifier.size(38.dp),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                if (file.kind == CloudFileKind.FOLDER) MonicaIcons.Action.folder
                                                                else if (file.name.endsWith(".kdbx", ignoreCase = true)) MonicaIcons.Field.key
                                                                else MonicaIcons.Field.document,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(20.dp),
                                                            )
                                                        }
                                                    }
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(file.name, style = MaterialTheme.typography.titleSmall, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        Text(
                                                            stringResource(when (file.kind) {
                                                                CloudFileKind.FOLDER -> Res.string.cloud_folder
                                                                CloudFileKind.FILE -> Res.string.cloud_file
                                                                else -> Res.string.cloud_unsupported_item
                                                            }),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = colors.onSurfaceVariant,
                                                        )
                                                    }
                                                    var menu by remember { mutableStateOf(false) }
                                                    Box {
                                                        IconButton(onClick = { menu = true }, enabled = !state.busy, modifier = Modifier.testTag("cloud-actions-${file.key.itemId}")) {
                                                            Icon(MonicaIcons.Action.more, stringResource(Res.string.providers_actions), modifier = Modifier.size(18.dp))
                                                        }
                                                        MonicaDropdownMenu(menu, { menu = false }) {
                                                            actions.forEach { action ->
                                                                MonicaDropdownMenuItem(text = { Text(action.label) }, enabled = action.available, onClick = { menu = false; action.action() })
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                DesktopListScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                            }
                        }
                    }
                }
            }
        }
    }
    opening?.let { file -> CloudOpenDialog(state, file, { opening = null }) }
    state.transientOpening?.let { file -> CloudOpenDialog(state, file, { state.closeTransientOpening(cancelOperation = false) }) }
    state.savedOpening?.let { request -> CloudOpenDialog(state, request.file, { state.closeSavedOpening(cancelOperation = false) }, request) }
    state.forgettingLibrary?.let { value ->
        AlertDialog(
            onDismissRequest = state::closeForgetLibrary,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(value.name) },
            text = { Text(stringResource(Res.string.cloud_forget_library_note)) },
            confirmButton = {
                Button(
                    onClick = { state.forgetLibrary(value) },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    modifier = Modifier.testTag("cloud-forget-confirm"),
                ) { Text(stringResource(Res.string.providers_forget)) }
            },
            dismissButton = { TextButton(onClick = state::closeForgetLibrary, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
    if (newFolder) CloudNameDialog(state) { newFolder = false }
    details?.let { file ->
        AlertDialog(
            onDismissRequest = { details = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.cloud_details)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(file.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(file.key.itemId, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    file.sizeBytes?.let { Text(stringResource(Res.string.cloud_size, it.toString()), style = MaterialTheme.typography.bodyMedium) }
                    file.modifiedAt?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                    if (file.kind == CloudFileKind.UNSUPPORTED) Text(stringResource(Res.string.cloud_unsupported_note), color = colors.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { details = null }) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
    disconnecting?.let { account ->
        AlertDialog(
            onDismissRequest = { disconnecting = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.cloud_disconnect)) },
            text = { Text(stringResource(Res.string.cloud_disconnect_note)) },
            confirmButton = {
                Button(
                    onClick = { state.disconnect(account); disconnecting = null },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { Text(stringResource(Res.string.cloud_disconnect)) }
            },
            dismissButton = { TextButton(onClick = { disconnecting = null }) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
    state.folderReview?.let { review ->
        AlertDialog(
            onDismissRequest = state::closeFolderReview,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.cloud_inspect)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.cloud_review_note))
                    Text(review.intent.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (review.matches.isEmpty()) Text(stringResource(Res.string.cloud_no_matches), color = colors.onSurfaceVariant)
                    review.matches.forEach {
                        Text(it.name, style = MaterialTheme.typography.bodyMedium)
                        Text(it.key.itemId, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { state.acknowledgeFolder(review) },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("cloud-acknowledge-folder"),
                ) { Text(stringResource(Res.string.cloud_acknowledge)) }
            },
            dismissButton = { TextButton(onClick = state::closeFolderReview, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
}

@Composable
private fun CloudDesktopToolbar(
    state: CloudWorkspaceState,
    backButton: @Composable () -> Unit,
    onLock: () -> Unit,
    onNewFolder: () -> Unit,
) {
    val account = state.activeAccount
    DesktopPageToolbar(
        leading = { compact, _ ->
            backButton()
            if (!compact || account == null) Column {
                Text(stringResource(Res.string.cloud_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                account?.let {
                    Text(it.email, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        search = if (account == null) null else { wide ->
            DesktopToolbarSearch(state.query, state::updateQuery, stringResource(Res.string.cloud_search), wide,
                enabled = !state.busy && state.folder != null, searchTag = "cloud-search", clearTag = "cloud-search-clear")
        },
        actions = { _, wide ->
            if (account != null) DesktopToolbarAdd(
                label = stringResource(Res.string.providers_new_folder), enabled = state.canCreateFolder,
                compact = !wide, modifier = Modifier.testTag("cloud-new-folder"), onClick = onNewFolder,
            )
            if (state.busy) {
                val cancel = stringResource(Res.string.providers_cancel)
                val loading = stringResource(if (state.authenticating) Res.string.cloud_authorizing else Res.string.cloud_loading)
                DesktopTooltip("$loading · $cancel") {
                    IconButton(state::cancel, Modifier.testTag("cloud-cancel")) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
                            Icon(MonicaIcons.Action.clear, cancel, Modifier.size(16.dp))
                        }
                    }
                }
            } else {
                val refresh = stringResource(Res.string.providers_reload)
                DesktopTooltip(refresh) {
                    IconButton(state::refresh, modifier = Modifier.testTag("cloud-refresh")) {
                        Icon(MonicaIcons.Action.refresh, refresh)
                    }
                }
            }
            val lock = stringResource(Res.string.providers_lock)
            DesktopTooltip(lock) {
                IconButton(onLock, Modifier.testTag("cloud-lock")) { Icon(MonicaIcons.Navigation.passwords, lock) }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun CloudAccounts(state: CloudWorkspaceState, modifier: Modifier, onDisconnect: (CloudAccountView) -> Unit) {
    val list = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(end = 10.dp),
            contentPadding = PaddingValues(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(stringResource(Res.string.cloud_intro), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            CloudProvider.entries.forEach { provider ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (provider == CloudProvider.ONEDRIVE) "OneDrive" else "Google Drive", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        FilledTonalButton(
                            onClick = { state.signIn(provider) },
                            enabled = !state.busy && state.configured(provider),
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().testTag("cloud-sign-in-$provider"),
                        ) { Text(stringResource(Res.string.cloud_sign_in)) }
                        if (!state.configured(provider)) Text(stringResource(Res.string.cloud_configuration), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                items(state.accounts.filter { it.provider == provider }, key = { it.identity }) { account ->
                    val active = state.activeAccount?.identity == account.identity
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (active) colors.secondaryContainer else colors.surfaceContainerLow,
                        modifier = Modifier.semantics { selected = active },
                    ) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { state.browse(account) },
                                enabled = !state.busy,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth().testTag("cloud-account-${account.identity}"),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(account.name.ifBlank { account.email }, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    if (account.name.isNotBlank() && account.email.isNotBlank() && account.name != account.email) {
                                        Text(account.email, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                TextButton(onClick = { state.signIn(provider, account) }, enabled = !state.busy && state.configured(provider)) { Text(stringResource(Res.string.cloud_reauthorize)) }
                                TextButton(onClick = { onDisconnect(account) }, enabled = !state.busy, colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) { Text(stringResource(Res.string.cloud_disconnect)) }
                            }
                        }
                    }
                }
            }
            if (state.libraries.isNotEmpty()) {
                item { Text(stringResource(Res.string.cloud_saved_libraries), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp)) }
                items(state.libraries, key = { "library:${it.key.identity}" }) { library ->
                    val actions = listOf(
                        DesktopMenuAction(stringResource(Res.string.providers_open), shortcut = DesktopMenuShortcut.OPEN, enabled = !state.busy) { state.openSaved(library) },
                        DesktopMenuAction(stringResource(Res.string.providers_edit_connection), enabled = !state.busy) { state.openSaved(library, forceCredentials = true) },
                        DesktopMenuAction(stringResource(Res.string.providers_forget), enabled = !state.busy) { state.askForgetLibrary(library) },
                    )
                    DesktopItemContextMenu(actions) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surfaceContainer,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = { state.openSaved(library) },
                                    enabled = !state.busy,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.fillMaxWidth().testTag("cloud-library-${library.key.itemId}"),
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(library.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                        if (!library.hasAccount) Text(stringResource(Res.string.cloud_library_account_missing), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (library.description.isNotBlank()) Text(library.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    TextButton(onClick = { state.openSaved(library, forceCredentials = true) }, enabled = !state.busy) { Text(stringResource(Res.string.providers_edit_connection)) }
                                    TextButton(onClick = { state.askForgetLibrary(library) }, enabled = !state.busy, colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) { Text(stringResource(Res.string.providers_forget)) }
                                }
                            }
                        }
                    }
                }
            }
            if (!isDesktopUi && state.activeAccount == null) {
                if (state.busy) item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(if (state.authenticating) Res.string.cloud_authorizing else Res.string.cloud_loading), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = state::cancel) { Text(stringResource(Res.string.providers_cancel)) }
                    }
                }
                state.problem?.let { problem -> item { CloudProblem(problem) } }
            }
        }
        DesktopListScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun CloudProblem(problem: CloudUiProblem) {
    val message = when (problem) {
        CloudUiProblem.CONFIGURATION -> Res.string.cloud_configuration
        CloudUiProblem.KDBX_RESOURCE_LIMIT -> Res.string.providers_error_kdbx_limit
        CloudUiProblem.KDBX_INVALID_FORMAT -> Res.string.providers_error_kdbx_format
        CloudUiProblem.AUTHENTICATION -> Res.string.cloud_authentication
        CloudUiProblem.ACCOUNT_CHANGED -> Res.string.cloud_account_changed
        CloudUiProblem.UNSUPPORTED -> Res.string.cloud_unsupported_note
        CloudUiProblem.CONFLICT -> Res.string.cloud_conflict
        CloudUiProblem.UNCERTAIN -> Res.string.cloud_folder_uncertain
        CloudUiProblem.INVALID_NAME -> Res.string.cloud_invalid_name
        CloudUiProblem.NETWORK -> Res.string.cloud_network
    }
    NativeStatusBanner(
        text = stringResource(message),
        tone = NativeBannerTone.ERROR,
        icon = MonicaIcons.Field.security,
        modifier = Modifier.testTag("cloud-problem"),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CloudNameDialog(state: CloudWorkspaceState, dismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = dismiss,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.providers_new_folder)) },
        text = {
            OutlinedTextField(
                name, { name = it.take(255) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                label = { Text(stringResource(Res.string.providers_name)) },
                modifier = Modifier.fillMaxWidth().testTag("cloud-folder-name"),
            )
        },
        confirmButton = {
            Button(
                onClick = { state.createFolder(name); dismiss() },
                enabled = state.canCreateFolder && validCloudFolderName(name),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("cloud-folder-save"),
            ) { Text(stringResource(Res.string.providers_save)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.providers_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CloudOpenDialog(state: CloudWorkspaceState, file: CloudFileMetadata, dismiss: () -> Unit, saved: CloudLibraryOpen? = null) {
    var password by remember { mutableStateOf(TextFieldValue()) }
    var passwordVisible by remember { mutableStateOf(false) }
    var keyBytes by remember { mutableStateOf<ByteArray?>(null) }
    var keyName by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(saved?.library?.name ?: file.name.substringBeforeLast('.')) }
    var description by remember { mutableStateOf(saved?.library?.description.orEmpty()) }
    var saveConnection by remember { mutableStateOf(true) }
    var rememberPassword by remember { mutableStateOf(saved?.library?.rememberedPassword == true) }
    var keepKeyCopy by remember { mutableStateOf(saved?.library?.rememberedKeyFile == true) }
    val enterPolicy = remember { VaultPasswordEnterPolicy() }
    DisposableEffect(file) { onDispose { keyBytes?.fill(0); keyBytes = null; password = TextFieldValue() } }
    val passwordReady = if (saved != null) !saved.needsPassword || password.text.isNotEmpty()
        else password.text.isNotEmpty() || keyBytes != null
    val canSubmit = !state.busy && (!saveConnection || name.trim().isNotEmpty()) &&
        (saved?.needsKeyFile != true || keyBytes != null) && passwordReady
    fun submit() {
        if (!canSubmit) return
        val key = keyBytes; keyBytes = null
        val options = if (saveConnection) CloudLibraryOptions(name.trim(), description, rememberPassword, keepKeyCopy) else null
        if (saved == null) state.openNative(file, password.text, key, options)
        else state.unlockSaved(saved, if (password.text.isNotEmpty() || saved.needsPassword) password.text else null, key, options)
        password = TextFieldValue(); dismiss()
    }
    AlertDialog(
        onDismissRequest = { state.cancel(); dismiss() },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.cloud_native_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(name, { name = it.take(255) }, enabled = !state.busy, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text(stringResource(Res.string.providers_name)) }, modifier = Modifier.fillMaxWidth().testTag("cloud-library-name"))
                OutlinedTextField(description, { description = it.take(4096) }, enabled = !state.busy, shape = RoundedCornerShape(16.dp), label = { Text(stringResource(Res.string.cloud_description)) }, modifier = Modifier.fillMaxWidth().testTag("cloud-library-description"))
                MasterPasswordInput(password, { value, _ -> password = value }, stringResource(Res.string.providers_password), !state.busy, passwordVisible,
                    { passwordVisible = !passwordVisible }, ::submit, enterPolicy, Modifier.testTag("cloud-unlock-password"))
                if (saved?.library?.rememberedPassword == true) Text(stringResource(Res.string.cloud_password_kept), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                FilledTonalButton(
                    onClick = { state.chooseKeyFile { selected -> keyBytes?.fill(0); keyBytes = selected.bytes; keyName = selected.displayName } },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.providers_key_file)) }
                if (saved?.needsKeyFile == true) Text(stringResource(Res.string.cloud_key_required), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (keyBytes != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(keyName, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { keyBytes?.fill(0); keyBytes = null; keyName = ""; keepKeyCopy = false }) { Text(stringResource(Res.string.cloud_remove_key)) }
                }
                CloudLibraryOption(stringResource(Res.string.cloud_save_connection), saveConnection, !state.busy, "cloud-save-connection") { saveConnection = it }
                CloudLibraryOption(stringResource(Res.string.cloud_remember_password), rememberPassword, !state.busy && saveConnection, "cloud-remember-password") { rememberPassword = it }
                CloudLibraryOption(stringResource(Res.string.cloud_keep_key_copy), keepKeyCopy, !state.busy && saveConnection && (keyBytes != null || saved?.library?.rememberedKeyFile == true), "cloud-keep-key-copy") { keepKeyCopy = it }
                Text(stringResource(Res.string.cloud_credentials_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(
                onClick = ::submit,
                enabled = canSubmit,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("cloud-unlock-confirm"),
            ) { Text(stringResource(Res.string.providers_open)) }
        },
        dismissButton = { TextButton(onClick = { state.cancel(); dismiss() }) { Text(stringResource(Res.string.providers_cancel)) } },
    )
}

@Composable
private fun CloudLibraryOption(label: String, checked: Boolean, enabled: Boolean, tag: String, change: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().testTag(tag).rowMarker(source, enabled)
            .toggleable(interactionSource = source, indication = null, value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = change)
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}
