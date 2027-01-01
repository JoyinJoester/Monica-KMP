package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.ChoiceMenu
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.nearby.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NearbyDialog(state: VaultAppState, sync: NearbySync, startRtc: Boolean = false, dismiss: () -> Unit) {
    val generation = remember { state.nearbyGeneration }
    val scope = rememberCoroutineScope()
    val uiContext = scope.coroutineContext.minusKey(Job)
    var snapshot by remember { mutableStateOf<NearbySnapshot?>(null) }
    var invitation by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null) }
    var counts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var retryMode by remember { mutableStateOf<NearbyMode?>(null) }
    var forget by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf<NearbyMode?>(null) }
    var review by remember { mutableStateOf<NearbyReview?>(null) }
    DisposableEffect(state) {
        state.nearbyDialogOpen = true
        onDispose { state.nearbyDialogOpen = false }
    }
    var rtc by remember { mutableStateOf(startRtc) }
    if (rtc) {
        RtcDialog(state, sync, generation, dismiss)
        return
    }
    LaunchedEffect(generation) {
        try { snapshot = state.nearbySnapshot(generation) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { status = Res.string.nearby_status_failed }
    }
    fun close() {
        job?.cancel()
        dismiss()
    }
    fun start(mode: NearbyMode?, pending: NearbyReview? = null, accepted: Set<String> = emptySet()) {
        val current = snapshot ?: return
        if (job != null || pending !== review || (mode == null && pending == null && !forget)) return
        retryMode = mode
        sending = null
        forget = false
        counts = null
        val link = invitation
        invitation = ""
        status = Res.string.nearby_status_connecting
        review = null
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (pending != null) {
                    state.applyNearby(generation, pending, accepted)
                    counts = (pending.added + accepted.size) to (pending.skipped + pending.changes.size - accepted.size)
                    status = Res.string.nearby_status_completed
                } else if (mode == null) {
                    state.saveNearbyPeer(generation, current.peer, null)
                    sync.revoke(checkNotNull(current.peer))
                    status = null
                } else {
                    val result = state.transferNearby(generation, sync, mode, current, link) { value ->
                        withContext(uiContext) { code = value }
                    }
                    if (result != null) {
                        counts = result.added to result.skipped
                        review = result.takeIf { it.changes.isNotEmpty() }
                    }
                    status = if (review == null) Res.string.nearby_status_completed else null
                }
            } catch (_: TimeoutCancellationException) { status = Res.string.nearby_status_failed }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = Res.string.nearby_status_failed }
            finally {
                code = ""
                snapshot = if (isActive) runCatching { state.nearbySnapshot(generation, if (mode == null && pending == null) null else current.peer?.pairId) }.getOrNull() else null
                job = null
            }
        }
        job?.start()
    }
    fun selectDevice(device: NearbyPeer, next: NearbyPeer = device) {
        if (job != null) return
        status = null
        counts = null
        retryMode = null
        invitation = ""
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (next != device) {
                    state.saveNearbyPeer(generation, device, next)
                    if (next.database != device.database || next.fullVault != device.fullVault) sync.revoke(device)
                }
                snapshot = state.nearbySnapshot(generation, device.pairId)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = Res.string.nearby_status_failed }
            finally { job = null }
        }
        job?.start()
    }
    AlertDialog(onDismissRequest = ::close, shape = DesktopExpressive.dialog,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        icon = { Icon(MonicaIcons.Action.sync, null) },
        title = { Text(stringResource(Res.string.nearby_menu_sync)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!startRtc && job == null && review == null && sending == null && !forget) {
                    FilledTonalButton({ rtc = true }, Modifier.fillMaxWidth()) { Text(stringResource(Res.string.rtc_title)) }
                }
                val current = snapshot
                val peer = current?.peer
                val pending = review
                val mode = sending
                when {
                    code.isNotEmpty() -> {
                        Text(stringResource(Res.string.nearby_share_hint))
                        val bitmap = remember(code) {
                            runCatching {
                                val bytes = renderQrCodePng(code, 640)
                                try { decodeImageBitmap(bytes) } finally { bytes.fill(0) }
                            }.getOrNull()
                        }
                        bitmap?.let { Image(it, null, Modifier.align(Alignment.CenterHorizontally).size(208.dp)
                            .background(Color.White).padding(8.dp)) }
                        SelectionContainer { Text(code, style = MaterialTheme.typography.bodySmall) }
                    }
                    job != null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    current == null -> Unit
                    pending != null -> {
                        NearbyDecisions(pending) { start(null, pending, it) }
                    }
                    peer == null -> {
                        current.devices.firstOrNull()?.let { device ->
                            TextButton({ selectDevice(device) }) { Text(stringResource(Res.string.cancel)) }
                        }
                        Text(stringResource(Res.string.nearby_intro))
                        ExpressiveFormField(invitation, { if (it.length <= 512) invitation = it }, Modifier.fillMaxWidth(),
                            singleLine = true, label = { Text(stringResource(Res.string.nearby_paste_hint)) })
                        Button({ start(NearbyMode.PAIR) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(if (invitation.isBlank()) Res.string.nearby_generate_hint else Res.string.nearby_pair_title))
                        }
                    }
                    else -> {
                        if (current.devices.size > 1 && !forget && mode == null) {
                            ChoiceMenu(
                                labels = current.devices.map { device ->
                                    val reviews = if (device.reviews.isEmpty()) "" else " (${device.reviews.size})"
                                    device.name + " · " + device.remoteId.takeLast(6) + reviews
                                },
                                selectedIndex = current.devices.indexOfFirst { it.pairId == peer.pairId },
                            ) { selectDevice(current.devices[it]) }
                        } else {
                            Text(peer.name, style = MaterialTheme.typography.titleMedium)
                        }
                        if (forget) {
                            Text(stringResource(Res.string.nearby_forget_body))
                            TextButton({ start(null) }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
                        } else {
                            val count = current.selected(mode ?: NearbyMode.BOTH).size
                            val database = state.providers.mdbx.nearbyDatabase()
                            if (mode == null && (database != null || peer.database != null)) {
                                Text(stringResource(Res.string.v2_select_database), style = MaterialTheme.typography.labelLarge)
                                SyncDatabaseChoices(
                                    local = peer.database == null,
                                    current = peer.database != null && peer.database == database?.identity,
                                    name = database?.let { state.providers.mdbx.connection?.name.orEmpty() },
                                    enabled = peer.reviews.isEmpty(),
                                ) { local -> selectDevice(peer, peer.selectDatabase(if (local) null else database?.identity)) }
                            }
                            if (mode == null && peer.database == null) {
                                Row(Modifier.fillMaxWidth().toggleable(peer.fullVault, enabled = peer.reviews.isEmpty()) {
                                    selectDevice(peer, peer.copy(fullVault = it, automatic = false, checkpoint = null, wireVersions = emptyMap()))
                                }, verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(Res.string.nearby_expanded_scope), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    Switch(peer.fullVault, onCheckedChange = null, enabled = peer.reviews.isEmpty())
                                }
                            } else if (peer.fullVault) {
                                Text(stringResource(Res.string.nearby_expanded_scope), style = MaterialTheme.typography.bodySmall)
                            }
                            if (current.unavailable) Text("MDBX · " + stringResource(Res.string.v2_select_database))
                            else if (!peer.fullVault) Text(stringResource(Res.string.nearby_login_scope, count))
                            if (mode != null) {
                                Button({ start(mode) }, Modifier.fillMaxWidth()) {
                                    Text(stringResource(if (mode == NearbyMode.BOTH) Res.string.nearby_both else Res.string.export_data_button) + " · " + count)
                                }
                            } else {
                                Text(stringResource(Res.string.nearby_manual_both_hint), style = MaterialTheme.typography.bodySmall)
                                Button({ sending = NearbyMode.BOTH }, Modifier.fillMaxWidth(), enabled = !current.unavailable) {
                                    Text(stringResource(Res.string.nearby_both))
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton({ sending = NearbyMode.SEND }, Modifier.weight(1f), enabled = current.selected(NearbyMode.SEND).isNotEmpty()) {
                                        Text(stringResource(Res.string.export_data_button))
                                    }
                                    FilledTonalButton({ start(NearbyMode.RECEIVE) }, Modifier.weight(1f), enabled = !current.unavailable) { Text(stringResource(Res.string.import_data_button)) }
                                }
                                if (current.changes.isNotEmpty()) {
                                    FilledTonalButton({ review = NearbyReview(peer, 0, 0, current.changes) }, Modifier.fillMaxWidth()) {
                                        Text(stringResource(Res.string.nearby_review) + " · " + current.changes.size)
                                    }
                                }
                                Row(Modifier.fillMaxWidth().toggleable(peer.automatic) { selectDevice(peer, peer.copy(automatic = it)) },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(Res.string.nearby_automatic), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    Switch(peer.automatic, onCheckedChange = null)
                                }
                                if (current.devices.size < MAX_NEARBY_DEVICES) {
                                    TextButton({
                                        snapshot = NearbySnapshot(null, emptyList(), devices = current.devices)
                                        counts = null
                                        status = null
                                    }) { Text(stringResource(Res.string.nearby_add_device)) }
                                }
                                TextButton({ forget = true }) { Text(stringResource(Res.string.nearby_cancel_pairing)) }
                            }
                        }
                    }
                }
                if (code.isEmpty()) status?.let { Text(stringResource(it), color = if (it == Res.string.nearby_status_failed)
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                val retry = retryMode
                if (status == Res.string.nearby_status_failed && job == null && pending == null && peer != null &&
                    !current.unavailable && retry != null && retry != NearbyMode.PAIR && mode == null && !forget &&
                    (retry != NearbyMode.SEND || current.selected(NearbyMode.SEND).isNotEmpty())) {
                    OutlinedButton({
                        status = null
                        if (retry == NearbyMode.RECEIVE) start(retry) else sending = retry
                    }, Modifier.fillMaxWidth()) { Text(stringResource(Res.string.local_retry)) }
                }
                counts?.let { (added, skipped) ->
                    Text(stringResource(Res.string.import_data_success_normal, added) + " · " + stringResource(Res.string.migration_skipped) + " $skipped")
                }
            }
        }, confirmButton = {
            TextButton({ if (sending != null || forget) { sending = null; forget = false } else close() }) {
                Text(stringResource(when {
                    job != null -> Res.string.nearby_cancel_sync
                    sending != null || forget -> Res.string.cancel
                    else -> Res.string.close
                }))
            }
        })
}

@Composable
private fun changeDescription(change: NearbyChange): String {
    if (change.local.login == null || change.remote.login == null || change.addition) {
        return listOfNotNull(
            if (change.conflict) stringResource(Res.string.sync_conflict) else null,
            stringResource(when (change.remote.type) {
                "login" -> Res.string.item_type_password
                "totp" -> Res.string.item_type_authenticator
                "card" -> Res.string.item_type_bank_card
                "document-ref" -> Res.string.item_type_document
                "note" -> Res.string.nav_notes
                "payment-account" -> Res.string.payment_account
                "billing-address" -> Res.string.billing_address
                else -> Res.string.providers_folder
            }),
            if (change.local.files.portableContent() != change.remote.files.portableContent() ||
                change.addition && change.remote.files.isNotEmpty()) stringResource(Res.string.kmp_sync_field_attachments) else null,
            when {
                change.addition -> Res.string.import_data_button
                change.remote.isDeleted -> Res.string.timeline_trash_title
                change.local.isDeleted -> Res.string.note_draft_restore_action
                else -> null
            }?.let { stringResource(it) },
            change.remote.path.joinToString(" / ") { it.title }.takeIf { it.isNotEmpty() },
        ).joinToString(" · ")
    }
    val local = change.local.login.nearbyContent()
    val remote = change.remote.login.nearbyContent()
    val fields = mutableListOf<String>()
    if (change.conflict) fields += stringResource(Res.string.sync_conflict)
    if (local.isDeleted != remote.isDeleted) fields += stringResource(
        if (remote.isDeleted) Res.string.timeline_trash_title else Res.string.note_draft_restore_action)
    if (local.passwordHistory != remote.passwordHistory) fields += stringResource(Res.string.password_history_title)
    if (local.username != remote.username || local.password != remote.password) {
        fields += stringResource(Res.string.kmp_sync_field_account)
    }
    if (local.website != remote.website || local.appName != remote.appName || local.appPackageName != remote.appPackageName) {
        fields += stringResource(Res.string.kmp_sync_field_website)
    }
    if (local.customFields != remote.customFields) fields += stringResource(Res.string.bitwarden_sync_snapshot_custom_fields)
    if (local.attachments != remote.attachments) fields += stringResource(Res.string.kmp_sync_field_attachments)
    if (local.isFavorite != remote.isFavorite) fields += stringResource(Res.string.favorite)
    if (local.category != remote.category || change.local.path != change.remote.path) {
        fields += stringResource(Res.string.category) + " · " + change.remote.path.joinToString(" / ") { it.title }.ifEmpty { remote.category }
    }
    if (local.notes != remote.notes) fields += stringResource(Res.string.kmp_sync_field_notes)
    if (local.copy(category = remote.category, isFavorite = remote.isFavorite, customFields = remote.customFields,
            attachments = remote.attachments, username = remote.username, password = remote.password, website = remote.website,
            appName = remote.appName, appPackageName = remote.appPackageName, notes = remote.notes,
            isDeleted = remote.isDeleted, passwordHistory = remote.passwordHistory) != remote) {
        fields += stringResource(Res.string.kmp_sync_field_other)
    }
    return fields.joinToString(" · ")
}

@Composable
internal fun NearbyDecisions(pending: NearbyReview, apply: (Set<String>) -> Unit) {
    var selected by remember(pending) { mutableStateOf(emptySet<String>()) }
    Text(stringResource(Res.string.kmp_sync_conflict), style = MaterialTheme.typography.titleSmall)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
        items(pending.changes, key = { it.local.id }) { change ->
            val id = change.local.id
            val checked = id in selected
            Row(Modifier.fillMaxWidth().toggleable(checked) { value ->
                selected = if (value) selected + id else selected - id
            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked, onCheckedChange = null)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(if (change.local.title == change.remote.title) change.local.title
                        else change.local.title + " → " + change.remote.title, maxLines = 2)
                    Text(changeDescription(change), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    Button({ apply(selected) }, Modifier.fillMaxWidth(), enabled = selected.isNotEmpty()) {
        Text(stringResource(Res.string.kmp_sync_apply) + " · " + selected.size)
    }
    TextButton({ apply(selected) }, enabled = selected.isEmpty()) {
        Text(stringResource(Res.string.nearby_keep_all))
    }
}

@Composable
internal fun SyncDatabaseChoices(local: Boolean, current: Boolean, name: String?, enabled: Boolean, selectLocal: (Boolean) -> Unit) {
    ConnectedChoiceGroup(
        labels = listOfNotNull(stringResource(Res.string.category_selection_menu_local_database), name),
        selectedIndex = when {
            local -> 0
            current -> 1
            else -> -1
        },
        enabled = { enabled },
    ) { selectLocal(it == 0) }
}
