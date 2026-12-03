package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.platform.LocalAppResumed
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MdbxWorkspaceScreen(state: MdbxWorkspaceState, modifier: Modifier = Modifier, reduceAnimations: Boolean = false,
    app: com.monicapass.kmp.presentation.VaultAppState? = null, onClose: () -> Unit = state::hide) {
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
            folder == null -> AlertDialog(onDismissRequest = providers::consumeCreateLogin,
                title = { Text(stringResource(Res.string.v2_select_folder)) },
                text = { LazyColumn {
                    items(state.folders.filterNot { it.deleted }, key = { it.id }) { choice ->
                        TextButton({ selectedForCreate = choice.id }) { Text(folderTree.ancestors(choice.id).joinToString(" / ") { it.title }) }
                    }
                } }, confirmButton = { TextButton(providers::consumeCreateLogin) { Text(stringResource(Res.string.cancel)) } })
            else -> LaunchedEffect(target, folder.id, state.folder, state.problem) {
                if (state.folder == folder) {
                    providers.consumeCreateLogin()
                    state.closeDetail()
                    editor = true
                } else if (state.problem == null) state.select(folder) else providers.consumeCreateLogin()
            }
        }
    }
    var tokenEditor by remember { mutableStateOf(false) }
    var previewAttachment by remember { mutableStateOf<MdbxAttachment?>(null) }
    var copyNative by remember { mutableStateOf<MdbxDetail?>(null) }
    var deletion by remember { mutableStateOf<MdbxItem?>(null) }
    val focused = LocalAppResumed.current
    val retainSelection = com.monicapass.kmp.ui.platform.LocalRetainMdbxSelection.current
    val keepSelection = retainSelection && state.selectionPending
    val folderIndex = folderTree
    SideEffect { state.updateForeground(focused, retainOwnedSelection = retainSelection) }
    LaunchedEffect(focused, keepSelection) {
        if (!focused && !keepSelection) {
            state.lock(); connect = null; createFolder = false; editor = false; tokenEditor = false; deletion = null; previewAttachment = null; copyNative = null
        }
    }
    val editing = editor || tokenEditor || createFolder || deletion != null || connect != null || previewAttachment != null ||
        copyNative != null || state.detail != null || state.loginProject != null || state.folderReview != null ||
        state.passkeySources != null || state.snapshots != null || state.history != null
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
    fun select(create: Boolean) { state.choose(create) { connect = it to create } }
    Scaffold(modifier, topBar = {
        TopAppBar(title = { Text(state.connection?.name ?: stringResource(Res.string.mdbx_pc_title)) },
            navigationIcon = { IconButton(onClick = { if (state.folder != null || state.tokenCollection) state.back() else onClose() }, enabled = !state.busy,
                modifier = Modifier.testTag("mdbx-back")) {
                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
            } }, actions = {
                if (state.unlocked) {
                    if (app != null) IconButton(onClick = { state.returnToPasswords(); app.providers.hide() }, enabled = !state.busy) {
                        Icon(MonicaIcons.Navigation.back, stringResource(Res.string.providers_back_local))
                    }
                    if (!state.identityRecovery) TextButton(onClick = { state.showSnapshots() }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-snapshots-open")) {
                        Text(stringResource(Res.string.mdbx_pc_snapshots))
                    }
                    IconButton(onClick = { state.showHistory() }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-history-open")) { Icon(MonicaIcons.Action.history, stringResource(Res.string.providers_history)) }
                    IconButton(onClick = state::refresh, enabled = !state.busy) { Icon(MonicaIcons.Action.refresh, stringResource(Res.string.providers_reload)) }
                    TextButton(onClick = { state.lock() }) { Text(stringResource(Res.string.providers_lock)) }
                }
            })
    }, bottomBar = {
        if (!state.unlocked) MdbxOpenCreateActions(!state.busy, { select(false) }, { select(true) })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("mdbx-busy"))
            state.problem?.let { MdbxError(it) }
            if (state.identityRecovery) Text(stringResource(if (state.explicitlyReadOnly) Res.string.providers_read_only else Res.string.mdbx_identity_read_only), modifier = Modifier.padding(vertical = 8.dp).testTag("mdbx-identity-read-only"))
            val hasDatabaseTools = state.remoteSyncAvailable || state.unlocked &&
                (state.canExportBackup || state.folder != null && !state.tokenCollection)
            if (hasDatabaseTools && (!state.identityRecovery || state.unlocked && state.canExportBackup)) NativeWorkspaceTools(stringResource(Res.string.workspace_database_tools)) {
                if (!state.identityRecovery) MdbxRemoteSyncPanel(state) { connect = it to false }
                if (state.unlocked && state.folder != null && !state.tokenCollection) {
                    TextButton(onClick = state::chooseLocalSteam, enabled = !state.busy && !state.trash && state.canCreate,
                        modifier = Modifier.testTag("mdbx-copy-steam-in")) { Text(stringResource(Res.string.mdbx_pc_copy_steam_in)) }
                }
                if (state.unlocked && state.canExportBackup) TextButton(onClick = state::exportBackup, enabled = !state.busy,
                    modifier = Modifier.testTag("mdbx-complete-backup")) { Text(stringResource(Res.string.mdbx_complete_backup)) }
            }
            if (state.unlocked && state.pendingOperations.isNotEmpty()) MdbxRecoveryOperations(state)
            if (state.copiedSteam) Text(stringResource(Res.string.mdbx_pc_copy_done), color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 8.dp))
            if (state.recoveryPath != null) Text(stringResource(Res.string.mdbx_pc_recovery_saved),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
            if (!state.unlocked) {
                if (state.saved.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(MonicaIcons.Action.folder, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(Res.string.mdbx_pc_intro), style = MaterialTheme.typography.bodyLarge)
                    }
                } else LazyVerticalGrid(GridCells.Adaptive(156.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                    Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.saved, key = { it.location }) { saved ->
                        Card(onClick = { connect = saved to false }, enabled = !state.busy, shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier.fillMaxWidth().testTag("mdbx-saved-${saved.name}")) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(MonicaIcons.Action.folder, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(saved.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, minLines = 2)
                                Text("MDBX", style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(Res.string.mdbx_pc_locked), style = MaterialTheme.typography.bodySmall, minLines = 2)
                            }
                        }
                    }
                }
            } else {
                if (state.connection?.privateWorkingCopy == true) Text(stringResource(Res.string.mdbx_private_working_copy), style = MaterialTheme.typography.bodySmall)
                if (state.exportedBackup != null) Text(stringResource(Res.string.mdbx_complete_backup_saved), modifier = Modifier.testTag("mdbx-complete-backup-saved"))
                if (!state.identityRecovery && (state.treeIntent != null || !state.trash && state.folder != null && state.saved.any { it.location != state.connection?.location }))
                    MdbxTreeTransferActions(state)
                if (state.passkeyIntent != null) MdbxPasskeyRecovery(state)
                if (state.tokenCollection) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(state.trash, onClick = state::toggleTrash, enabled = !state.busy,
                            modifier = Modifier.testTag("mdbx-token-trash-filter"), label = { Text(stringResource(Res.string.providers_trash)) })
                        TextButton(state::closeTokenCollection, enabled = !state.busy) { Text(stringResource(Res.string.mdbx_pc_title)) }
                    }
                    MdbxApiTokenCollection(state, Modifier.weight(1f), reduceAnimations)
                } else {
                OutlinedTextField(state.query, { state.query = it.take(256) }, singleLine = true,
                    placeholder = { Text(stringResource(Res.string.providers_search)) }, shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("mdbx-search"))
                NativeWorkspaceTools(stringResource(Res.string.workspace_item_tools)) {
                    if (!state.identityRecovery) TextButton(onClick = { state.showTokenCollection() }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-collection")) {
                        Text(stringResource(Res.string.mdbx_token_collection))
                    }
                    TextButton(onClick = { createFolder = true }, enabled = !state.busy && !state.trash && state.canCreate) { Text(stringResource(Res.string.providers_new_folder)) }
                    if (state.folder != null) {
                        FilledTonalButton(onClick = { state.closeDetail(); editor = true }, enabled = !state.busy && !state.trash && state.canCreate) { Text(stringResource(Res.string.providers_new_entry)) }
                        TextButton(onClick = { state.closeDetail(); tokenEditor = true }, enabled = !state.busy && !state.trash && state.canCreate,
                            modifier = Modifier.testTag("mdbx-new-token")) { Text(stringResource(Res.string.mdbx_pc_token_add)) }
                        TextButton(onClick = state::choosePasskeys, enabled = !state.busy && !state.trash && state.canCreate && state.passkeyIntent == null,
                            modifier = Modifier.testTag("mdbx-passkey-transfer")) { Text(stringResource(Res.string.passkey)) }
                    }
                    FilterChip(state.trash, onClick = state::toggleTrash, enabled = !state.busy, label = { Text(stringResource(Res.string.providers_trash)) })
                }
                Box(Modifier.fillMaxWidth().then(if (reduceAnimations || !com.monicapass.kmp.ui.materialMotionEnabled()) Modifier else Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec()))) {
                    state.folder?.let { current -> Text(folderIndex.ancestors(current.id).joinToString(" / ") { it.title },
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp)) }
                }
                val folders = (if (state.trash && state.folder == null) state.folders.filter { it.deleted } else if (state.trash) emptyList() else folderIndex.children(state.folder?.id)).filter { it.title.contains(state.query, true) }
                val entries = if (state.folder == null) emptyList() else state.items.filter { it.title.contains(state.query, true) }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (state.query.isNotEmpty() && folders.isEmpty() && entries.isEmpty() && !state.busy && !state.hasMore) item {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(Res.string.no_results))
                            TextButton(onClick = { state.query = "" }, modifier = Modifier.testTag("mdbx-search-clear")) {
                                Text(stringResource(Res.string.clear_search))
                            }
                        }
                    }
                    if (!state.trash || state.folder == null) {
                        items(folders, key = { "folder:${it.id}" }) { folder ->
                            MdbxNativeRow(folder.title, stringResource(Res.string.providers_folder), !state.busy,
                                { if (folder.deleted) state.reviewFolder(folder, MdbxFolderAction.RESTORE) else state.select(folder) }) {
                                if (!state.identityRecovery) MdbxFolderActions(state, folder)
                            }
                        }
                    }
                    if (state.folder != null) {
                        items(entries, key = { it.id }) { item ->
                            MdbxNativeRow(item.title, mdbxTypeLabel(item.type), !state.busy, { state.reveal(item) }, {
                                if (!state.identityRecovery) IconButton(onClick = { deletion = item }, enabled = !state.busy && item.knownSchema(), modifier = Modifier.testTag("mdbx-trash-${item.id}")) {
                                    Icon(if (state.trash) MonicaIcons.Action.refresh else MonicaIcons.Action.delete,
                                        stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete))
                                }
                            })
                        }
                    }
                    if (state.hasMore) item { TextButton(onClick = state::more, enabled = !state.busy) { Text(stringResource(Res.string.mdbx_pc_more)) } }
                }
                }
            }
        }
    }
    state.passkeySources?.let { MdbxPasskeyPicker(state, it) }
    state.folderReview?.let { review -> key(review) { MdbxFolderReviewDialog(state, review) } }
    connect?.let { (value, create) -> MdbxConnectDialog(state, value, create, onDismiss = { connect = null }) }
    if (createFolder && state.unlocked) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!state.busy) createFolder = false },
            title = { Text(stringResource(Res.string.providers_new_folder)) },
            text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.providers_name)) }, singleLine = true, modifier = Modifier.testTag("mdbx-folder-name")) },
            dismissButton = { TextButton(onClick = { createFolder = false }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = { TextButton(onClick = { state.saveFolder(name) { createFolder = false } }, enabled = !state.busy && name.isNotBlank(), modifier = Modifier.testTag("mdbx-folder-save")) { Text(stringResource(Res.string.providers_save)) } })
    }
    state.detail?.let { detail ->
        val decoded = remember(detail) { runCatching { MdbxLoginPayload.decode(detail) }.getOrNull() }
        val token = remember(detail) { if (detail.item.type == "api-token" && detail.item.schema == 1u) MdbxApiTokenPayload.decode(detail.payload) else null }
        val structured = remember(detail) { MdbxSecureFields.read(detail) }
        val tokenEditable = token != null && detail.tokenMetadata?.let { MdbxApiTokenMetadata.valid(it.payload) } == true
        AlertDialog(onDismissRequest = state::closeDetail, title = { Text(detail.item.title) },
            confirmButton = { TextButton(onClick = state::closeDetail) { Text(stringResource(Res.string.providers_close)) } },
            dismissButton = { if (!state.identityRecovery && !detail.item.deleted && !state.trash && (decoded != null || tokenEditable || structured != null))
                TextButton(onClick = { if (detail.item.type == "api-token") tokenEditor = true
                    else if (decoded != null && MdbxLoginPayload.groupId(detail) != null) state.editProject(detail)
                    else editor = true }, enabled = !state.busy,
                    modifier = Modifier.testTag("mdbx-detail-edit")) { Text(stringResource(Res.string.providers_edit)) } },
            text = {
                Column(Modifier.widthIn(max = 560.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (tokenEditable) {
                        MdbxApiTokenDetail(detail, state, app)
                    } else if (decoded != null) {
                        key(detail) { MdbxLoginDetail(state, detail, decoded) }
                        OutlinedButton({ state.reviewLinked(detail) }, enabled = state.canWrite && !state.busy,
                            modifier = Modifier.testTag("mdbx-linked-open")) {
                            Text(stringResource(Res.string.password_bound_note_title) + " / " + stringResource(Res.string.authenticator))
                        }
                    } else if (structured != null) {
                        key(detail) { MdbxStructuredDetail(structured) }
                    } else {
                        Text(stringResource(Res.string.mdbx_pc_native_record))
                        Text(mdbxTypeLabel(detail.item.type), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(Res.string.providers_read_only))
                        Text(stringResource(Res.string.migration_content_block_preserved))
                    }
                    if (!state.identityRecovery && detail.item.type == "steam-mafile" && detail.item.schema == 1u && !detail.item.deleted) {
                        if (app?.steamOnlineAvailable == true) OutlinedButton(
                            onClick = { app.openNativeSteamSource(state.nativeSteamSource()) }, enabled = !state.busy,
                            modifier = Modifier.testTag("mdbx-steam-online-source")) { Text(stringResource(Res.string.pc_steam_native_open)) }
                        OutlinedButton(onClick = { copyNative = detail }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-copy-steam-out")) {
                            Text(stringResource(Res.string.mdbx_pc_copy_steam_out))
                        }
                    }
                    if (detail.attachments.isNotEmpty()) Text(stringResource(Res.string.providers_attachments), style = MaterialTheme.typography.titleMedium)
                    detail.attachments.forEach { attachment ->
                        OutlinedButton(onClick = { previewAttachment = attachment }, enabled = !state.busy && !state.identityRecovery,
                            modifier = Modifier.fillMaxWidth().testTag("mdbx-attachment-${attachment.id}")) { Text(attachment.name) }
                    }
                }
            })
        previewAttachment?.takeIf { it in detail.attachments }?.let { attachment ->
            com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog(
                file = com.monicapass.kmp.domain.VaultAttachment(attachment.id, "MDBX", attachment.name,
                    attachment.mimeType ?: "application/octet-stream", attachment.size, attachment.sha256,
                    createdAtEpochMillis = 0, updatedAtEpochMillis = 0),
                ownerKey = detail.item.id, unlocked = state.unlocked,
                read = { state.readAttachment(detail, attachment) }, isCurrent = { state.detail === detail && focused },
                onSave = null, onDismiss = { previewAttachment = null }, allowExternal = false)
        }
    }
    state.linkedReview?.let { review ->
        AlertDialog(onDismissRequest = state::closeLinkedReview, title = { Text(review.owner.item.title) },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (review.rows.isEmpty()) Text(stringResource(Res.string.no_results))
                for (row in review.rows) TextButton({ state.openLinked(review, row) }, enabled = !state.busy,
                    modifier = Modifier.testTag("mdbx-linked-" + row.id)) {
                    Text(row.title + " · " + stringResource(if (row.type == "note") Res.string.notes else Res.string.authenticator))
                }
                state.problem?.let { MdbxError(it) }
            } }, confirmButton = { TextButton(state::closeLinkedReview) { Text(stringResource(Res.string.providers_close)) } })
    }
    state.localSteamSources?.let { sources ->
        var selected by remember(sources) { mutableStateOf<com.monicapass.kmp.domain.VaultSecureItem?>(null) }
        AlertDialog(onDismissRequest = { if (!state.busy) state.closeSteamCopy() },
            title = { Text(stringResource(Res.string.mdbx_pc_copy_steam_in)) },
            text = { Column(Modifier.widthIn(max = 560.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.folder?.title.orEmpty(), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.mdbx_pc_copy_scope))
                state.problem?.let { MdbxError(it) }
                if (sources.isEmpty()) Text(stringResource(Res.string.mdbx_pc_no_steam))
                sources.forEach { source ->
                    Surface(onClick = { selected = source }, enabled = !state.busy, shape = RoundedCornerShape(12.dp),
                        color = if (selected == source) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().testTag("mdbx-copy-source-${source.id}")) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected == source, onClick = null)
                            Column(Modifier.padding(start = 12.dp)) { Text(source.title); Text(source.authenticator?.accountName.orEmpty(), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            } }, dismissButton = { TextButton(onClick = state::closeSteamCopy, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = { TextButton(onClick = { selected?.let(state::copyLocalSteam) }, enabled = selected != null && !state.busy,
                modifier = Modifier.testTag("mdbx-copy-confirm")) { Text(stringResource(Res.string.providers_copy)) } })
    }
    copyNative?.takeIf { state.detail === it }?.let { source ->
        AlertDialog(onDismissRequest = { if (!state.busy) copyNative = null }, title = { Text(stringResource(Res.string.mdbx_pc_copy_steam_out)) },
            text = { Column(Modifier.widthIn(max = 560.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(source.item.title); Text(stringResource(Res.string.mdbx_pc_copy_scope)); Text(stringResource(Res.string.mdbx_pc_copy_local_conflict))
                state.problem?.let { MdbxError(it) }
            } }, dismissButton = { TextButton(onClick = { copyNative = null }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = { TextButton(onClick = { state.copyNativeSteam(source) }, enabled = !state.busy,
                modifier = Modifier.testTag("mdbx-copy-confirm")) { Text(stringResource(Res.string.providers_copy)) } })
    }
    state.history?.let { commits ->
        AlertDialog(onDismissRequest = state::closeHistory, title = { Text(stringResource(Res.string.providers_history)) },
            confirmButton = { TextButton(onClick = state::closeHistory) { Text(stringResource(Res.string.providers_close)) } },
            text = { LazyColumn(Modifier.widthIn(max = 560.dp).heightIn(max = 560.dp).testTag("mdbx-history"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(commits, key = { it.id }) { commit ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(remember(commit.time) { runCatching {
                                java.time.OffsetDateTime.parse(commit.time).atZoneSameInstant(java.time.ZoneId.systemDefault())
                                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                            }.getOrDefault(commit.time) }, style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(Res.string.mdbx_pc_change_count, commit.changes.size), style = MaterialTheme.typography.bodyMedium)
                            val names = commit.changes.mapNotNull { change -> state.items.find { it.id == change.id }?.title
                                ?: state.folders.find { it.id == change.id }?.title }.distinct()
                            if (names.isNotEmpty()) Text(names.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (state.hasMoreHistory) item { TextButton(onClick = { state.showHistory(more = true) }, enabled = !state.busy) { Text(stringResource(Res.string.mdbx_pc_more)) } }
            } })
    }
    deletion?.let { item -> AlertDialog(onDismissRequest = { if (!state.busy) deletion = null },
        title = { Text(stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete)) },
        text = { Text(stringResource(Res.string.mdbx_pc_change_review, item.title)) },
        dismissButton = { TextButton(onClick = { deletion = null }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = { TextButton(onClick = { state.trashItem(item) { deletion = null } }, enabled = !state.busy) { Text(stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete)) } }) }
}

@Composable
private fun MdbxNativeRow(title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

@Composable
private fun MdbxOpenCreateActions(enabled: Boolean, open: () -> Unit, create: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
        val stacked = maxWidth / LocalDensity.current.fontScale < 260.dp
        val first = if (stacked) RoundedCornerShape(28.dp, 28.dp, 8.dp, 8.dp) else RoundedCornerShape(28.dp, 8.dp, 8.dp, 28.dp)
        val last = if (stacked) RoundedCornerShape(8.dp, 8.dp, 28.dp, 28.dp) else RoundedCornerShape(8.dp, 28.dp, 28.dp, 8.dp)
        val buttons: @Composable (Modifier) -> Unit = { button ->
            FilledTonalButton(open, button.heightIn(min = 56.dp).testTag("mdbx-open"), enabled = enabled, shape = first) { Text(stringResource(Res.string.providers_open)) }
            Button(create, button.heightIn(min = 56.dp).testTag("mdbx-create"), enabled = enabled, shape = last) { Text(stringResource(Res.string.providers_create)) }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) { buttons(Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { buttons(Modifier.weight(1f)) }
    }
}

@Composable
private fun MdbxConnectDialog(state: MdbxWorkspaceState, value: SavedMdbxConnection, create: Boolean, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf<ByteArray?>(null) }
    var glitter by remember { mutableStateOf(false) }
    var reader by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { key?.fill(0); key = null; password = "" } }
    AlertDialog(onDismissRequest = { if (!state.busy) onDismiss() }, title = { Text(value.name) },
        text = { Column(Modifier.widthIn(max = 560.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.problem?.let { MdbxError(it) }
            if (!create && value.remoteSync?.bootstrapDigest == null) FilterChip(reader, onClick = { reader = !reader }, enabled = !state.busy,
                label = { Text(stringResource(Res.string.providers_read_only)) }, modifier = Modifier.testTag("mdbx-open-read-only"))
            OutlinedTextField(password, { password = it }, label = { Text(stringResource(Res.string.providers_password)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("mdbx-unlock-password"), shape = RoundedCornerShape(16.dp))
            TextButton(onClick = { state.chooseKey { key?.fill(0); key = it } }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-key-select")) { Text(stringResource(if (key == null) Res.string.providers_key_file else Res.string.mdbx_pc_key_selected)) }
            if (key != null) TextButton(onClick = { key?.fill(0); key = null }, enabled = !state.busy) { Text(stringResource(Res.string.mdbx_pc_remove_key)) }
            if (create) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(glitter, { glitter = it }, enabled = !state.busy)
                Text(stringResource(Res.string.mdbx_pc_glitter))
            }
        } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = { TextButton(onClick = { if (reader) state.connectReadOnly(value,password,key,onDismiss) else state.connect(value, password, key, create, glitter, onDismiss) },
            enabled = !state.busy && (password.isNotEmpty() || !create && key != null) && (!glitter || key != null), modifier = Modifier.testTag("mdbx-connect-confirm")) {
            Text(stringResource(if (create) Res.string.providers_create else Res.string.providers_open))
        } })
}

@Composable
internal fun MdbxError(problem: MdbxProblem) = Text(stringResource(when (problem) {
    MdbxProblem.MIGRATION_REQUIRED -> Res.string.mdbx_pc_migration
    MdbxProblem.POLICY -> Res.string.mdbx_pc_policy
    MdbxProblem.CHANGED -> Res.string.providers_error_conflict
    MdbxProblem.LOCKED -> Res.string.mdbx_pc_locked
    MdbxProblem.UNSUPPORTED -> Res.string.providers_error_unsupported
    MdbxProblem.UNCERTAIN -> Res.string.mdbx_pc_uncertain
    MdbxProblem.RECOVERY -> Res.string.mdbx_pc_recovery_failed
    MdbxProblem.SAVED_REFRESH -> Res.string.mdbx_operation_saved_refresh
    MdbxProblem.FAILED -> Res.string.providers_error_failed
}), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
