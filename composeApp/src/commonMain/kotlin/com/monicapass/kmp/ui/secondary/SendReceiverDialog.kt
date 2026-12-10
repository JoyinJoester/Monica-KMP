package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.send.receiver.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun SendReceiverDialog(state: VaultAppState, initialLink: String = "", dismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalSensitiveClipboard.current
    var link by remember { mutableStateOf(initialLink) }
    var review by remember { mutableStateOf(initialLink.takeIf { it.isNotBlank() }?.let {
        runCatching { state.sendReceiverFactory.inspect(it) }.getOrNull()
    }) }
    var api by remember { mutableStateOf(review?.api.orEmpty()) }
    var identity by remember { mutableStateOf(review?.identity.orEmpty()) }
    var reviewed by remember { mutableStateOf(false) }
    var handle by remember { mutableStateOf<SendReceiverHandle?>(null) }
    var failure by remember { mutableStateOf(false) }
    var credential by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    val generation = remember { state.desktopSessionVersion }
    val colors = MaterialTheme.colorScheme
    val fieldShape = RoundedCornerShape(14.dp)
    fun current() {
        if (!state.isUnlocked || !state.sendForeground || state.desktopSessionVersion != generation)
            throw CancellationException("Receiver session revoked")
    }
    DisposableEffect(handle) { val active = handle; onDispose { active?.close() } }
    LaunchedEffect(state.sendForeground, state.isUnlocked) {
        if (!state.sendForeground || !state.isUnlocked) { handle?.close(); credential = ""; link = ""; dismiss() }
    }
    val received = handle?.state?.collectAsState()?.value
    val busy = received === BitwardenSendReceiverState.Working
    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { current(); failure = false; block(); current() }
            catch (cancelled: CancellationException) { handle?.close(); throw cancelled }
            catch (_: Exception) { failure = true }
        }
    }
    AlertDialog(
        onDismissRequest = { handle?.close(); dismiss() },
        modifier = Modifier.testTag("send-receiver-dialog"),
        shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerHigh,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Navigation.send, contentDescription = null, modifier = Modifier.size(19.dp))
                    }
                }
                Text(
                    stringResource(Res.string.pc_send_receive),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        text = {
            Column(
                Modifier.widthIn(min = 320.dp, max = 560.dp).heightIn(max = 600.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (handle == null) {
                    OutlinedTextField(
                        link,
                        { link = it; review = null; reviewed = false; failure = false },
                        label = { Text(stringResource(Res.string.pc_send_link)) },
                        shape = fieldShape,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("send-receiver-link"),
                    )
                    if (review == null) {
                        FilledTonalButton(
                            onClick = {
                                try {
                                    current()
                                    review = state.sendReceiverFactory.inspect(link.trim()).also { api = it.api; identity = it.identity }
                                    failure = false
                                } catch (_: Exception) { failure = true }
                            },
                            enabled = link.isNotBlank(),
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Icon(MonicaIcons.Action.search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.pc_send_inspect))
                        }
                    }
                    review?.let { target ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = DesktopExpressive.pane,
                            color = colors.surfaceContainerLow,
                            border = desktopCardBorder(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surfaceContainerLowest,
                                    border = desktopCardBorder(),
                                ) {
                                    Text(
                                        target.web,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.onSurface,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                                OutlinedTextField(api, { api = it; reviewed = false }, enabled = target.custom, singleLine = true, shape = fieldShape, label = { Text(stringResource(Res.string.pc_send_api)) }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(identity, { identity = it; reviewed = false }, enabled = target.custom, singleLine = true, shape = fieldShape, label = { Text(stringResource(Res.string.pc_send_identity)) }, modifier = Modifier.fillMaxWidth())
                                if (target.custom) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Checkbox(reviewed, { reviewed = it })
                                        Text(stringResource(Res.string.pc_send_target_review), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    }
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.secondaryContainer.copy(alpha = 0.55f),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(MonicaIcons.Settings.info, null, Modifier.padding(top = 2.dp).size(16.dp), tint = colors.onSecondaryContainer)
                                        Text(stringResource(Res.string.pc_send_counted), style = MaterialTheme.typography.bodySmall, color = colors.onSecondaryContainer, modifier = Modifier.weight(1f))
                                    }
                                }
                                Button(
                                    enabled = !target.custom || reviewed,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.fillMaxWidth().testTag("send-receiver-open"),
                                    onClick = {
                                        act {
                                            val created = state.sendReceiverFactory.create(link.trim(), api, identity, reviewed, ::current)
                                            handle = created; link = ""; created.open()
                                        }
                                    },
                                ) { Text(stringResource(Res.string.pc_send_open)) }
                            }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                when (val value = received) {
                    is BitwardenSendReceiverState.PasswordRequired,
                    is BitwardenSendReceiverState.EmailCodeRequired,
                    BitwardenSendReceiverState.EmailRequired -> {
                        val email = value === BitwardenSendReceiverState.EmailRequired
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = DesktopExpressive.pane,
                            color = colors.surfaceContainerLow,
                            border = desktopCardBorder(),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    credential,
                                    { credential = it },
                                    singleLine = true,
                                    shape = fieldShape,
                                    label = { Text(stringResource(if (email) Res.string.pc_send_email else Res.string.pc_send_credential)) },
                                    visualTransformation = if (email) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    enabled = credential.isNotBlank(),
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        val input = credential; credential = ""; act {
                                            when (value) {
                                                is BitwardenSendReceiverState.PasswordRequired -> handle?.password(input.toCharArray())
                                                is BitwardenSendReceiverState.EmailCodeRequired -> handle?.emailCode(input.toCharArray())
                                                else -> handle?.requestEmailCode(input)
                                            }
                                        }
                                    },
                                ) { Text(stringResource(Res.string.confirm)) }
                            }
                        }
                    }
                    is BitwardenSendReceiverState.TextReady -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = DesktopExpressive.pane,
                            color = colors.surfaceContainerLow,
                            border = desktopCardBorder(),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                value.title?.let {
                                    Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                }
                                if (!value.hidden || reveal) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        color = colors.surfaceContainerLowest,
                                        border = desktopCardBorder(),
                                    ) {
                                        Text(
                                            value.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.fillMaxWidth().padding(14.dp).testTag("send-receiver-text"),
                                        )
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = { reveal = true },
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Icon(MonicaIcons.Action.visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(Res.string.pc_send_reveal))
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { act { clipboard.copySensitive(value.text) } },
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Icon(MonicaIcons.Action.copy, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(Res.string.copy))
                                    }
                                }
                            }
                        }
                    }
                    is BitwardenSendReceiverState.FileReady -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = DesktopExpressive.pane,
                            color = colors.surfaceContainerLow,
                            border = desktopCardBorder(),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(MonicaIcons.Field.document, null, tint = colors.primary)
                                    Text(value.fileName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                }
                                Button(
                                    onClick = { act { handle?.saveFile() } },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.fillMaxWidth().testTag("send-receiver-save"),
                                ) {
                                    Icon(MonicaIcons.Action.save, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(Res.string.save))
                                }
                            }
                        }
                    }
                    is BitwardenSendReceiverState.Failure -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.errorContainer,
                            contentColor = colors.onErrorContainer,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(Res.string.pc_send_receive_failed), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                if (value.accessMayHaveBeenCounted) Text(stringResource(Res.string.pc_send_counted_unknown), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    BitwardenSendReceiverState.Saved -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                        ) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(MonicaIcons.Action.check, null, Modifier.size(18.dp))
                                Text(stringResource(Res.string.pc_send_file_saved), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    else -> Unit
                }
                if (failure) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    ) {
                        Text(stringResource(Res.string.pc_send_receive_failed), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { handle?.close(); dismiss() }) { Text(stringResource(Res.string.close)) } },
    )
}
