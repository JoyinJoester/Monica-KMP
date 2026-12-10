package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.DisclosureIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.monicapass.kmp.ui.desktop.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.DesktopDetailActionBar
import com.monicapass.kmp.ui.components.DesktopEmptyDetailPane
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.send.BitwardenFileSendDraft
import com.monicapass.kmp.send.BitwardenSendItem
import com.monicapass.kmp.send.BitwardenSendService
import com.monicapass.kmp.send.BitwardenTextSendDraft
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class BitwardenServerPreset {
    US,
    EU,
    SELF_HOSTED,
}

private enum class BitwardenSendCreateType {
    TEXT,
    FILE,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SendVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var selectedSendId by remember { mutableStateOf<String?>(null) }
    var receivingLink by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.DisposableEffect(state) {
        onDispose { state.cancelBitwardenSendLogin() }
    }
    var showConnectionDialog by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var showCreateScreen by rememberDesktopEditorValue("shell.send.create", state.desktopSessionVersion) { mutableStateOf(false) }
    var deletingSend by remember { mutableStateOf<BitwardenSendItem?>(null) }
    var editingSend by rememberDesktopEditorValue("shell.send.edit", state.desktopSessionVersion) { mutableStateOf<BitwardenSendItem?>(null) }
    var reviewingSubmission by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }
    var localNotice by remember { mutableStateOf<String?>(null) }
    var localError by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalSensitiveClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val linkCopiedMessage = stringResource(Res.string.kmp_send_link_copied)
    val clipboardFailureMessage = stringResource(Res.string.kmp_send_clipboard_failed)
    val openLinkFailureMessage = stringResource(Res.string.kmp_send_open_failed)

    val connection = state.bitwardenSendConnection
    val sends = state.bitwardenSends
    val query = state.searchQuery.trim()
    val receiverLink = remember(query, state.sendReceiverFactory) {
        query.takeIf { state.sendReceiverFactory.available && it.isNotBlank() && it.length <= 8192 }
            ?.takeIf { runCatching { state.sendReceiverFactory.inspect(it) }.isSuccess }
    }
    val filteredSends = remember(sends, query, connection?.email) {
        if (query.isBlank()) {
            sends
        } else {
            sends.filter { send ->
                send.name.contains(query, ignoreCase = true) ||
                    send.shareUrl.contains(query, ignoreCase = true) ||
                    send.textContent.contains(query, ignoreCase = true) ||
                    send.fileName.contains(query, ignoreCase = true) ||
                    send.notes.contains(query, ignoreCase = true) ||
                    connection?.email?.contains(query, ignoreCase = true) == true
            }
        }
    }

    LaunchedEffect(connection) {
        if (connection != null) showConnectionDialog = false
    }

    fun navigateSend(action: () -> Unit) {
        if (state.bitwardenSendBusy) return
        state.desktopWorkspace.requestLeave {
            state.desktopWorkspace.resetEditors()
            showCreateScreen = false
            editingSend = null
            action()
        }
    }
    fun editSend(send: BitwardenSendItem) {
        if (state.bitwardenSendWriteFrozen || editingSend?.id == send.id) return
        navigateSend { state.clearBitwardenSendResult(); selectedSendId = send.id; editingSend = send }
    }
    @Composable
    fun sendCard(send: BitwardenSendItem) {
        SendItemCard(
            send = send,
            accountEmail = connection?.email.orEmpty(),
            serverUrl = connection?.vaultUrl.orEmpty(),
            onCopyLink = {
                clipboardScope.launch {
                    runCatching { clipboard.copySensitive(send.shareUrl) }
                        .onSuccess {
                            localError = null
                            localNotice = linkCopiedMessage
                        }
                        .onFailure { failure ->
                            localError = failure.message ?: clipboardFailureMessage
                        }
                }
            },
            onOpenLink = {
                runCatching { uriHandler.openUri(send.shareUrl) }
                    .onFailure { failure ->
                        localError = failure.message ?: openLinkFailureMessage
                    }
            },
            onDelete = { navigateSend { deletingSend = send } },
            onEdit = { editSend(send) },
            alwaysExpanded = isDesktopUi,
            mutable = !state.bitwardenSendBusy && !state.bitwardenSendWriteFrozen,
        )
    }
    val listContent: @Composable (Modifier) -> Unit = { paneModifier ->
        Scaffold(
            modifier = paneModifier,
            topBar = {
                SecondaryExpressiveTopBar(
                    state = state,
                    title = stringResource(Res.string.send_screen_title),
                    searchHint = stringResource(if (state.sendReceiverFactory.available)
                        Res.string.kmp_send_search_or_link_hint else Res.string.send_search_hint),
                    onSearchSubmit = receiverLink?.let { link -> {
                        receivingLink = link
                        state.searchQuery = ""
                    } },
                    searchSubmitLabel = stringResource(Res.string.pc_send_receive),
                    leadingActions = {
                        IconButton(
                            onClick = { navigateSend { state.refreshBitwardenSends() } },
                            enabled = connection != null && !state.bitwardenSendBusy,
                        ) {
                            if (state.bitwardenSendBusy && connection != null) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(MonicaIcons.Action.refresh, contentDescription = stringResource(Res.string.refresh))
                            }
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { showTopActionsMenu = true }) {
                                Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.more_options))
                            }
                            MonicaDropdownMenu(
                                expanded = showTopActionsMenu,
                                onDismissRequest = { showTopActionsMenu = false }) {
                                if (connection == null) {
                                    MonicaDropdownMenuItem(
                                        text = { Text(stringResource(Res.string.kmp_send_connect)) },
                                        leadingIcon = { Icon(MonicaIcons.Action.link, contentDescription = null) },
                                        enabled = state.bitwardenSendAvailable,
                                        onClick = {
                                            showTopActionsMenu = false
                                            state.clearBitwardenSendResult()
                                            showConnectionDialog = true
                                        })
                                } else {
                                    MonicaDropdownMenuItem(
                                        text = { Text(stringResource(Res.string.kmp_send_disconnect)) },
                                        leadingIcon = { Icon(MonicaIcons.Action.linkOff, contentDescription = null) },
                                        enabled = !state.bitwardenSendBusy && !state.bitwardenSendWriteFrozen,
                                        onClick = {
                                            showTopActionsMenu = false
                                            navigateSend { showDisconnectDialog = true }
                                        })
                                }
                            }
                        }
                    },
                )
            },
            floatingActionButton = {
                if (connection != null && !state.bitwardenSendBusy && !state.bitwardenSendWriteFrozen) {
                    FloatingActionButton(
                        onClick = {
                            if (!showCreateScreen) navigateSend { state.clearBitwardenSendResult(); showCreateScreen = true }
                        },
                    ) {
                        Icon(MonicaIcons.Action.add, contentDescription = stringResource(Res.string.send_create_title))
                    }
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.bitwardenSendPreferences.pendingOperation?.let { pending ->
                    Column(Modifier.fillMaxWidth().padding(16.dp).testTag("send-pending")) {
                        Text(stringResource(Res.string.pc_send_pending, pending.title))
                        TextButton(onClick = { reviewingSubmission = true },
                            enabled = state.bitwardenSendReviewReady && !state.bitwardenSendBusy,
                            modifier = Modifier.testTag("send-review")) { Text(stringResource(Res.string.pc_send_review)) }
                    }
                }
                if (state.bitwardenSendBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                state.bitwardenSendError?.let { message ->
                    SendStateBanner(
                        message = message,
                        error = true,
                        onDismiss = state::clearBitwardenSendResult,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                state.bitwardenSendMessage?.let { message ->
                    SendStateBanner(
                        message = message,
                        onDismiss = state::clearBitwardenSendResult,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                localError?.let { message ->
                    SendStateBanner(
                        message = message,
                        error = true,
                        onDismiss = { localError = null },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                localNotice?.let { message ->
                    SendStateBanner(
                        message = message,
                        onDismiss = { localNotice = null },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }

                if (!state.bitwardenSendAvailable) {
                    SendEmptyStateCard(
                        title = stringResource(Res.string.kmp_send_unavailable_title),
                        message = stringResource(Res.string.kmp_send_unavailable_message),
                        modifier = Modifier.padding(16.dp),
                    )
                } else if (connection == null) {
                    SendEmptyStateCard(
                        title = stringResource(Res.string.send_empty_no_connection_title),
                        message = stringResource(Res.string.send_empty_no_connection_message),
                        modifier = Modifier.padding(16.dp),
                        action = {
                            Button(
                                onClick = {
                                    state.clearBitwardenSendResult()
                                    showConnectionDialog = true
                                },
                            ) {
                                Icon(MonicaIcons.Action.link, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.kmp_send_connect))
                            }
                        },
                    )
                } else {
                    val sendListState = rememberLazyListState()
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        LazyColumn(
                            state = sendListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "account") {
                                SendConnectedAccountCard(
                                    email = connection.email,
                                    serverUrl = connection.vaultUrl,
                                    premium = connection.premium,
                                    lastSyncAtEpochMillis = state.bitwardenSendPreferences.lastSyncAtEpochMillis,
                                )
                            }
                            if (!isDesktopUi) {
                            item(key = "hero") {
                                SendHeroCard(
                                    sendCount = sends.size,
                                    textCount = sends.count(BitwardenSendItem::isTextType),
                                    fileCount = sends.count(BitwardenSendItem::isFileType),
                                )
                            }
                            }
                            when {
                                sends.isEmpty() -> item(key = "empty") {
                                    SendEmptyStateCard(
                                        title = stringResource(Res.string.send_empty_none_title),
                                        message = stringResource(Res.string.send_empty_none_message),
                                    )
                                }
                                filteredSends.isEmpty() -> item(key = "no-match") {
                                    SendEmptyStateCard(
                                        title = stringResource(Res.string.send_empty_no_match_title),
                                        message = stringResource(Res.string.send_empty_no_match_message),
                                    )
                                }
                                else -> items(filteredSends, key = BitwardenSendItem::id) { send ->
                                    if (isDesktopUi) SendDesktopListRow(send,
                                        selected = selectedSendId == send.id || editingSend?.id == send.id,
                                        editable = !state.bitwardenSendBusy && !state.bitwardenSendWriteFrozen,
                                        onOpen = { if (editingSend == null && !showCreateScreen && selectedSendId == send.id) Unit else navigateSend { selectedSendId = send.id } },
                                        onEdit = { editSend(send) }, onDelete = { navigateSend { deletingSend = send } })
                                    else sendCard(send)
                                }
                            }
                        }
                        if (isDesktopUi) {
                            DesktopListScrollbar(sendListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
    val selectedSend = sends.firstOrNull { it.id == selectedSendId }
    val editItem = editingSend
    val detailContent: (@Composable (Modifier) -> Unit)? = when {
        showCreateScreen -> { paneModifier -> SendCreateScreen(state, { showCreateScreen = false }, paneModifier) }
        isDesktopUi && editItem != null -> { paneModifier ->
            SendEditDialog(state, editItem, onDismiss = { editingSend = null }, inline = true, modifier = paneModifier)
        }
        isDesktopUi && selectedSend != null -> { paneModifier ->
            val colors = MaterialTheme.colorScheme
            val mutable = !state.bitwardenSendBusy && !state.bitwardenSendWriteFrozen
            val deleteLabel = stringResource(Res.string.delete)
            val editLabel = stringResource(Res.string.pc_send_edit)
            val detailScroll = rememberScrollState()
            Scaffold(
                modifier = paneModifier,
                containerColor = colors.surfaceContainerLowest,
                contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                topBar = {
                    Column(Modifier.fillMaxWidth()) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = colors.surfaceContainerLowest,
                                scrolledContainerColor = colors.surfaceContainerLowest,
                            ),
                            title = {
                                Text(
                                    selectedSend.name,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            navigationIcon = {
                                IconButton(onClick = { selectedSendId = null }) {
                                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                                }
                            },
                        )
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                    }
                },
                bottomBar = {
                    val editAction = ActionStripItem(
                        icon = MonicaIcons.Action.edit,
                        contentDescription = editLabel,
                        onClick = { editSend(selectedSend) },
                        enabled = mutable && selectedSend.encryptedJson.isNotBlank(),
                        modifier = Modifier.testTag("send-edit-${selectedSend.id}"),
                    )
                    DesktopDetailActionBar(
                        actions = listOf(
                            ActionStripItem(
                                icon = MonicaIcons.Action.delete,
                                contentDescription = deleteLabel,
                                onClick = { navigateSend { deletingSend = selectedSend } },
                                tint = colors.error,
                                enabled = mutable,
                            ),
                            editAction,
                        ),
                        primaryAction = editAction,
                    )
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(detailScroll)
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            DesktopSendDetailView(
                                send = selectedSend,
                                accountEmail = connection?.email.orEmpty(),
                                serverUrl = connection?.vaultUrl.orEmpty(),
                                onCopyLink = {
                                    clipboardScope.launch {
                                        runCatching { clipboard.copySensitive(selectedSend.shareUrl) }
                                            .onSuccess {
                                                localError = null
                                                localNotice = linkCopiedMessage
                                            }
                                            .onFailure { failure ->
                                                localError = failure.message ?: clipboardFailureMessage
                                            }
                                    }
                                },
                                onOpenLink = {
                                    runCatching { uriHandler.openUri(selectedSend.shareUrl) }
                                        .onFailure { failure ->
                                            localError = failure.message ?: openLinkFailureMessage
                                        }
                                },
                            )
                        }
                    }
                    DesktopContentScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
        else -> null
    }
    DesktopMasterDetail(modifier, listContent, detailContent, emptyDetail = if (isDesktopUi) { paneModifier ->
        val colors = MaterialTheme.colorScheme
        if (connection == null) {
            Box(paneModifier, contentAlignment = Alignment.Center) {
                DesktopEmptyDetailPane(
                    icon = MonicaIcons.Navigation.send,
                    title = stringResource(Res.string.send_empty_no_connection_title),
                    subtitle = stringResource(Res.string.send_empty_no_connection_message),
                )
            }
        } else {
            val emptyScroll = rememberScrollState()
            Box(paneModifier) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(emptyScroll)
                        .padding(horizontal = 28.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Column(
                        Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        SendHeroCard(
                            sends.size,
                            sends.count(BitwardenSendItem::isTextType),
                            sends.count(BitwardenSendItem::isFileType),
                        )
                        DesktopEmptyDetailPane(
                            icon = MonicaIcons.Navigation.send,
                            title = stringResource(Res.string.send_screen_title),
                            subtitle = stringResource(Res.string.desktop_send_select_hint),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                DesktopContentScrollbar(emptyScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    } else null)

    receivingLink?.let { link ->
        SendReceiverDialog(state, initialLink = link) { receivingLink = null }
    }
    if (!isDesktopUi) editingSend?.let { SendEditDialog(state, it, onDismiss = { editingSend = null }) }
    if (reviewingSubmission) AlertDialog(
        onDismissRequest = { reviewingSubmission = false },
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.pc_send_review_confirm)) },
        text = { Text(stringResource(Res.string.pc_send_review_warning)) },
        confirmButton = {
            Button(
                onClick = { state.acknowledgeReviewedSendSubmission(); reviewingSubmission = false },
                enabled = state.bitwardenSendReviewReady && !state.bitwardenSendBusy,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("send-review-confirm"),
            ) { Text(stringResource(Res.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = { reviewingSubmission = false }) { Text(stringResource(Res.string.cancel)) } },
    )

    if (showConnectionDialog) {
        BitwardenSendConnectionDialog(
            state = state,
            onDismiss = {
                state.cancelBitwardenSendLogin()
                showConnectionDialog = false
            },
        )
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.kmp_send_disconnect_title)) },
            text = { Text(stringResource(Res.string.kmp_send_disconnect_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        state.disconnectBitwardenSend()
                        showDisconnectDialog = false
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(Res.string.kmp_send_disconnect))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    deletingSend?.let { send ->
        AlertDialog(
            onDismissRequest = { deletingSend = null },
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.send_delete_title)) },
            text = { Text(stringResource(Res.string.send_delete_message, send.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        state.deleteBitwardenSend(send.id)
                        deletingSend = null
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(Res.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSend = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BitwardenSendConnectionDialog(
    state: VaultAppState,
    onDismiss: () -> Unit,
) {
    var serverPreset by remember { mutableStateOf(BitwardenServerPreset.US) }
    var selfHostedUrl by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var masterPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var captchaResponse by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf(BitwardenSendService.PROVIDER_AUTHENTICATOR) }
    var rememberDevice by remember { mutableStateOf(false) }
    var emailRequestedForSession by remember { mutableStateOf<String?>(null) }
    val challenge = state.bitwardenSendLoginChallenge

    LaunchedEffect(challenge?.pendingSessionId) {
        challenge?.let {
            selectedProvider = choosePreferredBitwardenProvider(it.providers)
            captchaResponse = ""
            emailRequestedForSession = null
        }
    }
    LaunchedEffect(challenge?.pendingSessionId, selectedProvider, state.bitwardenSendBusy) {
        val current = challenge ?: return@LaunchedEffect
        if (
            selectedProvider == BitwardenSendService.PROVIDER_EMAIL &&
            !state.bitwardenSendBusy &&
            emailRequestedForSession != current.pendingSessionId
        ) {
            emailRequestedForSession = current.pendingSessionId
            state.requestBitwardenSendEmailCode()
        }
    }

    val serverUrl = when (serverPreset) {
        BitwardenServerPreset.US -> "https://vault.bitwarden.com"
        BitwardenServerPreset.EU -> "https://vault.bitwarden.eu"
        BitwardenServerPreset.SELF_HOSTED -> selfHostedUrl.trim()
    }
    val primaryCanSubmit = email.trim().isNotBlank() && masterPassword.isNotBlank() &&
        (serverPreset != BitwardenServerPreset.SELF_HOSTED || selfHostedUrl.trim().isNotBlank())

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        icon = {
            Icon(MonicaIcons.Navigation.send, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        title = {
            Text(
                if (challenge == null) {
                    stringResource(Res.string.kmp_send_connect_title)
                } else {
                    stringResource(Res.string.kmp_send_two_factor_title)
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (challenge == null) {
                    state.providers.sendAccounts.forEach { saved ->
                        OutlinedButton(onClick = { state.useBitwardenAccountForSend(saved.account.providerIdentity()) },
                            enabled = !state.bitwardenSendBusy && !state.providers.busy, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(Res.string.pc_send_use_account, saved.account.email, saved.account.vaultUrl))
                        }
                    }
                    Text(
                        stringResource(Res.string.kmp_send_connect_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BitwardenServerPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = serverPreset == preset,
                                onClick = { serverPreset = preset },
                                label = { Text(bitwardenServerPresetLabel(preset)) },
                                leadingIcon = if (serverPreset == preset) {
                                    { Icon(MonicaIcons.Action.check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                } else null,
                            )
                        }
                    }
                    if (serverPreset == BitwardenServerPreset.SELF_HOSTED) {
                        OutlinedTextField(
                            value = selfHostedUrl,
                            onValueChange = { selfHostedUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(Res.string.kmp_send_server_url)) },
                            placeholder = { Text("https://vault.example.com") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            singleLine = true,
                        )
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(Res.string.kmp_send_email)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = masterPassword,
                        onValueChange = { masterPassword = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(Res.string.kmp_send_master_password)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                    contentDescription = if (showPassword) {
                                        stringResource(Res.string.hide_password)
                                    } else {
                                        stringResource(Res.string.show_password)
                                    },
                                )
                            }
                        },
                        singleLine = true,
                    )
                    if (state.bitwardenSendCaptchaMessage != null) {
                        SendStateBanner(message = state.bitwardenSendCaptchaMessage.orEmpty())
                        state.bitwardenSendCaptchaSiteKey?.let { siteKey ->
                            Text(
                                stringResource(Res.string.kmp_send_captcha_site_key, siteKey),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedTextField(
                            value = captchaResponse,
                            onValueChange = { captchaResponse = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(Res.string.kmp_send_captcha_response)) },
                            singleLine = true,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(MonicaIcons.Field.security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    stringResource(Res.string.kmp_send_security_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    stringResource(Res.string.kmp_send_security_description),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        bitwardenProviderGuide(selectedProvider),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (challenge.providers.size > 1) {
                        Text(
                            stringResource(Res.string.kmp_send_verification_method),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        challenge.providers.forEach { provider ->
                            Surface(
                            modifier = Modifier.fillMaxWidth().rowAction {
                                selectedProvider = provider
                                captchaResponse = ""
                            },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selectedProvider == provider) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selectedProvider == provider) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        if (selectedProvider == provider) MonicaIcons.Action.check else MonicaIcons.Field.key,
                                        contentDescription = null,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bitwardenProviderName(provider), fontWeight = FontWeight.SemiBold)
                                        val hint = bitwardenProviderHint(provider)
                                        if (hint.isNotBlank()) {
                                            Text(
                                                hint,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (selectedProvider == BitwardenSendService.PROVIDER_EMAIL) {
                        OutlinedButton(
                            onClick = {
                                emailRequestedForSession = challenge.pendingSessionId
                                state.requestBitwardenSendEmailCode()
                            },
                            enabled = !state.bitwardenSendBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(MonicaIcons.Navigation.send, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.kmp_send_request_email_code))
                        }
                    }
                    OutlinedTextField(
                        value = captchaResponse,
                        onValueChange = { captchaResponse = it.filterForBitwardenProvider(selectedProvider) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(bitwardenProviderFieldLabel(selectedProvider)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (isNumericBitwardenProvider(selectedProvider)) {
                                KeyboardType.Number
                            } else {
                                KeyboardType.Text
                            },
                        ),
                        singleLine = true,
                    )
                    SendSwitchRow(
                        title = stringResource(Res.string.kmp_send_remember_device),
                        description = stringResource(Res.string.kmp_send_remember_device_description),
                        checked = rememberDevice,
                        enabled = selectedProvider != BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL,
                        onCheckedChange = { rememberDevice = it },
                    )
                }

                state.bitwardenSendError?.let { SendStateBanner(message = it, error = true) }
                state.bitwardenSendMessage?.let { SendStateBanner(message = it) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (challenge == null) {
                        state.beginBitwardenSendLogin(
                            vaultUrl = serverUrl,
                            email = email.trim(),
                            password = masterPassword,
                            captchaResponse = captchaResponse.trim().takeIf(String::isNotBlank),
                        )
                    } else {
                        state.submitBitwardenSendTwoFactor(
                            code = captchaResponse.trim(),
                            provider = selectedProvider,
                            remember = rememberDevice,
                        )
                    }
                },
                enabled = !state.bitwardenSendBusy && if (challenge == null) primaryCanSubmit else captchaResponse.isNotBlank(),
            ) {
                if (state.bitwardenSendBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        if (challenge == null) {
                            stringResource(Res.string.kmp_send_login)
                        } else {
                            stringResource(Res.string.kmp_send_verify)
                        },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SendCreateScreen(
    state: VaultAppState,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var title by rememberDesktopEditorValue("send.create.title", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf("") }
    var text by rememberDesktopEditorValue("send.create.text", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf("") }
    var notes by rememberDesktopEditorValue("send.create.notes", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var maxAccessCount by rememberDesktopEditorValue("send.create.maxAccessCount", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf("") }
    var validDays by rememberDesktopEditorValue("send.create.validDays", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf("7") }
    var hideEmail by rememberDesktopEditorValue("send.create.hideEmail", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf(false) }
    var hideText by rememberDesktopEditorValue("send.create.hideText", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf(false) }
    var submitRequested by remember { mutableStateOf(false) }
    var sendType by rememberDesktopEditorValue("send.create.sendType", state.desktopSessionVersion, state.bitwardenSendConnection?.email, state.bitwardenSendConnection?.vaultUrl) { mutableStateOf(BitwardenSendCreateType.TEXT) }
    var selectedFile by remember { mutableStateOf<ExchangeFile?>(null) }
    var selectingFile by remember { mutableStateOf(false) }
    var fileSelectionError by remember { mutableStateOf<String?>(null) }
    val currentFile = androidx.compose.runtime.rememberUpdatedState(selectedFile)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { currentFile.value?.bytes?.fill(0) } }
    val pickerScope = rememberCoroutineScope()
    val connection = state.bitwardenSendConnection
    val parsedMaxAccessCount = maxAccessCount.toIntOrNull()
    val parsedValidDays = validDays.toIntOrNull()
    val contentValid = when (sendType) {
        BitwardenSendCreateType.TEXT -> text.isNotBlank()
        BitwardenSendCreateType.FILE -> selectedFile?.bytes?.isNotEmpty() == true
    }
    val fieldsValid = title.isNotBlank() && contentValid &&
        (maxAccessCount.isBlank() || parsedMaxAccessCount?.let { it > 0 } == true) &&
        parsedValidDays?.let { it in 1..30 } == true
    val canSave = connection != null && fieldsValid && !state.bitwardenSendBusy && !state.bitwardenSendWriteFrozen && !selectingFile &&
        (sendType != BitwardenSendCreateType.FILE || connection.premium)
    TrackDesktopEditorChanges("send.create", title.isNotEmpty() || text.isNotEmpty() || notes.isNotEmpty() || password.isNotEmpty() ||
        maxAccessCount.isNotEmpty() || validDays != "7" || hideEmail || hideText || selectedFile != null)
    val requestLeave = rememberDesktopLeave {
        selectedFile?.bytes?.fill(0); selectedFile = null; onNavigateBack()
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(!state.bitwardenSendBusy) { requestLeave() }
    fun leaveScreen() {
        selectedFile?.bytes?.fill(0)
        selectedFile = null
        onNavigateBack()
    }
    fun submitSend() {
        if (!canSave) return
        submitRequested = true
        when (sendType) {
            BitwardenSendCreateType.TEXT -> state.createBitwardenTextSend(
                BitwardenTextSendDraft(
                    name = title.trim(),
                    text = text,
                    notes = notes.trim(),
                    password = password,
                    maxAccessCount = parsedMaxAccessCount,
                    validDays = parsedValidDays ?: 7,
                    hideEmail = hideEmail,
                    hideText = hideText,
                ),
            )
            BitwardenSendCreateType.FILE -> {
                val file = selectedFile ?: return
                state.createBitwardenFileSend(
                    BitwardenFileSendDraft(
                        name = title.trim(),
                        fileName = file.displayName,
                        fileBytes = file.bytes,
                        notes = notes.trim(),
                        password = password,
                        maxAccessCount = parsedMaxAccessCount,
                        validDays = parsedValidDays ?: 7,
                        hideEmail = hideEmail,
                    ),
                )
            }
        }
    }

    LaunchedEffect(state.bitwardenSendMessage, state.bitwardenSendError, state.bitwardenSendBusy) {
        if (!submitRequested || state.bitwardenSendBusy) return@LaunchedEffect
        when {
            state.bitwardenSendMessage != null -> { state.desktopWorkspace.resetEditors(); leaveScreen() }
            state.bitwardenSendError != null -> {
                selectedFile = null
                submitRequested = false
            }
        }
    }

    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val editorBg = if (desktop) colors.surfaceContainerLowest else colors.surface
    val createScroll = rememberScrollState()
    Scaffold(
        modifier = modifier,
        containerColor = editorBg,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(Res.string.send_create_title),
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = requestLeave, enabled = !state.bitwardenSendBusy) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.back))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = editorBg,
                        scrolledContainerColor = editorBg,
                    ),
                )
                if (desktop) {
                    HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                }
            }
        },
        bottomBar = {
            if (desktop) {
                Surface(color = colors.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = requestLeave,
                                enabled = !state.bitwardenSendBusy,
                            ) {
                                Text(stringResource(Res.string.cancel))
                            }
                            Button(
                                onClick = ::submitSend,
                                enabled = canSave,
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                if (state.bitwardenSendBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.save), modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.save))
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!desktop) {
                FloatingActionButton(
                    onClick = ::submitSend,
                    containerColor = if (canSave) {
                        colors.primaryContainer
                    } else {
                        colors.surfaceVariant
                    },
                    contentColor = if (canSave) {
                        colors.onPrimaryContainer
                    } else {
                        colors.onSurfaceVariant
                    },
                ) {
                    if (state.bitwardenSendBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.save))
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(createScroll)
                    .padding(horizontal = if (desktop) 24.dp else 16.dp, vertical = if (desktop) 20.dp else 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier.then(if (desktop) Modifier.widthIn(max = 760.dp) else Modifier).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (submitRequested || state.bitwardenSendBusy) {
                        SendStateBanner(stringResource(Res.string.kmp_send_create_in_progress))
                    }
                    state.bitwardenSendError?.let { SendStateBanner(stringResource(Res.string.pc_send_failed), error = true, onDismiss = state::clearBitwardenSendResult) }

                    SendFormSectionCard(title = stringResource(Res.string.send_account_section_title)) {
                        if (connection == null) {
                            SendStateBanner(stringResource(Res.string.send_account_locked_hint), error = true)
                        } else {
                            SendAccountChoiceRow(connection.email, connection.vaultUrl)
                        }
                    }

                    SendFormSectionCard(title = stringResource(Res.string.send_type_section_title)) {
                        if (desktop) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                            ) {
                                ToggleButton(
                                    checked = sendType == BitwardenSendCreateType.TEXT,
                                    onCheckedChange = { sendType = BitwardenSendCreateType.TEXT },
                                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                    colors = ToggleButtonDefaults.colors(
                                        containerColor = colors.surfaceContainerHigh,
                                        contentColor = colors.onSurfaceVariant,
                                        checkedContainerColor = colors.secondaryContainer,
                                        checkedContentColor = colors.onSecondaryContainer,
                                    ),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (sendType == BitwardenSendCreateType.TEXT) {
                                        Icon(MonicaIcons.Action.check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(stringResource(Res.string.send_type_text))
                                }
                                ToggleButton(
                                    checked = sendType == BitwardenSendCreateType.FILE,
                                    enabled = connection?.premium == true,
                                    onCheckedChange = { sendType = BitwardenSendCreateType.FILE },
                                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                    colors = ToggleButtonDefaults.colors(
                                        containerColor = colors.surfaceContainerHigh,
                                        contentColor = colors.onSurfaceVariant,
                                        checkedContainerColor = colors.secondaryContainer,
                                        checkedContentColor = colors.onSecondaryContainer,
                                    ),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (sendType == BitwardenSendCreateType.FILE) {
                                        Icon(MonicaIcons.Action.check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(stringResource(Res.string.send_type_file))
                                }
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = sendType == BitwardenSendCreateType.TEXT,
                                    onClick = { sendType = BitwardenSendCreateType.TEXT },
                                    label = { Text(stringResource(Res.string.send_type_text)) },
                                    leadingIcon = if (sendType == BitwardenSendCreateType.TEXT) {
                                        { Icon(MonicaIcons.Action.check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                    } else null,
                                )
                                FilterChip(
                                    selected = sendType == BitwardenSendCreateType.FILE,
                                    enabled = connection?.premium == true,
                                    onClick = { sendType = BitwardenSendCreateType.FILE },
                                    label = { Text(stringResource(Res.string.send_type_file)) },
                                    leadingIcon = if (sendType == BitwardenSendCreateType.FILE) {
                                        { Icon(MonicaIcons.Action.check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                    } else null,
                                )
                            }
                        }
                        if (connection?.premium != true) {
                            SendStateBanner(stringResource(Res.string.send_file_premium_required_hint))
                        }
                    }

                    SendFormSectionCard(
                        title = stringResource(
                            if (sendType == BitwardenSendCreateType.FILE) Res.string.send_file_send_heading
                            else Res.string.send_text_send_heading,
                        ),
                    ) {
                        val fieldShape = RoundedCornerShape(if (desktop) 14.dp else 12.dp)
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(Res.string.title)) },
                            singleLine = true,
                            shape = fieldShape,
                        )
                        if (sendType == BitwardenSendCreateType.TEXT) {
                            OutlinedTextField(
                                value = text,
                                onValueChange = { text = it },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp),
                                label = { Text(stringResource(Res.string.send_content_label)) },
                                shape = fieldShape,
                            )
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    if (selectingFile) return@FilledTonalButton
                                    selectingFile = true
                                    fileSelectionError = null
                                    pickerScope.launch {
                                        runCatching { state.chooseBitwardenSendFile() }
                                            .onSuccess { file ->
                                                if (file != null) {
                                                    selectedFile?.bytes?.fill(0)
                                                    selectedFile = file
                                                    if (title.isBlank()) title = file.displayName
                                                }
                                            }
                                            .onFailure { failure ->
                                                fileSelectionError = failure.message ?: "File selection failed"
                                            }
                                        selectingFile = false
                                    }
                                },
                                enabled = connection?.premium == true && !selectingFile && !state.bitwardenSendBusy,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (selectingFile) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(MonicaIcons.Field.document, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(selectedFile?.displayName ?: stringResource(Res.string.send_select_file))
                                }
                            }
                            selectedFile?.let { file ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surfaceContainer,
                                ) {
                                    Text(
                                        stringResource(
                                            Res.string.send_selected_file_meta,
                                            file.displayName,
                                            formatBitwardenFileSize(file.bytes.size.toLong()),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }
                            fileSelectionError?.let { SendStateBanner(it, error = true, onDismiss = { fileSelectionError = null }) }
                        }
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(Res.string.notes_optional)) },
                            shape = fieldShape,
                        )
                    }

                    SendFormSectionCard(title = stringResource(Res.string.send_options_section_title)) {
                        val fieldShape = RoundedCornerShape(if (desktop) 14.dp else 12.dp)
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(Res.string.send_access_password_optional)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = fieldShape,
                        )
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val stackNumeric = maxWidth < 420.dp || LocalDensity.current.fontScale > 1.3f
                            if (stackNumeric) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = maxAccessCount,
                                        onValueChange = { maxAccessCount = it.filter(Char::isDigit) },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(Res.string.send_max_access_count)) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = fieldShape,
                                    )
                                    OutlinedTextField(
                                        value = validDays,
                                        onValueChange = { validDays = it.filter(Char::isDigit) },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(Res.string.send_valid_days)) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = fieldShape,
                                    )
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = maxAccessCount,
                                        onValueChange = { maxAccessCount = it.filter(Char::isDigit) },
                                        modifier = Modifier.weight(1f),
                                        label = { Text(stringResource(Res.string.send_max_access_count)) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = fieldShape,
                                    )
                                    OutlinedTextField(
                                        value = validDays,
                                        onValueChange = { validDays = it.filter(Char::isDigit) },
                                        modifier = Modifier.weight(1f),
                                        label = { Text(stringResource(Res.string.send_valid_days)) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = fieldShape,
                                    )
                                }
                            }
                        }
                        if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                        SendSwitchRow(
                            title = stringResource(Res.string.send_hide_email),
                            description = stringResource(Res.string.send_hide_email_desc),
                            checked = hideEmail,
                            onCheckedChange = { hideEmail = it },
                        )
                        if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                        SendSwitchRow(
                            title = stringResource(Res.string.send_hide_text),
                            description = stringResource(Res.string.send_hide_text_desc),
                            checked = hideText,
                            onCheckedChange = { hideText = it },
                        )
                    }
                    Spacer(Modifier.height(if (desktop) 20.dp else 76.dp))
                }
            }
            if (desktop) {
                DesktopContentScrollbar(createScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesktopSendDetailView(
    send: BitwardenSendItem,
    accountEmail: String,
    serverUrl: String,
    onCopyLink: () -> Unit,
    onOpenLink: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DesktopExpressive.identity,
            color = colors.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().desktopHeroContainer(DesktopExpressive.identity).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = DesktopExpressive.badge,
                        color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (send.isTextType) MonicaIcons.Navigation.send else MonicaIcons.Field.document,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = send.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = stringResource(if (send.isTextType) Res.string.send_type_text else Res.string.send_type_file) +
                                if (accountEmail.isNotBlank()) " · $accountEmail" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (serverUrl.isNotBlank()) {
                            Text(
                                text = serverUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (send.hasPassword) SendMetaTag(MonicaIcons.Field.key, stringResource(Res.string.send_tag_password_protected))
                    if (send.isTextHidden) SendMetaTag(MonicaIcons.Action.visibilityOff, stringResource(Res.string.send_tag_hidden_content))
                    if (send.disabled) SendMetaTag(MonicaIcons.Field.security, stringResource(Res.string.send_tag_disabled))
                    SendMetaTag(MonicaIcons.Action.refresh, stringResource(Res.string.send_tag_access_count, send.accessCount))
                    send.maxAccessCount?.let { SendMetaTag(MonicaIcons.Navigation.send, stringResource(Res.string.send_tag_limit, it)) }
                    send.expirationAtEpochMillis?.let { SendMetaTag(MonicaIcons.Action.history, stringResource(Res.string.send_tag_expire, formatEpochDate(it))) }
                    if (send.isFileType && send.fileSize.isNotBlank()) SendMetaTag(MonicaIcons.Field.document, send.fileSize)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onCopyLink,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Icon(MonicaIcons.Action.copy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.send_copy_link))
                    }
                    FilledTonalButton(
                        onClick = onOpenLink,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Icon(MonicaIcons.Action.link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.open_link))
                    }
                }
            }
        }
        val body = when {
            send.isTextType && send.textContent.isNotBlank() -> send.textContent
            send.isFileType -> send.fileName.ifBlank { stringResource(Res.string.send_file_fallback_name) }
            else -> ""
        }
        if (body.isNotBlank() || send.notes.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = DesktopExpressive.pane,
                color = colors.surfaceContainerLow,
                border = desktopCardBorder(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(if (send.isFileType) Res.string.send_file_send_heading else Res.string.send_content_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                    )
                    if (body.isNotBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceContainerLowest,
                            border = desktopCardBorder(),
                        ) {
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                            )
                        }
                    }
                    if (send.notes.isNotBlank() && send.notes != body) {
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                        Text(
                            text = stringResource(Res.string.notes),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            text = send.notes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SendConnectedAccountCard(
    email: String,
    serverUrl: String,
    premium: Boolean,
    lastSyncAtEpochMillis: Long,
) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
        border = if (desktop) desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainerHigh),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(if (desktop) 14.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (desktop) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Field.account, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Icon(
                    MonicaIcons.Field.account,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = colors.primary,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(email, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    serverUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (lastSyncAtEpochMillis > 0L) {
                        stringResource(Res.string.kmp_send_last_sync, formatEpochDate(lastSyncAtEpochMillis))
                    } else {
                        stringResource(Res.string.kmp_send_never_synced)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (premium) {
                Surface(
                    shape = CircleShape,
                    color = colors.tertiaryContainer,
                ) {
                    Text(
                        stringResource(Res.string.kmp_send_premium),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onTertiaryContainer,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SendHeroCard(sendCount: Int, textCount: Int, fileCount: Int) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (desktop) {
        Surface(
            shape = DesktopExpressive.identity,
            color = colors.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().desktopHeroContainer(DesktopExpressive.identity).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(MonicaIcons.Navigation.send, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(Res.string.send_secure_share_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            stringResource(Res.string.send_secure_share_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SendHeroChip(stringResource(Res.string.send_chip_total, sendCount))
                    SendHeroChip(stringResource(Res.string.send_chip_text, textCount))
                    SendHeroChip(stringResource(Res.string.send_chip_file, fileCount))
                }
            }
        }
        return
    }
    val gradient = Brush.linearGradient(
        colors = listOf(
            colors.primaryContainer.copy(alpha = 0.9f),
            colors.tertiaryContainer.copy(alpha = 0.7f),
        ),
    )
    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().background(gradient).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    MonicaIcons.Navigation.send,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(Res.string.send_secure_share_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                stringResource(Res.string.send_secure_share_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SendHeroChip(stringResource(Res.string.send_chip_total, sendCount))
                SendHeroChip(stringResource(Res.string.send_chip_text, textCount))
                SendHeroChip(stringResource(Res.string.send_chip_file, fileCount))
            }
        }
    }
}

@Composable
private fun SendHeroChip(label: String) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (desktop) colors.surfaceContainerLowest else colors.surface.copy(alpha = 0.45f),
        border = if (desktop) desktopCardBorder() else null,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurface,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SendItemCard(
    send: BitwardenSendItem,
    accountEmail: String,
    serverUrl: String,
    onCopyLink: () -> Unit,
    onOpenLink: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    mutable: Boolean,
    alwaysExpanded: Boolean = false,
) {
    var expanded by remember(send.id) { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "send-arrow",
    )
    Card(
        modifier = Modifier.fillMaxWidth().then(if (alwaysExpanded) Modifier else Modifier.clickable(interactionSource = interactions, indication = null, role = Role.Button) { expanded = !expanded }),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (send.isTextType) MonicaIcons.Navigation.send else MonicaIcons.Action.cloudOff,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            send.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (send.isTextType) {
                                stringResource(Res.string.send_type_text)
                            } else {
                                stringResource(Res.string.send_type_file)
                            } + " · " + accountEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!alwaysExpanded) DisclosureIcon(interactions, MonicaIcons.Action.expandMore,
                    Modifier.size(24.dp).rotate(arrowRotation))
            }

            AnimatedVisibility(
                visible = alwaysExpanded || expanded,
                enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(140)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            MonicaIcons.Field.account,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(accountEmail, style = MaterialTheme.typography.labelLarge)
                            Text(
                                serverUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val body = when {
                        send.isTextType && send.textContent.isNotBlank() -> send.textContent
                        send.isFileType -> send.fileName.ifBlank { stringResource(Res.string.send_file_fallback_name) }
                        else -> send.notes
                    }
                    if (body.isNotBlank()) {
                        Text(
                            body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (send.notes.isNotBlank() && send.notes != body) {
                        Text(
                            send.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (send.hasPassword) {
                            SendMetaTag(MonicaIcons.Field.key, stringResource(Res.string.send_tag_password_protected))
                        }
                        if (send.isTextHidden) {
                            SendMetaTag(MonicaIcons.Action.visibilityOff, stringResource(Res.string.send_tag_hidden_content))
                        }
                        if (send.disabled) {
                            SendMetaTag(MonicaIcons.Field.security, stringResource(Res.string.send_tag_disabled))
                        }
                        SendMetaTag(MonicaIcons.Action.refresh, stringResource(Res.string.send_tag_access_count, send.accessCount))
                        send.maxAccessCount?.let {
                            SendMetaTag(MonicaIcons.Navigation.send, stringResource(Res.string.send_tag_limit, it))
                        }
                        send.expirationAtEpochMillis?.let {
                            SendMetaTag(MonicaIcons.Action.history, stringResource(Res.string.send_tag_expire, formatEpochDate(it)))
                        }
                        if (send.isFileType && send.fileSize.isNotBlank()) {
                            SendMetaTag(MonicaIcons.Field.document, send.fileSize)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onCopyLink,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(MonicaIcons.Action.copy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.send_copy_link), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenLink,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(MonicaIcons.Action.link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.open_link), maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = onDelete,
                        enabled = mutable,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(MonicaIcons.Action.delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.delete))
                    }
                    OutlinedButton(onClick = onEdit, enabled = mutable && send.encryptedJson.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("send-edit-${send.id}")) {
                        Text(stringResource(Res.string.pc_send_edit))
                    }
                }
            }
        }
    }
}

@Composable
private fun SendMetaTag(icon: ImageVector, label: String) {
    Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SendFormSectionCard(title: String, content: @Composable () -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
        border = if (desktop) desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(if (desktop) 18.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                title,
                style = if (desktop) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Bold,
                color = colors.primary,
            )
            content()
        }
    }
}

@Composable
private fun SendAccountChoiceRow(email: String, serverUrl: String) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (desktop) 14.dp else 16.dp),
        color = if (desktop) colors.surfaceContainer else colors.primaryContainer,
        contentColor = if (desktop) colors.onSurface else colors.onPrimaryContainer,
        border = if (desktop) desktopCardBorder() else BorderStroke(1.dp, colors.primary),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (desktop) {
                Surface(
                    modifier = Modifier.size(34.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Field.key, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Icon(MonicaIcons.Field.key, contentDescription = null)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(email, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(serverUrl, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(MonicaIcons.Action.check, contentDescription = null, tint = colors.primary)
        }
    }
}

@Composable
private fun SendSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SendEmptyStateCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                MonicaIcons.Action.cloudOff,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(14.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            action?.let {
                Spacer(Modifier.height(16.dp))
                it()
            }
        }
    }
}

@Composable
private fun SendStateBanner(
    message: String,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            )
            onDismiss?.let {
                IconButton(onClick = it, modifier = Modifier.size(32.dp)) {
                    Icon(MonicaIcons.Action.clear, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun bitwardenServerPresetLabel(preset: BitwardenServerPreset): String = when (preset) {
    BitwardenServerPreset.US -> stringResource(Res.string.kmp_send_server_us)
    BitwardenServerPreset.EU -> stringResource(Res.string.kmp_send_server_eu)
    BitwardenServerPreset.SELF_HOSTED -> stringResource(Res.string.kmp_send_server_self_hosted)
}

@Composable
private fun bitwardenProviderName(provider: Int): String = when (provider) {
    BitwardenSendService.PROVIDER_AUTHENTICATOR -> stringResource(Res.string.kmp_send_provider_authenticator)
    BitwardenSendService.PROVIDER_EMAIL -> stringResource(Res.string.kmp_send_provider_email)
    BitwardenSendService.PROVIDER_DUO -> stringResource(Res.string.kmp_send_provider_duo)
    BitwardenSendService.PROVIDER_YUBIKEY -> stringResource(Res.string.kmp_send_provider_yubikey)
    BitwardenSendService.PROVIDER_ORGANIZATION_DUO -> stringResource(Res.string.kmp_send_provider_organization_duo)
    BitwardenSendService.PROVIDER_WEBAUTHN -> stringResource(Res.string.kmp_send_provider_webauthn)
    BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL -> stringResource(Res.string.kmp_send_provider_new_device_email)
    else -> stringResource(Res.string.kmp_send_provider_unknown, provider)
}

@Composable
private fun bitwardenProviderHint(provider: Int): String = when (provider) {
    BitwardenSendService.PROVIDER_AUTHENTICATOR -> stringResource(Res.string.kmp_send_provider_authenticator_hint)
    BitwardenSendService.PROVIDER_EMAIL -> stringResource(Res.string.kmp_send_provider_email_hint)
    BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL -> stringResource(Res.string.kmp_send_provider_new_device_email_hint)
    else -> ""
}

@Composable
private fun bitwardenProviderGuide(provider: Int): String = when (provider) {
    BitwardenSendService.PROVIDER_AUTHENTICATOR -> stringResource(Res.string.kmp_send_provider_authenticator_guide)
    BitwardenSendService.PROVIDER_EMAIL -> stringResource(Res.string.kmp_send_provider_email_guide)
    BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL -> stringResource(Res.string.kmp_send_provider_new_device_email_guide)
    else -> stringResource(Res.string.kmp_send_provider_generic_guide)
}

@Composable
private fun bitwardenProviderFieldLabel(provider: Int): String = when (provider) {
    BitwardenSendService.PROVIDER_AUTHENTICATOR -> stringResource(Res.string.kmp_send_authenticator_code)
    BitwardenSendService.PROVIDER_EMAIL -> stringResource(Res.string.kmp_send_email_code)
    BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL -> stringResource(Res.string.kmp_send_new_device_code)
    else -> stringResource(Res.string.verification_code)
}

internal fun choosePreferredBitwardenProvider(providers: List<Int>): Int = when {
    BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL in providers -> BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL
    BitwardenSendService.PROVIDER_AUTHENTICATOR in providers -> BitwardenSendService.PROVIDER_AUTHENTICATOR
    BitwardenSendService.PROVIDER_EMAIL in providers -> BitwardenSendService.PROVIDER_EMAIL
    else -> providers.firstOrNull() ?: BitwardenSendService.PROVIDER_AUTHENTICATOR
}

private fun formatBitwardenFileSize(sizeBytes: Long): String = when {
    sizeBytes < 1024L -> "$sizeBytes B"
    sizeBytes < 1024L * 1024L -> "${sizeBytes / 1024L} KB"
    else -> "${sizeBytes / (1024L * 1024L)} MB"
}

private fun isNumericBitwardenProvider(provider: Int): Boolean = provider in setOf(
    BitwardenSendService.PROVIDER_AUTHENTICATOR,
    BitwardenSendService.PROVIDER_EMAIL,
    BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL,
)

private fun String.filterForBitwardenProvider(provider: Int): String =
    if (isNumericBitwardenProvider(provider)) filter(Char::isDigit) else this
