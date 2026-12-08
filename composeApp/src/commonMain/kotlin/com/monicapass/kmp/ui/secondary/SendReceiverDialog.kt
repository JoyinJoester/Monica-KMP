package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.send.receiver.*
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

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
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.pc_send_receive)) },
        text = { Column(Modifier.widthIn(min = 320.dp, max = 600.dp).heightIn(max = 600.dp)
            .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (handle == null) {
                OutlinedTextField(link, { link = it; review = null; reviewed = false; failure = false },
                    label = { Text(stringResource(Res.string.pc_send_link)) }, modifier = Modifier.fillMaxWidth().testTag("send-receiver-link"))
                if (review == null) TextButton(onClick = {
                    try { current(); review = state.sendReceiverFactory.inspect(link.trim()).also { api=it.api; identity=it.identity }; failure=false }
                    catch (_: Exception) { failure=true }
                }, enabled = link.isNotBlank()) { Text(stringResource(Res.string.pc_send_inspect)) }
                review?.let { target ->
                    Text(target.web)
                    OutlinedTextField(api, { api=it; reviewed=false }, enabled=target.custom, label={ Text(stringResource(Res.string.pc_send_api)) }, modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(identity, { identity=it; reviewed=false }, enabled=target.custom, label={ Text(stringResource(Res.string.pc_send_identity)) }, modifier=Modifier.fillMaxWidth())
                    if (target.custom) Row { Checkbox(reviewed, { reviewed=it }); Text(stringResource(Res.string.pc_send_target_review), Modifier.weight(1f)) }
                    Text(stringResource(Res.string.pc_send_counted))
                    Button(enabled=!target.custom || reviewed, modifier=Modifier.testTag("send-receiver-open"), onClick={ act {
                        val created = state.sendReceiverFactory.create(link.trim(), api, identity, reviewed, ::current)
                        handle=created; link=""; created.open()
                    } }) { Text(stringResource(Res.string.pc_send_open)) }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when (val value = received) {
                is BitwardenSendReceiverState.PasswordRequired,
                is BitwardenSendReceiverState.EmailCodeRequired,
                BitwardenSendReceiverState.EmailRequired -> {
                    val email = value === BitwardenSendReceiverState.EmailRequired
                    OutlinedTextField(credential, { credential=it }, label={ Text(stringResource(if(email) Res.string.pc_send_email else Res.string.pc_send_credential)) },
                        visualTransformation=if(email) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(), modifier=Modifier.fillMaxWidth())
                    Button(enabled=credential.isNotBlank(), onClick={ val input=credential; credential=""; act {
                        when(value) {
                            is BitwardenSendReceiverState.PasswordRequired -> handle?.password(input.toCharArray())
                            is BitwardenSendReceiverState.EmailCodeRequired -> handle?.emailCode(input.toCharArray())
                            else -> handle?.requestEmailCode(input)
                        }
                    } }) { Text(stringResource(Res.string.confirm)) }
                }
                is BitwardenSendReceiverState.TextReady -> {
                    value.title?.let { Text(it, style=MaterialTheme.typography.titleMedium) }
                    if (!value.hidden || reveal) Text(value.text, Modifier.testTag("send-receiver-text"))
                    else TextButton(onClick={ reveal=true }) { Text(stringResource(Res.string.pc_send_reveal)) }
                    TextButton(onClick={ act { clipboard.copySensitive(value.text) } }) { Text(stringResource(Res.string.copy)) }
                }
                is BitwardenSendReceiverState.FileReady -> {
                    Text(value.fileName)
                    TextButton(onClick={ act { handle?.saveFile() } }, modifier=Modifier.testTag("send-receiver-save")) { Text(stringResource(Res.string.save)) }
                }
                is BitwardenSendReceiverState.Failure -> {
                    Text(stringResource(Res.string.pc_send_receive_failed), color=MaterialTheme.colorScheme.error)
                    if(value.accessMayHaveBeenCounted) Text(stringResource(Res.string.pc_send_counted_unknown))
                }
                BitwardenSendReceiverState.Saved -> Text(stringResource(Res.string.pc_send_file_saved))
                else -> Unit
            }
            if(failure) Text(stringResource(Res.string.pc_send_receive_failed), color=MaterialTheme.colorScheme.error)
        } }, confirmButton={ TextButton(onClick={ handle?.close(); dismiss() }) { Text(stringResource(Res.string.close)) } })
}
