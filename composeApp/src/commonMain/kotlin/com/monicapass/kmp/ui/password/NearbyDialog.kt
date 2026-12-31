package com.monicapass.kmp.ui.password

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
internal fun NearbyDialog(state: VaultAppState, sync: NearbySync, dismiss: () -> Unit) {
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
    var selected by remember { mutableStateOf(emptySet<String>()) }
    DisposableEffect(state) {
        state.nearbyDialogOpen = true
        onDispose { state.nearbyDialogOpen = false }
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
    fun start(mode: NearbyMode?, pending: NearbyReview? = null) {
        val current = snapshot ?: return
        if (job != null || pending !== review || (mode == null && pending == null && !forget)) return
        retryMode = mode
        sending = null
        forget = false
        counts = null
        val link = invitation
        invitation = ""
        status = Res.string.nearby_status_connecting
        val accepted = selected
        review = null
        selected = emptySet()
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (pending != null) {
                    state.applyNearby(generation, pending, accepted)
                    counts = (pending.added + accepted.size) to (pending.skipped + pending.changes.size - accepted.size)
                    status = Res.string.nearby_status_completed
                } else if (mode == null) {
                    state.saveNearbyPeer(generation, current.peer, null)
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
    fun selectDevice(device: NearbyPeer, automatic: Boolean = device.automatic) {
        if (job != null) return
        status = null
        counts = null
        retryMode = null
        invitation = ""
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (automatic != device.automatic) state.saveNearbyPeer(generation, device, device.copy(automatic = automatic))
                snapshot = state.nearbySnapshot(generation, device.pairId)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = Res.string.nearby_status_failed }
            finally { job = null }
        }
        job?.start()
    }
    AlertDialog(onDismissRequest = ::close, shape = DesktopExpressive.dialog,
        icon = { Icon(MonicaIcons.Action.sync, null) },
        title = { Text(stringResource(Res.string.nearby_menu_sync)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                        Text(change.local.title, maxLines = 2)
                                        Text(changeDescription(change), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Button({ start(null, pending) }, Modifier.fillMaxWidth(), enabled = selected.isNotEmpty()) {
                            Text(stringResource(Res.string.kmp_sync_apply) + " · " + selected.size)
                        }
                        TextButton({ start(null, pending) }, enabled = selected.isEmpty()) {
                            Text(stringResource(Res.string.nearby_keep_all))
                        }
                    }
                    peer == null -> {
                        current.devices.firstOrNull()?.let { device ->
                            TextButton({ selectDevice(device) }) { Text(stringResource(Res.string.cancel)) }
                        }
                        Text(stringResource(Res.string.nearby_intro))
                        OutlinedTextField(invitation, { if (it.length <= 512) invitation = it }, Modifier.fillMaxWidth(),
                            singleLine = true, label = { Text(stringResource(Res.string.nearby_paste_hint)) })
                        Button({ start(NearbyMode.PAIR) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(if (invitation.isBlank()) Res.string.nearby_generate_hint else Res.string.nearby_pair_title))
                        }
                    }
                    else -> {
                        Text(peer.name, style = MaterialTheme.typography.titleMedium)
                        if (current.devices.size > 1 && !forget && mode == null) {
                            current.devices.forEach { device ->
                                FilterChip(selected = device == peer, onClick = { selectDevice(device) }, label = {
                                    Text(device.name + " · " + device.remoteId.takeLast(6) + if (device.pending.isEmpty()) "" else " (" + device.pending.size + ")")
                                })
                            }
                        }
                        if (forget) {
                            Text(stringResource(Res.string.nearby_forget_body))
                            TextButton({ start(null) }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
                        } else {
                            val count = current.entries.size + if (mode == NearbyMode.SEND) 0 else current.returning.size
                            Text(stringResource(Res.string.nearby_login_scope, count))
                            if (mode != null) {
                                Button({ start(mode) }, Modifier.fillMaxWidth()) {
                                    Text(stringResource(if (mode == NearbyMode.BOTH) Res.string.nearby_both else Res.string.export_data_button) + " · " + count)
                                }
                            } else {
                                Text(stringResource(Res.string.nearby_manual_both_hint), style = MaterialTheme.typography.bodySmall)
                                Button({ sending = NearbyMode.BOTH }, Modifier.fillMaxWidth()) {
                                    Text(stringResource(Res.string.nearby_both))
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton({ sending = NearbyMode.SEND }, Modifier.weight(1f), enabled = current.entries.isNotEmpty()) {
                                        Text(stringResource(Res.string.export_data_button))
                                    }
                                    FilledTonalButton({ start(NearbyMode.RECEIVE) }, Modifier.weight(1f)) { Text(stringResource(Res.string.import_data_button)) }
                                }
                                if (current.changes.isNotEmpty()) {
                                    FilledTonalButton({ review = NearbyReview(peer, 0, 0, current.changes) }, Modifier.fillMaxWidth()) {
                                        Text(stringResource(Res.string.nearby_review) + " · " + current.changes.size)
                                    }
                                }
                                Row(Modifier.fillMaxWidth().toggleable(peer.automatic) { selectDevice(peer, it) },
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
                    retry != null && retry != NearbyMode.PAIR && mode == null && !forget &&
                    (retry != NearbyMode.SEND || current.entries.isNotEmpty())) {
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
    val local = change.local.nearbyContent()
    val remote = change.remote.nearbyContent()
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
    if (local.notes != remote.notes) fields += stringResource(Res.string.kmp_sync_field_notes)
    if (local.copy(username = remote.username, password = remote.password, website = remote.website,
            appName = remote.appName, appPackageName = remote.appPackageName, notes = remote.notes,
            isDeleted = remote.isDeleted, passwordHistory = remote.passwordHistory) != remote) {
        fields += stringResource(Res.string.kmp_sync_field_other)
    }
    return fields.joinToString(" · ")
}
