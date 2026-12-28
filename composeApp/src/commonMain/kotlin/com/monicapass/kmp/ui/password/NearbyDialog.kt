package com.monicapass.kmp.ui.password

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
    var snapshot by remember { mutableStateOf<NearbySnapshot?>(null) }
    var invitation by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null) }
    var counts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var forget by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    LaunchedEffect(generation) {
        try { snapshot = state.nearbySnapshot(generation) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { status = Res.string.nearby_status_failed }
    }
    fun close() {
        job?.cancel()
        dismiss()
    }
    fun start(mode: NearbyMode?) {
        val current = snapshot ?: return
        if (job != null) return
        sending = false
        forget = false
        counts = null
        val link = invitation
        invitation = ""
        status = Res.string.nearby_status_connecting
        job = scope.launch {
            try {
                if (mode == null) {
                    state.saveNearbyPeer(generation, current.peer, null)
                    status = null
                } else {
                    if (mode == NearbyMode.SEND) check(state.nearbySnapshot(generation).entries == current.entries)
                    sync.transfer(mode, current, link,
                        showCode = { value -> withContext(Dispatchers.Main) { code = value } },
                        savePeer = { next -> state.saveNearbyPeer(generation, current.peer, next) },
                        receive = { incoming ->
                            val added = state.receiveNearby(generation, checkNotNull(current.peer), incoming.entries)
                            withContext(Dispatchers.Main) { counts = added to (incoming.skipped + incoming.entries.size - added) }
                        })
                    status = Res.string.nearby_status_completed
                }
            } catch (_: TimeoutCancellationException) { status = Res.string.nearby_status_failed }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = Res.string.nearby_status_failed }
            finally {
                code = ""
                job = null
                snapshot = null
                if (isActive) snapshot = runCatching { state.nearbySnapshot(generation) }.getOrNull()
            }
        }
    }
    AlertDialog(onDismissRequest = ::close, shape = DesktopExpressive.dialog,
        icon = { Icon(MonicaIcons.Action.sync, null) },
        title = { Text(stringResource(Res.string.nearby_menu_sync)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val current = snapshot
                val peer = current?.peer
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
                    peer == null -> {
                        Text(stringResource(Res.string.nearby_intro))
                        OutlinedTextField(invitation, { if (it.length <= 512) invitation = it }, Modifier.fillMaxWidth(),
                            singleLine = true, label = { Text(stringResource(Res.string.nearby_paste_hint)) })
                        Button({ start(NearbyMode.PAIR) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(if (invitation.isBlank()) Res.string.nearby_generate_hint else Res.string.nearby_pair_title))
                        }
                    }
                    else -> {
                        Text(peer.name, style = MaterialTheme.typography.titleMedium)
                        if (forget) {
                            Text(stringResource(Res.string.nearby_forget_body))
                            TextButton({ start(null) }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
                        } else {
                            Text(stringResource(Res.string.nearby_login_scope, current.entries.size))
                            Text(stringResource(Res.string.nearby_manual_both_hint), style = MaterialTheme.typography.bodySmall)
                            if (sending) {
                                Button({ start(NearbyMode.SEND) }, Modifier.fillMaxWidth()) {
                                    Text(stringResource(Res.string.sync_now) + " · " + current.entries.size)
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton({ sending = true }, Modifier.weight(1f), enabled = current.entries.isNotEmpty()) {
                                        Text(stringResource(Res.string.export_data_button))
                                    }
                                    Button({ start(NearbyMode.RECEIVE) }, Modifier.weight(1f)) { Text(stringResource(Res.string.import_data_button)) }
                                }
                                TextButton({ forget = true }) { Text(stringResource(Res.string.nearby_cancel_pairing)) }
                            }
                        }
                    }
                }
                if (code.isEmpty()) status?.let { Text(stringResource(it), color = if (it == Res.string.nearby_status_failed)
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                counts?.let { (added, skipped) ->
                    Text(stringResource(Res.string.import_data_success_normal, added) + " · " + stringResource(Res.string.migration_skipped) + " $skipped")
                }
            }
        }, confirmButton = {
            TextButton({ if (sending || forget) { sending = false; forget = false } else close() }) {
                Text(stringResource(when {
                    job != null -> Res.string.nearby_cancel_sync
                    sending || forget -> Res.string.cancel
                    else -> Res.string.close
                }))
            }
        })
}
