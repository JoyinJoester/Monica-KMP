package com.monicapass.kmp.ui.password

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.nearby.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private class RtcPrompts : RtcInteraction {
    var code by mutableStateOf("")
    var digits by mutableStateOf("")
    var reply by mutableStateOf<CompletableDeferred<String>?>(null)
    var confirmation by mutableStateOf<CompletableDeferred<Boolean>?>(null)
    var queued by mutableStateOf(0)
    var counts by mutableStateOf<Pair<Int, Int>?>(null)
    override suspend fun display(code: String) { this.code = code }
    override suspend fun answer(): String {
        val result = CompletableDeferred<String>()
        reply = result
        return try { result.await() } finally { reply = null; code = "" }
    }
    override suspend fun verify(digits: String): Boolean {
        val result = CompletableDeferred<Boolean>()
        this.digits = digits
        confirmation = result
        return try { result.await() } finally { confirmation = null; this.digits = "" }
    }
    override suspend fun finished(added: Int, skipped: Int, pending: Int) {
        counts = added to skipped
        queued = pending
    }
}

@Composable
internal fun RtcDialog(state: VaultAppState, sync: NearbySync, generation: Long, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val navigation = remember { state.providers.navigationRevision }
    val database = state.providers.mdbx.nearbyDatabase()
    val initialDatabase = remember { database?.identity }
    fun current() = state.nearbyGeneration == generation && state.isUnlocked && state.steamForeground &&
        state.providers.navigationRevision == navigation && state.providers.mdbx.nearbyDatabase()?.identity == initialDatabase
    if (!current()) {
        LaunchedEffect(Unit) { close() }
        return
    }
    var devices by remember { mutableStateOf<List<NearbyPeer>?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    val peer = devices?.firstOrNull { it.pairId == selected }
    var source by remember(peer?.pairId) { mutableStateOf(peer?.database) }
    var expanded by remember(peer?.pairId) { mutableStateOf(peer?.fullVault ?: false) }
    var direction by remember { mutableStateOf(NearbyMode.BOTH) }
    var settings by remember { mutableStateOf(RtcSettings()) }
    var continuous by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var invalidCode by remember { mutableStateOf(false) }
    fun enter(value: String) {
        invalidCode = value.length > 32768 || value.any { it.code !in 33..126 }
        input = if (invalidCode) "" else value
    }
    var prompts by remember { mutableStateOf(RtcPrompts()) }
    var status by remember { mutableStateOf<StringResource?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var forget by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<NearbyReview?>(null) }
    val busy = job != null
    LaunchedEffect(generation) {
        devices = state.rtcDevices(generation)
        selected = devices?.firstOrNull()?.pairId
    }
    fun execute(action: suspend () -> Unit) {
        if (job != null || !current()) return
        status = null
        review = null
        forget = false
        prompts = RtcPrompts()
        job = scope.launch(start = CoroutineStart.LAZY) {
            try { action() }
            catch (_: TimeoutCancellationException) { status = Res.string.nearby_status_failed }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: RtcUnavailable) { status = Res.string.rtc_unavailable }
            catch (_: Exception) { status = Res.string.nearby_status_failed }
            finally {
                prompts.code = ""
                enter("")
                if (isActive && current()) {
                    val latest = state.rtcDevices(generation)
                    val newPeer = latest.firstOrNull { p -> devices.orEmpty().none { it.pairId == p.pairId } }
                    devices = latest
                    selected = newPeer?.pairId ?: latest.firstOrNull { it.pairId == selected }?.pairId
                }
                job = null
            }
        }
        job?.start()
    }
    fun connect(test: Boolean) {
        val options = RtcOptions(settings, if (test) "" else input, direction, source,
            expanded || source != null, continuous, test)
        input = ""
        execute {
            val target = if (test) null else peer?.let {
                it.selectDatabase(source).copy(fullVault = options.expanded).let { next ->
                    if (next == it) it else next.copy(checkpoint = null, wireVersions = emptyMap())
                }
            }
            if (!test && target != peer) {
                state.saveNearbyPeer(generation, peer, target)
                sync.revoke(checkNotNull(peer))
            }
            state.syncRtc(generation, sync, target, options, prompts, ::current)
            status = if (test) Res.string.rtc_ice else Res.string.nearby_status_completed
        }
    }
    val reply = prompts.reply
    val confirm = prompts.confirmation
    val pending = review
    val canInvite = peer == null || settings.mode == "manual"
    val kind = if (reply != null) "A" else if (peer == null) "P" else "T"
    val valid = !invalidCode && input.validRtcCode(kind)
    fun cancel() { job?.cancel(); close() }
    AlertDialog(onDismissRequest = ::cancel, shape = DesktopExpressive.dialog,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(MonicaIcons.Action.sync, null, Modifier.padding(10.dp).size(24.dp))
                }
                Text(stringResource(Res.string.rtc_title), style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    confirm != null -> {
                        Text(stringResource(Res.string.rtc_check))
                        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                            Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                                Text(prompts.digits.chunked(3).joinToString(" "), style = MaterialTheme.typography.displaySmall)
                            }
                        }
                    }
                    busy -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (prompts.code.isNotEmpty()) RtcCode(prompts.code)
                    }
                    pending != null -> NearbyDecisions(pending) { accepted -> execute { state.applyNearby(generation, pending, accepted) } }
                    forget -> {
                        Text(stringResource(Res.string.nearby_forget_body))
                        TextButton({ execute { state.saveNearbyPeer(generation, peer, null); sync.revoke(checkNotNull(peer)) } }) {
                            Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    devices == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> {
                        if (!devices.isNullOrEmpty()) {
                            for (device in devices.orEmpty()) {
                                FilterChip(peer == device, { selected = device.pairId; enter(""); status = null },
                                    label = { Text(device.name + " · " + device.remoteId.takeLast(6)) })
                            }
                            TextButton({ selected = null; enter(""); status = null }) { Text(stringResource(Res.string.nearby_add_device)) }
                        }
                        if (peer != null && peer.reviews.isNotEmpty()) {
                            FilledTonalButton({ execute {
                                val fresh = state.nearbySnapshot(generation, peer.pairId)
                                check(!fresh.unavailable && fresh.changes.isNotEmpty())
                                review = NearbyReview(checkNotNull(fresh.peer), 0, 0, fresh.changes)
                            } }) { Text(stringResource(Res.string.nearby_review) + " · " + peer.reviews.size) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((mode, label) in listOf("manual" to stringResource(Res.string.wifi_proxy_manual), "dav" to "WebDAV", "ws" to "WSS")) {
                                FilterChip(settings.mode == mode, {
                                    if (mode != settings.mode) {
                                        settings = settings.iceOnly().copy(mode = mode, poll = 5)
                                        enter("")
                                    }
                                }, label = { Text(label) }, shape = RoundedCornerShape(24.dp),
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary))
                            }
                        }
                        RtcNetwork(settings, { settings = it }, { connect(true) })
                        if (database != null || source != null) {
                            Text(stringResource(Res.string.v2_select_database), style = MaterialTheme.typography.labelLarge)
                            FilterChip(source == null, { source = null }, enabled = peer?.reviews.isNullOrEmpty(),
                                label = { Text(stringResource(Res.string.category_selection_menu_local_database)) })
                            if (database != null) FilterChip(source == database.identity, { source = database.identity },
                                enabled = peer?.reviews.isNullOrEmpty(), label = { Text(state.providers.mdbx.connection?.name.orEmpty()) })
                        }
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                if (source == null) {
                                    RtcSwitch(Res.string.nearby_expanded_scope, expanded, peer?.reviews.isNullOrEmpty()) { expanded = it }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                                }
                                RtcSwitch(Res.string.rtc_continuous, continuous) { continuous = it }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((mode, label) in listOf(NearbyMode.BOTH to Res.string.nearby_both,
                                NearbyMode.SEND to Res.string.rtc_send, NearbyMode.RECEIVE to Res.string.rtc_receive)) {
                                FilterChip(direction == mode, { direction = mode }, label = { Text(stringResource(label)) },
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer))
                            }
                        }
                        Text(stringResource(Res.string.rtc_scope), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (reply != null || !busy && !forget && pending == null && canInvite) {
                    OutlinedTextField(input, ::enter, Modifier.fillMaxWidth(), maxLines = 2,
                        visualTransformation = PasswordVisualTransformation(), isError = invalidCode || input.isNotEmpty() && !valid,
                        label = { Text(stringResource(if (reply == null) Res.string.nearby_paste_hint else Res.string.rtc_answer)) },
                        trailingIcon = { if (invalidCode) IconButton({ enter("") }) {
                            Icon(MonicaIcons.Action.clear, stringResource(Res.string.cancel))
                        } else if (state.qrScanAvailable) IconButton({ scope.launch {
                            try {
                                val code = state.scanRtcCode()
                                if (code != null && current() && reply === prompts.reply) enter(code)
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { status = Res.string.nearby_status_failed }
                        } }) { Icon(MonicaIcons.Action.scan, stringResource(Res.string.scan_qr_code)) } })
                }
                status?.let { Text(stringResource(it), color = if (it == Res.string.nearby_status_failed)
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                prompts.counts?.let { (added, skipped) -> Text(stringResource(Res.string.import_data_success_normal, added) +
                    " · " + stringResource(Res.string.migration_skipped) + " $skipped") }
                if (busy && prompts.queued > 0) Text(stringResource(Res.string.nearby_review) + " · " + prompts.queued)
                if (!busy && peer != null && peer.deferredVersions.isNotEmpty()) {
                    Text(stringResource(Res.string.migration_skipped) + " · " + peer.deferredVersions.size)
                }
                if (peer != null && !busy && pending == null && !forget) {
                    TextButton({ forget = true }) { Text(stringResource(Res.string.nearby_cancel_pairing)) }
                }
            }
        }, confirmButton = {
            when {
                confirm != null -> Button({ confirm.complete(true) }) { Text(stringResource(Res.string.rtc_match)) }
                reply != null -> Button({ reply.complete(input); input = "" }, enabled = valid) { Text(stringResource(Res.string.confirm)) }
                !busy && pending == null && !forget -> Button({ connect(false) }, enabled = devices != null &&
                    !invalidCode && (input.isEmpty() || valid) && (settings.mode == "manual" || settings.endpoint.isNotBlank()) &&
                    (settings.mode != "dav" || settings.poll in 3..60) && (source == null || source == database?.identity)) {
                    Text(stringResource(if (peer == null) Res.string.nearby_pair_title else Res.string.sync_now))
                }
            }
        }, dismissButton = {
            TextButton({ when { busy -> cancel(); forget -> forget = false; pending != null -> review = null; else -> close() } }) {
                Text(stringResource(if (busy) Res.string.cancel else Res.string.back))
            }
        })
}

@Composable
private fun RtcCode(code: String) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalSensitiveClipboard.current
    var copied by remember(code) { mutableStateOf(false) }
    DisposableEffect(code) { onDispose { if (copied) clipboard.clearOwned() } }
    val bitmap = remember(code) {
        runCatching {
            val bytes = renderQrCodePng(code, 800)
            try { decodeImageBitmap(bytes) } finally { bytes.fill(0) }
        }.getOrNull()
    }
    Text(stringResource(Res.string.nearby_share_hint), style = MaterialTheme.typography.bodySmall)
    bitmap?.let { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(it, null, Modifier.size(256.dp).background(Color.White).padding(8.dp))
    } }
    FilledTonalButton({ scope.launch { clipboard.copySensitive(code); copied = true } }, Modifier.fillMaxWidth()) {
        Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(Res.string.copy))
    }
}

@Composable
private fun RtcSwitch(label: StringResource, value: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(value, change, enabled = enabled)
    }
}

@Composable
private fun RtcNetwork(settings: RtcSettings, change: (RtcSettings) -> Unit, test: () -> Unit) {
    var advanced by remember { mutableStateOf(false) }
    if (settings.mode != "manual") {
        RtcField(stringResource(Res.string.webdav_server_url), settings.endpoint) { change(settings.copy(endpoint = it)) }
        if (settings.mode == "dav") {
            RtcField(stringResource(Res.string.username), settings.username) { change(settings.copy(username = it)) }
            var poll by remember { mutableStateOf(settings.poll.toString()) }
            RtcField(stringResource(Res.string.time_period_seconds) + " · 3–60", poll) {
                if (it.length <= 2 && it.all(Char::isDigit)) {
                    poll = it
                    change(settings.copy(poll = it.toIntOrNull() ?: -1))
                }
            }
        }
        RtcField(if (settings.mode == "ws") "Bearer" else stringResource(Res.string.password), settings.password, true) {
            change(settings.copy(password = it))
        }
    }
    TextButton({ advanced = !advanced }, contentPadding = PaddingValues(horizontal = 6.dp)) {
        Icon(MonicaIcons.Settings.tune, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("STUN / TURN")
        Icon(if (advanced) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
    }
    if (advanced) {
        RtcField("STUN", settings.stun) { change(settings.copy(stun = it)) }
        RtcField("TURN", settings.turn) { change(settings.copy(turn = it)) }
        RtcField("TURN · " + stringResource(Res.string.username), settings.turnUser) { change(settings.copy(turnUser = it)) }
        RtcField("TURN · " + stringResource(Res.string.password), settings.turnPassword, true) { change(settings.copy(turnPassword = it)) }
        RtcSwitch(Res.string.rtc_relay, settings.relayOnly) { change(settings.copy(relayOnly = it)) }
        OutlinedButton(test) { Text("ICE · " + stringResource(Res.string.webdav_test_connection)) }
    }
}

@Composable
private fun RtcField(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}
