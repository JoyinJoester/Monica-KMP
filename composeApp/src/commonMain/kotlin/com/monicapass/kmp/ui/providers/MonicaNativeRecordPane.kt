package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.ProviderProblem
import com.monicapass.kmp.providers.ProviderSearchKind
import com.monicapass.kmp.providers.mdbx.MdbxAttachment
import com.monicapass.kmp.providers.mdbx.MdbxFolderIndex
import com.monicapass.kmp.providers.mdbx.knownSchema
import com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Unlock a saved database without leaving the list and filters that requested it. */
@Composable
internal fun MonicaDatabaseUnlockDialog(app: VaultAppState) {
    val provider = app.providers
    val request = provider.passwordSourceRequest ?: return
    key(request.key) {
        when (request.kind) {
            ProviderSearchKind.KEEPASS -> provider.savedKeePassDialog(request.key)?.let { dialog ->
                ConnectionEditor(provider, dialog) { if (!provider.busy) provider.consumePasswordSource() }
            }
            ProviderSearchKind.MDBX -> provider.connections.localMdbx
                .singleOrNull { "mdbx:${it.location}" == request.key }
                ?.let { connection ->
                    MdbxConnectDialog(provider.mdbx, connection, create = false, onDismiss = provider::consumePasswordSource)
                }
            else -> Unit
        }
    }
}

@Composable
internal fun MonicaNativeRecordPane(
    app: VaultAppState,
    record: VaultAppState.NativeRecord,
    modifier: Modifier = Modifier,
) {
    val provider = app.providers
    val mdbx = provider.mdbx
    val busy = provider.busy || mdbx.busy
    val close = { if (!busy) app.desktopWorkspace.requestLeave(app::closeNativeRecord) }
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxSize().testTag("monica-native-record"), color = colors.surfaceContainerLowest) {
    Column(Modifier.fillMaxSize()) {
        val name = provider.sourceTiles().firstOrNull { it.key == record.sourceKey }?.name ?: provider.activeName
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DesktopTooltip(stringResource(Res.string.back)) {
                TextButton(close, enabled = !busy, modifier = Modifier.testTag("monica-native-close")) {
                    Icon(MonicaIcons.Navigation.back, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.back), maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.weight(1f))
            if (name.isNotBlank()) {
                Surface(shape = CircleShape, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                    Text(
                        name,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.24f))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(record) {
                if (record.sourceKey.startsWith("mdbx:")) MonicaMdbxRecord(app, record)
                else MonicaProviderRecord(app, record)
            }
        }
    }
    }
}

@Composable
private fun MonicaProviderRecord(app: VaultAppState, record: VaultAppState.NativeRecord) {
    val state = app.providers
    var editing by remember { mutableStateOf(record.itemId == null) }
    var moving by remember { mutableStateOf(false) }
    var historyIndex by remember { mutableStateOf<Int?>(null) }
    RegisterDesktopCommand(DesktopCommand.EDIT, !editing && !moving && historyIndex == null && !state.busy && !state.writeFrozen &&
        (state.keepassDetail?.entry?.let { it.writable && !it.recycled } == true ||
            state.bitwardenDetail?.let { it.editable || it.protectedEditable } == true)) { editing = true }
    Column(Modifier.fillMaxSize()) {
    state.problem?.let { problem ->
        val message = when (problem) {
            ProviderProblem.KDBX_RESOURCE_LIMIT -> Res.string.providers_error_kdbx_limit
            ProviderProblem.KDBX_INVALID_FORMAT -> Res.string.providers_error_kdbx_format
            ProviderProblem.AUTHENTICATION -> Res.string.providers_error_auth
            ProviderProblem.CONFLICT -> Res.string.providers_error_conflict
            ProviderProblem.UNCERTAIN -> Res.string.providers_error_uncertain
            ProviderProblem.READ_ONLY -> Res.string.providers_read_only
            ProviderProblem.CERTIFICATE -> Res.string.providers_error_certificate
            ProviderProblem.UNSUPPORTED -> Res.string.providers_error_unsupported
            ProviderProblem.LOCAL_SAVE -> Res.string.providers_error_cache
            ProviderProblem.BACKUP -> Res.string.webdav_create_backup_failed
            ProviderProblem.FAILED -> Res.string.providers_error_failed
        }
        NativeStatusBanner(stringResource(message), tone = NativeBannerTone.ERROR)
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
    if (editing) {
        NativeEntryEditor(app, onCancel = {
            app.desktopWorkspace.requestLeave {
                if (record.itemId == null) app.closeNativeRecord() else editing = false
            }
        }, onSaved = {
            app.desktopWorkspace.resetEditors()
            if (record.itemId == null) app.closeNativeRecord() else editing = false
        }, inMonica = true, allowTypeSelection = record.itemId != null)
    } else {
        ProviderEntryDetail(
            state = state,
            historyIndex = historyIndex,
            onEdit = { editing = true },
            onMove = { moving = true },
            onHistory = { index ->
                state.keepassDetail?.entry?.id?.let { id -> state.selectKeePassEntry(id, index) { historyIndex = index } }
            },
            onHistorySaved = { historyIndex = null },
            onSteam = if (app.steamOnlineAvailable) ({ app.openNativeSteamSource(state.nativeSteamSource()) }) else null,
            onProtectedSteam = if (app.steamOnlineAvailable) app::beginProtectedSteamOnline else null,
            inMonica = true,
        )
    }
    }
    }
    if (moving) ProviderMoveEntryDialog(state) { moving = false }
    KeePassSteamCopyDialogs(state)
    com.monicapass.kmp.ui.secondary.ProtectedSteamOnlineDialogs(app)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MonicaMdbxRecord(app: VaultAppState, record: VaultAppState.NativeRecord) {
    val state = app.providers.mdbx
    val detail = state.detail
    val index = remember(state.folders) { MdbxFolderIndex(state.folders) }
    var editor by remember { mutableStateOf(false) }
    var tokenEditor by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<MdbxAttachment?>(null) }
    var copySteam by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    DisposableEffect(state) {
        state.remoteEditorActive = true
        onDispose { state.remoteEditorActive = false }
    }
    val finish = { app.desktopWorkspace.resetEditors(); app.closeNativeRecord() }
    state.loginProject?.let { project -> MdbxLoginProjectEditor(state, project, inMonica = true); return }
    if (record.itemId == null) {
        val requestedFolder = app.providers.createLoginFolder
        val initial = state.folders.firstOrNull { !it.deleted && it.id == requestedFolder }
        var target by remember(requestedFolder) { mutableStateOf(initial) }
        if (target != null && state.folder == target) {
            MdbxObjectEditor(state, null, inMonica = true, onDismiss = finish)
        } else {
            LaunchedEffect(target) { target?.let(state::select) }
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.v2_select_folder), style = MaterialTheme.typography.titleMedium)
                state.problem?.let { MdbxError(it) }
                LazyColumn {
                    items(state.folders.filterNot { it.deleted }, key = { it.id }) { folder ->
                        NativeSelectableRow(
                            title = index.ancestors(folder.id).joinToString(" / ") { it.title },
                            subtitle = "",
                            icon = MonicaIcons.Action.folder,
                            selected = target == folder,
                            enabled = !state.busy,
                            onClick = { if (target == folder) state.select(folder) else target = folder },
                        )
                    }
                }
            }
        }
        return
    }
    detail ?: return
    val canManage = state.canWrite && detail.item.writeAllowed && detail.item.knownSchema() && !detail.item.deleted
    when {
        tokenEditor -> MdbxApiTokenEditor(state, detail, app, inMonica = true) { tokenEditor = false }
        editor -> MdbxObjectEditor(state, detail, inMonica = true) { editor = false }
        else -> MdbxInlineDetailPane(state, detail, index, app, compact = false,
            onEditToken = { tokenEditor = true }, onEditObject = { editor = true },
            onPreviewAttachment = { preview = it }, onCopyNativeSteam = { copySteam = true },
            onMoveRecord = if (canManage) ({ moving = true }) else null,
            onTrashRecord = if (canManage) ({ deleting = true }) else null)
    }
    val colors = MaterialTheme.colorScheme
    if (moving) AlertDialog(
        onDismissRequest = { if (!state.busy) moving = false },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.providers_move)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(state.folders.filter { !it.deleted && it.writeAllowed && it.id != detail.item.folderId }, key = { it.id }) { folder ->
                    NativeSelectableRow(
                        title = index.ancestors(folder.id).joinToString(" / ") { it.title },
                        subtitle = "",
                        icon = MonicaIcons.Action.folder,
                        selected = false,
                        enabled = !state.busy,
                        onClick = { state.manageSelectedRecord(detail, folder, finish) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { moving = false }, enabled = !state.busy) { Text(stringResource(Res.string.cancel)) } },
    )
    if (deleting) AlertDialog(
        onDismissRequest = { if (!state.busy) deleting = false },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.providers_trash)) },
        text = { Text(stringResource(Res.string.mdbx_pc_change_review, detail.item.title)) },
        dismissButton = { TextButton(onClick = { deleting = false }, enabled = !state.busy) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            Button(
                onClick = { state.manageSelectedRecord(detail, null, finish) },
                enabled = !state.busy,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            ) {
                Text(stringResource(Res.string.providers_trash))
            }
        },
    )
    preview?.takeIf { it in detail.attachments }?.let { attachment ->
        AttachmentPreviewDialog(
            file = VaultAttachment(attachment.id, "MDBX", attachment.name,
                attachment.mimeType ?: "application/octet-stream", attachment.size, attachment.sha256,
                createdAtEpochMillis = 0, updatedAtEpochMillis = 0),
            ownerKey = detail.item.id, unlocked = state.unlocked,
            read = { state.readAttachment(detail, attachment) }, isCurrent = { state.detail === detail },
            onSave = null, onDismiss = { preview = null }, allowExternal = false,
        )
    }
    state.linkedReview?.let { review ->
        MdbxLinkedEntriesDialog(state, review) { item ->
            state.openLinked(review, item) { app.selectLinkedNativeRecord(record, item.id) }
        }
    }
    if (copySteam) MdbxCopySteamOutDialog(state, detail) { copySteam = false }
}
