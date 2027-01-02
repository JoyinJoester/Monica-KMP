package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.ChoiceMenu
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.connectedFieldShape
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    var optionsOpen by remember(peer?.pairId) { mutableStateOf(false) }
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
    val colors = MaterialTheme.colorScheme
    val setup = !busy && pending == null && !forget
    val largeText = LocalDensity.current.fontScale > 1.3f
    val scopeHint: @Composable () -> Unit = {
        if (setup && peer == null) {
            Text(stringResource(Res.string.rtc_scope), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
    }
    val invitation: @Composable () -> Unit = {
        ExpressiveFormField(input, ::enter, Modifier.fillMaxWidth().testTag("rtc-invitation"), maxLines = 2,
            leadingIcon = { Icon(MonicaIcons.Action.link, null, Modifier.size(20.dp)) },
            shape = connectedFieldShape(MaterialTheme.shapes.extraLarge),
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
    AlertDialog(onDismissRequest = ::cancel, shape = DesktopExpressive.dialog,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MonicaMorphingMedallion(
                    icon = if (confirm != null) MonicaIcons.Settings.shield else MonicaIcons.Action.sync,
                    active = busy,
                    idlePolygon = MaterialShapes.Cookie9Sided,
                    activePolygon = MaterialShapes.Circle,
                    containerColor = if (busy) colors.tertiaryContainer else colors.primaryContainer,
                    contentColor = if (busy) colors.onTertiaryContainer else colors.onPrimaryContainer,
                    size = 58.dp, iconSize = 28.dp, rotationDegrees = 0f, reduceAnimations = state.reduceAnimations,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(Res.string.rtc_title),
                        style = if (largeText) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold)
                    if (!largeText) scopeHint()
                }
            }
        },
        text = {
            val scroll = key(setup, pending != null, confirm != null) { rememberScrollState() }
            Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                        if (reply != null) invitation()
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
                        if (largeText) scopeHint()
                        val peers = devices.orEmpty()
                        if (peers.isNotEmpty()) {
                            ChoiceMenu(
                                labels = listOf(stringResource(Res.string.nearby_add_device)) + peers.map { it.name + " · " + it.remoteId.takeLast(6) },
                                selectedIndex = peers.indexOf(peer) + 1,
                            ) { index ->
                                selected = peers.getOrNull(index - 1)?.pairId
                                enter("")
                                status = null
                            }
                        }
                        if (peer != null && peer.reviews.isNotEmpty()) {
                            FilledTonalButton({ execute {
                                val fresh = state.nearbySnapshot(generation, peer.pairId)
                                check(!fresh.unavailable && fresh.changes.isNotEmpty())
                                review = NearbyReview(checkNotNull(fresh.peer), 0, 0, fresh.changes)
                            } }) { Text(stringResource(Res.string.nearby_review) + " · " + peer.reviews.size) }
                        }
                        val modes = listOf("manual", "dav", "ws")
                        RtcChoices(
                            labels = listOf(stringResource(Res.string.wifi_proxy_manual), "WebDAV", "WSS"),
                            selectedIndex = modes.indexOf(settings.mode),
                            prominent = true,
                        ) { index ->
                            val mode = modes[index]
                            if (mode != settings.mode) {
                                settings = settings.iceOnly().copy(mode = mode, poll = 5)
                                enter("")
                            }
                        }
                        val directions = listOf(NearbyMode.BOTH, NearbyMode.SEND, NearbyMode.RECEIVE)
                        val labels = listOf(stringResource(Res.string.nearby_both), stringResource(Res.string.rtc_send),
                            stringResource(Res.string.rtc_receive))
                        val summary = buildList {
                            add(labels[directions.indexOf(direction)])
                            add(when {
                                source != null -> state.providers.mdbx.connection?.name ?: stringResource(Res.string.v2_select_database)
                                expanded -> stringResource(Res.string.nearby_expanded_scope)
                                else -> stringResource(Res.string.providers_type_login)
                            })
                            if (continuous) add(stringResource(Res.string.rtc_continuous))
                            if (settings.relayOnly) add(stringResource(Res.string.rtc_relay))
                        }.joinToString(" · ")
                        if (settings.mode != "manual") RtcServer(settings) { settings = it }
                        Column(Modifier.monicaContentSizeMotion(state.reduceAnimations), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val optionsRow: @Composable () -> Unit = {
                                RtcOptionsRow(summary, optionsOpen) { optionsOpen = !optionsOpen }
                            }
                            if (canInvite) ConnectedFieldGroup(invitation, optionsRow) else optionsRow()
                            if (optionsOpen) {
                                RtcChoices(labels, directions.indexOf(direction)) { direction = directions[it] }
                                if (database != null || source != null) {
                                    Text(stringResource(Res.string.v2_select_database), style = MaterialTheme.typography.labelLarge)
                                    SyncDatabaseChoices(
                                        local = source == null,
                                        current = source != null && source == database?.identity,
                                        name = database?.let { state.providers.mdbx.connection?.name.orEmpty() },
                                        enabled = peer?.reviews.isNullOrEmpty(),
                                    ) { local -> source = if (local) null else database?.identity }
                                }
                                val keepSyncing: @Composable () -> Unit = {
                                    RtcSwitch(Res.string.rtc_continuous, continuous) { continuous = it }
                                }
                                if (source == null) {
                                    ConnectedFieldGroup({
                                        RtcSwitch(Res.string.nearby_expanded_scope, expanded, peer?.reviews.isNullOrEmpty()) { expanded = it }
                                    }, keepSyncing)
                                } else keepSyncing()
                                RtcNetwork(settings, { settings = it }, { connect(true) })
                            }
                        }
                    }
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
                setup -> Button({ connect(false) }, shapes = ButtonDefaults.shapes(), enabled = devices != null &&
                    !invalidCode && (input.isEmpty() || valid) && (settings.mode == "manual" || settings.endpoint.isNotBlank()) &&
                    (settings.mode != "dav" || settings.poll in 3..60) && (source == null || source == database?.identity)) {
                    val showCode = settings.mode == "manual" && input.isEmpty() && !invalidCode
                    if (showCode) {
                        Icon(Icons.Rounded.QrCode, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(when {
                        showCode -> Res.string.show_qr_code
                        peer == null -> Res.string.nearby_pair_title
                        else -> Res.string.sync_now
                    }))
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
        Image(it, null, Modifier.size(256.dp).background(Color.White, MaterialTheme.shapes.extraLarge).padding(12.dp))
    } }
    FilledTonalButton({ scope.launch { clipboard.copySensitive(code); copied = true } }, Modifier.fillMaxWidth()) {
        Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(Res.string.copy))
    }
}

@Composable
private fun RtcChoices(labels: List<String>, selectedIndex: Int, prominent: Boolean = false, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 280.dp * LocalDensity.current.fontScale) {
            ChoiceMenu(labels, selectedIndex, onSelect = onSelect)
        } else {
            ConnectedChoiceGroup(labels, selectedIndex, prominent = prominent, onSelect = onSelect)
        }
    }
}

@Composable
private fun RtcOptionsRow(summary: String, open: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("rtc-options"),
        shape = connectedFieldShape(MaterialTheme.shapes.extraLarge),
        color = if (open) colors.secondaryContainer else colors.surfaceContainerLowest,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(MonicaIcons.Settings.tune, null, Modifier.size(20.dp), tint = colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Res.string.advanced_options), style = MaterialTheme.typography.titleSmall)
                if (!open) Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(if (open) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
        }
    }
}

@Composable
private fun RtcSwitch(label: StringResource, value: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Surface(shape = connectedFieldShape(MaterialTheme.shapes.large), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.fillMaxWidth().toggleable(value = value, enabled = enabled, role = Role.Switch, onValueChange = change).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(value, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
private fun RtcServer(settings: RtcSettings, change: (RtcSettings) -> Unit) {
    val endpoint: @Composable () -> Unit = {
        RtcField(stringResource(Res.string.webdav_server_url), settings.endpoint) { change(settings.copy(endpoint = it)) }
    }
    val password: @Composable () -> Unit = {
        RtcField(if (settings.mode == "ws") "Bearer" else stringResource(Res.string.password), settings.password, true) {
            change(settings.copy(password = it))
        }
    }
    if (settings.mode == "dav") {
        ConnectedFieldGroup(endpoint, {
            RtcField(stringResource(Res.string.username), settings.username) { change(settings.copy(username = it)) }
        }, password, {
            var poll by remember { mutableStateOf(settings.poll.toString()) }
            RtcField(stringResource(Res.string.time_period_seconds) + " · 3–60", poll) {
                if (it.length <= 2 && it.all(Char::isDigit)) {
                    poll = it
                    change(settings.copy(poll = it.toIntOrNull() ?: -1))
                }
            }
        })
    } else {
        ConnectedFieldGroup(endpoint, password)
    }
}

@Composable
private fun RtcNetwork(settings: RtcSettings, change: (RtcSettings) -> Unit, test: () -> Unit) {
    var advanced by remember { mutableStateOf(false) }
    TextButton({ advanced = !advanced }, contentPadding = PaddingValues(horizontal = 6.dp)) {
        Text("STUN / TURN")
        Icon(if (advanced) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
    }
    if (advanced) {
        ConnectedFieldGroup({
            RtcField("STUN", settings.stun) { change(settings.copy(stun = it)) }
        }, {
            RtcField("TURN", settings.turn) { change(settings.copy(turn = it)) }
        }, {
            RtcField("TURN · " + stringResource(Res.string.username), settings.turnUser) { change(settings.copy(turnUser = it)) }
        }, {
            RtcField("TURN · " + stringResource(Res.string.password), settings.turnPassword, true) { change(settings.copy(turnPassword = it)) }
        })
        RtcSwitch(Res.string.rtc_relay, settings.relayOnly) { change(settings.copy(relayOnly = it)) }
        FilledTonalButton(test) { Text("ICE · " + stringResource(Res.string.webdav_test_connection)) }
    }
}

@Composable
private fun RtcField(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    ExpressiveFormField(value, change, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        shape = connectedFieldShape(MaterialTheme.shapes.large),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}
