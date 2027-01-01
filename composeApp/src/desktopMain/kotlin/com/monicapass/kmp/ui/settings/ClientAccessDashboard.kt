package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import java.io.File

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ClientAccessDashboard() {
    val manager=LocalClientAccess.current ?: return
    val clipboard = LocalSensitiveClipboard.current
    var adding by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    SettingsSectionCard(stringResource(Res.string.ca_title),stringResource(Res.string.ca_help)) {
        Button({ adding=true;failed=false }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.ca_add)) }
        if(failed) Text(stringResource(Res.string.ca_failed),color=colors.error,style=MaterialTheme.typography.bodySmall)
        if(manager.sessions.isEmpty()) Text(stringResource(Res.string.ca_empty),color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
        manager.sessions.forEach { session ->
            val active = !session.stopped
            var format by remember(session) { mutableStateOf(McpClientFormat.JSON) }
            var copied by remember(session, format) { mutableStateOf(false) }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.surfaceContainer,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(session.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Surface(
                            shape = CircleShape,
                            color = if (active) colors.primaryContainer else colors.surfaceContainerHighest,
                            contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        ) {
                            Text(
                                stringResource(if(session.stopped) Res.string.ca_stopped else Res.string.ca_active),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceContainerHigh,
                    ) {
                        Text(
                            listOf(session.source,session.entry,session.field).joinToString(" / "),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    if (active && !session.models) McpClientPicker(format) { format = it }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(active) {
                            FilledTonalButton({ session.stop() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.px_stop)) }
                            TextButton({
                                val selectedFormat = format
                                scope.launch {
                                try {
                                    val config=withContext(Dispatchers.IO) {
                                        val ready=checkNotNull(session.ready)
                                        val client=File(ready.getValue("client").jsonPrimitive.content)
                                        require(client.parentFile==session.directory);DesktopCliInstallation.safe(client)
                                        if(session.models) {
                                            val data=Json.parseToJsonElement(client.readText()).jsonObject
                                            buildJsonObject {
                                                put("base_url","http://127.0.0.1:"+ready.getValue("port").jsonPrimitive.int+if(session.protocol=="openai") "/v1" else "")
                                                put("api_key","monica-"+data.getValue("capability").jsonPrimitive.content)
                                            }.toString()
                                        } else selectedFormat.render(session.name,
                                            File(manager.binary.parentFile,if(com.sun.jna.Platform.isWindows()) "monica-pass.exe" else "monica-pass"),
                                            listOf("mcp","--client",client.absolutePath))
                                    }
                                    if (format == selectedFormat) {
                                        copied = clipboard.copySensitiveIfCurrent(config) {
                                            !session.stopped && session.grant.live() && format == selectedFormat
                                        }
                                        if (!copied) failed = true
                                    }
                                } catch(e:CancellationException) { throw e } catch(_:Exception) { failed=true }
                            } }) {
                                Text(stringResource(when {
                                    copied -> Res.string.copied_to_clipboard
                                    session.models -> Res.string.copy
                                    else -> Res.string.px_copy
                                }))
                            }
                        }
                    }
                    session.approvals.forEach { request ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.tertiaryContainer.copy(alpha = 0.7f),
                            contentColor = colors.onTertiaryContainer,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(Res.string.ca_approval),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
                                Text(
                                    request.getValue("tool").jsonPrimitive.content+" · "+request.getValue("repository").jsonPrimitive.content,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(request.getValue("preview").jsonPrimitive.content, style = MaterialTheme.typography.bodySmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button({ session.decide(request.getValue("id").jsonPrimitive.long,true) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.ca_allow_once)) }
                                    TextButton({ session.decide(request.getValue("id").jsonPrimitive.long,false) }) { Text(stringResource(Res.string.ca_deny)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if(adding) ClientAccessForm(manager,{ adding=false },{ adding=false })
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ClientAccessForm(manager: DesktopClientAccess, dismiss: () -> Unit, done: () -> Unit, initialService: String = "openai") {
    val sources=remember(manager) { manager.sources() }
    var source by remember { mutableStateOf<ClientCredentialSource?>(null) }
    var entries by remember { mutableStateOf<List<ClientCredentialEntry>>(emptyList()) }
    var entry by remember { mutableStateOf<ClientCredentialEntry?>(null) }
    var fields by remember { mutableStateOf<List<ClientCredentialField>>(emptyList()) }
    var field by remember { mutableStateOf<ClientCredentialField?>(null) }
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(initialService) }
    var endpoint by remember { mutableStateOf(serviceEndpoint(initialService)) }
    var repo by remember { mutableStateOf("") }
    var write by remember { mutableStateOf(false) }
    var serviceApi by remember { mutableStateOf(false) }
    var minutes by remember { mutableStateOf("60") }
    var rpm by remember { mutableStateOf("60") }
    var calls by remember { mutableStateOf("100") }
    var approval by remember { mutableStateOf("write") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val model=kind in setOf("openai","anthropic")
    fun action(block:suspend ()->Unit) {
        busy=true;failed=false
        scope.launch { try { block() } catch(e:CancellationException) { throw e } catch(_:Exception) { failed=true } finally { busy=false } }
    }
    val valid=source?.current()==true && entry!=null && field!=null && DesktopCredentialGateway.grantName.matches(name) &&
        minutes.toIntOrNull() in 1..1440 && rpm.toIntOrNull() in 1..600 && calls.toIntOrNull() in 0..100000 &&
        endpoint.startsWith("https://") && (model || serviceApi || DesktopProxyManager.validRepo(repo,kind))
    val fieldShape = RoundedCornerShape(16.dp)
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        shape = DesktopExpressive.dialog,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.ca_add)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.ca_selection_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ClientChoice(stringResource(Res.string.ca_source), source?.id, sources.map { it.id to it.name }, !busy) { id ->
                    val selected = sources.single { it.id == id }; source = selected; entry = null; field = null; fields = emptyList()
                    action { entries = selected.entries() }
                }
                ClientChoice(stringResource(Res.string.ca_entry), entry?.id, entries.map { it.id to it.title }, !busy) { id ->
                    entry = entries.single { it.id == id }; field = null
                    action { fields = checkNotNull(source).fields(id) }
                }
                ClientChoice(stringResource(Res.string.ca_field), field?.id, fields.map { it.id to it.label }, !busy) { id -> field = fields.single { it.id == id } }
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.ca_name)) }, enabled = !busy, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                ClientChoice(stringResource(Res.string.ca_service), kind, listOf("openai" to "OpenAI", "anthropic" to "Anthropic", "github" to "GitHub", "gitlab" to "GitLab"), !busy) {
                    kind = it; write = false; serviceApi = false
                    endpoint = serviceEndpoint(it)
                    approval = if (it in setOf("openai", "anthropic")) "off" else "write"
                }
                OutlinedTextField(endpoint, { endpoint = it }, label = { Text(stringResource(Res.string.ca_endpoint)) }, enabled = !busy, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                if (!model) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(serviceApi, { serviceApi = it }, enabled = !busy)
                        Text(stringResource(Res.string.ca_service_api), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!serviceApi) OutlinedTextField(repo, { repo = it }, label = { Text(stringResource(Res.string.ca_repository)) }, enabled = !busy, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(write, { write = it }, enabled = !busy)
                        Text(stringResource(Res.string.ca_write), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OutlinedTextField(minutes, { minutes = it }, label = { Text(stringResource(Res.string.ca_minutes)) }, enabled = !busy, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(rpm, { rpm = it }, label = { Text("RPM") }, enabled = !busy, singleLine = true, shape = fieldShape, modifier = Modifier.weight(1f))
                    OutlinedTextField(calls, { calls = it }, label = { Text(stringResource(Res.string.ca_calls)) }, enabled = !busy, singleLine = true, shape = fieldShape, modifier = Modifier.weight(1f))
                }
                ClientChoice(stringResource(Res.string.ca_approval), approval, listOf("off" to stringResource(Res.string.ca_no_approval), "write" to stringResource(Res.string.ca_write_approval), "all" to stringResource(Res.string.ca_all_approval)), !busy) { approval = it }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(stringResource(Res.string.ca_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    action {
                        manager.authorize(
                            checkNotNull(source),
                            checkNotNull(entry),
                            checkNotNull(field),
                            ClientAccessRequest(
                                name,
                                if (model) "api-key" else kind,
                                endpoint,
                                if (kind == "anthropic") kind else "openai",
                                if (model || serviceApi) listOf("*") else listOf(repo),
                                if (model) listOf("model_list", "model_invoke") else if (serviceApi) listOf("api_read") + (if (write) listOf("api_write") else emptyList()) else listOf("list_issues", "get_issue") + (if (write) listOf("create_issue") else emptyList()),
                                minutes.toInt(),
                                rpm.toInt(),
                                calls.toInt(),
                                approval,
                            ),
                        )
                        done()
                    }
                },
                enabled = valid && !busy,
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.ca_authorize)) }
        },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) } },
    )
}

private fun serviceEndpoint(kind: String) = when (kind) {
    "openai" -> "https://api.openai.com/v1/"
    "anthropic" -> "https://api.anthropic.com/"
    "github" -> "https://api.github.com/"
    "gitlab" -> "https://gitlab.com/api/v4/"
    else -> error("Unknown service")
}

@Composable
internal fun ClientChoice(label: String, selected: String?, options: List<Pair<String, String>>, enabled: Boolean, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, enabled = enabled && options.isNotEmpty(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Text(label + ": " + (options.firstOrNull { it.first == selected }?.second ?: "—"))
        }
        MonicaDropdownMenu(open, { open = false }, style = MonicaMenuStyle.CHOICE) {
            options.forEach { (id, title) ->
                MonicaDropdownMenuItem(text = { Text(title) }, selected = id == selected, onClick = { open = false; onSelect(id) })
            }
        }
    }
}
