package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    Scaffold(modifier.testTag("cloud-workspace"), topBar = {
        TopAppBar(title = { Text(stringResource(Res.string.cloud_title)) }, navigationIcon = {
            IconButton(onClick = state::back, modifier = Modifier.testTag("cloud-back")) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) }
        }, actions = { TextButton(onClick = onLock, modifier = Modifier.testTag("cloud-lock")) { Text(stringResource(Res.string.providers_lock)) } })
    }) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            Row(Modifier.fillMaxSize().padding(horizontal = if (wide) 24.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                if (wide) CloudAccounts(state, Modifier.width(260.dp).fillMaxHeight(), onDisconnect = { disconnecting = it })
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!wide && state.activeAccount == null) { CloudAccounts(state, Modifier.weight(1f).fillMaxWidth(), onDisconnect = { disconnecting = it }) }
                    else {
                        val breadcrumbModifier = if (reduceAnimations) Modifier else Modifier.animateContentSize()
                        FlowRow(breadcrumbModifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.path.forEach { folder -> TextButton(onClick = { state.navigate(folder) }, enabled = !state.busy) { Text(folder.name, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
                        }
                        OutlinedTextField(state.query, state::updateQuery, label = { Text(stringResource(Res.string.cloud_search)) },
                            singleLine = true, enabled = !state.busy && state.folder != null, modifier = Modifier.fillMaxWidth().testTag("cloud-search"))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(onClick = { state.selected?.let(::activate) }, enabled = !state.busy && state.selected != null, modifier = Modifier.testTag("cloud-open-selected")) { Text(stringResource(Res.string.cloud_open_selected)) }
                            OutlinedButton(onClick = { newFolder = true }, enabled = state.canCreateFolder, modifier = Modifier.testTag("cloud-new-folder")) { Text(stringResource(Res.string.providers_new_folder)) }
                            OutlinedButton(onClick = state::refresh, enabled = !state.busy, modifier = Modifier.testTag("cloud-refresh")) { Text(stringResource(Res.string.providers_reload)) }
                        }
                        if (state.busy) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp)); Text(stringResource(if (state.authenticating) Res.string.cloud_authorizing else Res.string.cloud_loading), Modifier.weight(1f).padding(horizontal = 12.dp))
                            TextButton(onClick = state::cancel, modifier = Modifier.testTag("cloud-cancel")) { Text(stringResource(Res.string.providers_cancel)) }
                        }
                        state.problem?.let { CloudProblem(it) }
                        state.pendingHere?.let { intent -> Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.large) {
                            Column(Modifier.padding(16.dp)) {
                                Text(stringResource(Res.string.cloud_folder_uncertain)); Text(intent.name, style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = { state.inspectFolder(intent) }, enabled = !state.busy, modifier = Modifier.testTag("cloud-inspect-folder")) { Text(stringResource(Res.string.cloud_inspect)) }
                            }
                        } }
                        if (state.activeAccount == null) Text(stringResource(Res.string.cloud_choose_account))
                        else {
                            val list = rememberLazyListState()
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(end = 12.dp).testTag("cloud-files"), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (state.displayed.isEmpty() && !state.busy) item { Text(stringResource(Res.string.cloud_empty), Modifier.padding(16.dp)) }
                                    items(state.displayed, key = { it.key.identity }) { file ->
                                        val rowFocus = remember { FocusRequester() }
                                        val openLabel = stringResource(Res.string.providers_open)
                                        val detailLabel = stringResource(Res.string.cloud_details)
                                        val actions = listOf(
                                            DesktopMenuAction(openLabel, MonicaIcons.Navigation.forward, shortcut = DesktopMenuShortcut.OPEN, enabled = !state.busy && file.kind != CloudFileKind.UNSUPPORTED) { activate(file) },
                                            DesktopMenuAction(detailLabel, enabled = !state.busy) { details = file })
                                        DesktopItemContextMenu(actions) {
                                            Surface(shape = MaterialTheme.shapes.large, color = if (state.selection == file.key) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier.fillMaxWidth().testTag("cloud-file-${file.key.itemId}").focusRequester(rowFocus).semantics { selected = state.selection == file.key }.onPreviewKeyEvent {
                                                    if (it.key == Key.Enter && !state.busy) { if (it.type == KeyEventType.KeyUp) activate(file); true } else false
                                                }.desktopItemClickable(onClick = {
                                                    if (isDesktopUi) rowFocus.requestFocus()
                                                    state.select(file.key)
                                                }, onDoubleClick = { activate(file) }, enabled = !state.busy)) {
                                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(if (file.kind == CloudFileKind.FOLDER) MonicaIcons.Action.folder else MonicaIcons.Action.generate, null)
                                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                                        Text(file.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        Text(stringResource(when (file.kind) { CloudFileKind.FOLDER -> Res.string.cloud_folder; CloudFileKind.FILE -> Res.string.cloud_file; else -> Res.string.cloud_unsupported_item }), style = MaterialTheme.typography.bodySmall)
                                                    }
                                                    var menu by remember { mutableStateOf(false) }
                                                    Box {
                                                        IconButton(onClick = { menu = true }, enabled = !state.busy, modifier = Modifier.testTag("cloud-actions-${file.key.itemId}")) { Icon(MonicaIcons.Action.more, stringResource(Res.string.providers_actions)) }
                                                        MonicaDropdownMenu(menu, { menu = false }) { actions.forEach { action -> MonicaDropdownMenuItem(text = { Text(action.label) }, enabled = action.available, onClick = { menu = false; action.action() }) } }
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
    state.forgettingLibrary?.let { value -> AlertDialog(onDismissRequest = state::closeForgetLibrary,
        title = { Text(value.name) }, text = { Text(stringResource(Res.string.cloud_forget_library_note)) },
        confirmButton = { TextButton(onClick = { state.forgetLibrary(value) }, enabled = !state.busy, modifier = Modifier.testTag("cloud-forget-confirm")) { Text(stringResource(Res.string.providers_forget)) } },
        dismissButton = { TextButton(onClick = state::closeForgetLibrary, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } }) }
    if (newFolder) CloudNameDialog(state) { newFolder = false }
    details?.let { file -> AlertDialog(onDismissRequest = { details = null }, title = { Text(stringResource(Res.string.cloud_details)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(file.name); Text(file.key.itemId, style = MaterialTheme.typography.bodySmall)
            file.sizeBytes?.let { Text(stringResource(Res.string.cloud_size, it.toString())) }
            file.modifiedAt?.let { Text(it) }
            if (file.kind == CloudFileKind.UNSUPPORTED) Text(stringResource(Res.string.cloud_unsupported_note))
        }
    }, confirmButton = { TextButton(onClick = { details = null }) { Text(stringResource(Res.string.providers_cancel)) } }) }
    disconnecting?.let { account -> AlertDialog(onDismissRequest = { disconnecting = null }, title = { Text(stringResource(Res.string.cloud_disconnect)) }, text = { Text(stringResource(Res.string.cloud_disconnect_note)) },
        confirmButton = { TextButton(onClick = { state.disconnect(account); disconnecting = null }, enabled = !state.busy) { Text(stringResource(Res.string.cloud_disconnect)) } },
        dismissButton = { TextButton(onClick = { disconnecting = null }) { Text(stringResource(Res.string.providers_cancel)) } }) }
    state.folderReview?.let { review -> AlertDialog(onDismissRequest = state::closeFolderReview, title = { Text(stringResource(Res.string.cloud_inspect)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(Res.string.cloud_review_note)); Text(review.intent.name)
            if (review.matches.isEmpty()) Text(stringResource(Res.string.cloud_no_matches))
            review.matches.forEach { Text(it.name); Text(it.key.itemId, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = { TextButton(onClick = { state.acknowledgeFolder(review) }, enabled = !state.busy, modifier = Modifier.testTag("cloud-acknowledge-folder")) { Text(stringResource(Res.string.cloud_acknowledge)) } },
        dismissButton = { TextButton(onClick = state::closeFolderReview, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } }) }
}

@Composable
private fun CloudAccounts(state: CloudWorkspaceState, modifier: Modifier, onDisconnect: (CloudAccountView) -> Unit) {
    val list = rememberLazyListState()
    Box(modifier) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(end = 12.dp), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(stringResource(Res.string.cloud_intro), style = MaterialTheme.typography.bodyMedium) }
            CloudProvider.entries.forEach { provider ->
                item {
                    Text(if (provider == CloudProvider.ONEDRIVE) "OneDrive" else "Google Drive", style = MaterialTheme.typography.titleLarge)
                    FilledTonalButton(onClick = { state.signIn(provider) }, enabled = !state.busy && state.configured(provider), modifier = Modifier.fillMaxWidth().testTag("cloud-sign-in-$provider")) { Text(stringResource(Res.string.cloud_sign_in)) }
                    if (!state.configured(provider)) Text(stringResource(Res.string.cloud_configuration), style = MaterialTheme.typography.bodySmall)
                }
                items(state.accounts.filter { it.provider == provider }, key = { it.identity }) { account ->
                    Column(Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { state.browse(account) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("cloud-account-${account.identity}")) {
                            Column { Text(account.name.ifBlank { account.email }, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(account.email, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        Row {
                            TextButton(onClick = { state.signIn(provider, account) }, enabled = !state.busy && state.configured(provider)) { Text(stringResource(Res.string.cloud_reauthorize)) }
                            TextButton(onClick = { onDisconnect(account) }, enabled = !state.busy) { Text(stringResource(Res.string.cloud_disconnect)) }
                        }
                    }
                }
            }
            if (state.libraries.isNotEmpty()) {
                item { Text(stringResource(Res.string.cloud_saved_libraries), style = MaterialTheme.typography.titleLarge) }
                items(state.libraries, key = { "library:${it.key.identity}" }) { library ->
                    val actions = listOf(
                        DesktopMenuAction(stringResource(Res.string.providers_open), shortcut = DesktopMenuShortcut.OPEN, enabled = !state.busy) { state.openSaved(library) },
                        DesktopMenuAction(stringResource(Res.string.providers_edit_connection), enabled = !state.busy) { state.openSaved(library, forceCredentials = true) },
                        DesktopMenuAction(stringResource(Res.string.providers_forget), enabled = !state.busy) { state.askForgetLibrary(library) })
                    DesktopItemContextMenu(actions) {
                        Column {
                            OutlinedButton(onClick = { state.openSaved(library) }, enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth().testTag("cloud-library-${library.key.itemId}")) {
                                Column { Text(library.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (!library.hasAccount) Text(stringResource(Res.string.cloud_library_account_missing), style = MaterialTheme.typography.bodySmall) }
                            }
                            if (library.description.isNotBlank()) Text(library.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row {
                                TextButton(onClick = { state.openSaved(library, forceCredentials = true) }, enabled = !state.busy) { Text(stringResource(Res.string.providers_edit_connection)) }
                                TextButton(onClick = { state.askForgetLibrary(library) }, enabled = !state.busy) { Text(stringResource(Res.string.providers_forget)) }
                            }
                        }
                    }
                }
            }
            if (state.activeAccount == null) {
                if (state.busy) item { Text(stringResource(if (state.authenticating) Res.string.cloud_authorizing else Res.string.cloud_loading)); TextButton(onClick = state::cancel) { Text(stringResource(Res.string.providers_cancel)) } }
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
        CloudUiProblem.AUTHENTICATION -> Res.string.cloud_authentication
        CloudUiProblem.ACCOUNT_CHANGED -> Res.string.cloud_account_changed
        CloudUiProblem.UNSUPPORTED -> Res.string.cloud_unsupported_note
        CloudUiProblem.CONFLICT -> Res.string.cloud_conflict
        CloudUiProblem.UNCERTAIN -> Res.string.cloud_folder_uncertain
        CloudUiProblem.INVALID_NAME -> Res.string.cloud_invalid_name
        CloudUiProblem.NETWORK -> Res.string.cloud_network
    }
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.large) { Text(stringResource(message), Modifier.padding(16.dp).testTag("cloud-problem")) }
}

@Composable
private fun CloudNameDialog(state: CloudWorkspaceState, dismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(Res.string.providers_new_folder)) }, text = {
        OutlinedTextField(name, { name = it.take(255) }, singleLine = true, label = { Text(stringResource(Res.string.providers_name)) }, modifier = Modifier.testTag("cloud-folder-name"))
    }, confirmButton = { TextButton(onClick = { state.createFolder(name); dismiss() }, enabled = state.canCreateFolder && validCloudFolderName(name), modifier = Modifier.testTag("cloud-folder-save")) { Text(stringResource(Res.string.providers_save)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.providers_cancel)) } })
}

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
    AlertDialog(onDismissRequest = { state.cancel(); dismiss() }, title = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.cloud_native_note))
            OutlinedTextField(name, { name = it.take(255) }, enabled = !state.busy, singleLine = true, label = { Text(stringResource(Res.string.providers_name)) }, modifier = Modifier.fillMaxWidth().testTag("cloud-library-name"))
            OutlinedTextField(description, { description = it.take(4096) }, enabled = !state.busy, label = { Text(stringResource(Res.string.cloud_description)) }, modifier = Modifier.fillMaxWidth().testTag("cloud-library-description"))
            MasterPasswordInput(password, { value, _ -> password = value }, stringResource(Res.string.providers_password), !state.busy, passwordVisible,
                { passwordVisible = !passwordVisible }, ::submit, enterPolicy, Modifier.testTag("cloud-unlock-password"))
            if (saved?.library?.rememberedPassword == true) Text(stringResource(Res.string.cloud_password_kept), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { state.chooseKeyFile { selected -> keyBytes?.fill(0); keyBytes = selected.bytes; keyName = selected.displayName } }, enabled = !state.busy) { Text(stringResource(Res.string.providers_key_file)) }
            if (saved?.needsKeyFile == true) Text(stringResource(Res.string.cloud_key_required))
            if (keyBytes != null) Row(verticalAlignment = Alignment.CenterVertically) { Text(keyName, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis); TextButton(onClick = { keyBytes?.fill(0); keyBytes = null; keyName = ""; keepKeyCopy = false }) { Text(stringResource(Res.string.cloud_remove_key)) } }
            CloudLibraryOption(stringResource(Res.string.cloud_save_connection), saveConnection, !state.busy, "cloud-save-connection") { saveConnection = it }
            CloudLibraryOption(stringResource(Res.string.cloud_remember_password), rememberPassword, !state.busy && saveConnection, "cloud-remember-password") { rememberPassword = it }
            CloudLibraryOption(stringResource(Res.string.cloud_keep_key_copy), keepKeyCopy, !state.busy && saveConnection && (keyBytes != null || saved?.library?.rememberedKeyFile == true), "cloud-keep-key-copy") { keepKeyCopy = it }
            Text(stringResource(Res.string.cloud_credentials_note), style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = ::submit, enabled = canSubmit, modifier = Modifier.testTag("cloud-unlock-confirm")) { Text(stringResource(Res.string.providers_open)) } },
        dismissButton = { TextButton(onClick = { state.cancel(); dismiss() }) { Text(stringResource(Res.string.providers_cancel)) } })
}

@Composable
private fun CloudLibraryOption(label: String, checked: Boolean, enabled: Boolean, tag: String, change: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().testTag(tag).rowMarker(source, enabled).toggleable(interactionSource = source, indication = null, value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = change).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled); Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}
