package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.components.FormChoiceRow
import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.DesktopConnectedAction
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.LocalDesktopToolOwner
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class CenterTab(val label: StringResource) {
    ISSUES(Res.string.px_issues), MODELS(Res.string.px_models), VAULT(Res.string.px_vault)
}
private enum class Form(val label: StringResource) {
    ADD(Res.string.px_new), GRANT(Res.string.px_newgrant), BIND(Res.string.px_bind),
    READ(Res.string.px_load), START(Res.string.px_start), REVOKE(Res.string.px_revoke)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal actual fun DesktopGatewaySettings() {
    val manager = LocalProxyManager.current
    val binary = remember(manager) { manager?.binary ?: DesktopCredentialGateway.executable() }
    if (binary == null) { SettingsStatusCard(stringResource(Res.string.cli_center_title),stringResource(Res.string.gateway_unavailable),false); return }
    val bridge = LocalLoginBridge.current
    if (bridge != null) AgentWorkflows(bridge, binary) else ClientAccessDashboard()
    DesktopCliSetup(binary)
    var legacy by remember { mutableStateOf(bridge?.grant?.manage == true) }
    TextButton({ legacy=!legacy }) { Text(stringResource(Res.string.ca_legacy)) }
    if(!legacy) return
    var tab by remember { mutableStateOf(if (bridge?.grant?.manage == true) CenterTab.VAULT else CenterTab.ISSUES) }
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tabs = CenterTab.entries
        if (fontScale > 1.3f || maxWidth < 420.dp) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEach { t ->
                    ToggleButton(
                        checked = tab == t,
                        onCheckedChange = { if (it) tab = t },
                        colors = ToggleButtonDefaults.colors(
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                            checkedContainerColor = colors.secondaryContainer,
                            checkedContentColor = colors.onSecondaryContainer,
                        ),
                    ) { Text(stringResource(t.label), maxLines = 1, softWrap = false) }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                tabs.forEachIndexed { index, t ->
                    ToggleButton(
                        checked = tab == t,
                        onCheckedChange = { if (it) tab = t },
                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            tabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = ToggleButtonDefaults.colors(
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                            checkedContainerColor = colors.secondaryContainer,
                            checkedContentColor = colors.onSecondaryContainer,
                        ),
                    ) { Text(stringResource(t.label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
    Text(stringResource(Res.string.access_session_help), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    when (tab) {
        CenterTab.VAULT -> SettingsSectionCard(stringResource(Res.string.px_read_title),stringResource(Res.string.desktop_source_help)) {
            DesktopSourceSettings(binary, management = true)
        }
        else -> if (manager != null) key(tab, manager) {
            ProxyDashboard(manager,if (tab == CenterTab.MODELS) ProxyStore.MODELS else ProxyStore.ISSUES)
        } else Text(stringResource(Res.string.gateway_unavailable))
    }

}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProxyDashboard(manager: DesktopProxyManager, store: ProxyStore, choose: (suspend (String?) -> File?)? = null) {
    val ticket = remember(manager) { manager.ticket() }
    val model = store == ProxyStore.MODELS
    val owner = LocalDesktopToolOwner.current
    val picker = remember(owner) { owner?.let { DesktopExchangeFileGateway(it) } }
    val pick: (suspend (String?) -> File?)? = choose ?: picker?.let { dialog ->
        { filename -> dialog.chooseFile(filename != null, filename, if (filename == null)
            listOf(ExchangeFileType("MDBX", listOf("mdbx"), emptyList()))
            else listOf(ExchangeFileType("JSON", listOf("json"), emptyList()))) }
    }
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    var status by remember { mutableStateOf<ProxyStatus?>(null) }
    var busy by remember { mutableStateOf(false) }
    var otherRunning by remember { mutableStateOf(manager.anyRunning()) }
    var message by remember { mutableStateOf<StringResource?>(null) }
    var error by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<Form?>(null) }
    var selected by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<File?>(null) }
    var keys by remember { mutableStateOf<List<ProxyEntry>>(emptyList()) }
    // Keep the password only between the two steps of the same foreground dialog.
    var selectionPassword by remember { mutableStateOf<CharArray?>(null) }
    fun clearSelection() { selectionPassword?.fill('\u0000'); selectionPassword = null; keys = emptyList(); file = null }
    DisposableEffect(Unit) { onDispose { clearSelection() } }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    suspend fun refresh() {
        try { status = manager.status(ticket,store); otherRunning = manager.anyRunning() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { status = null; error = true; message = Res.string.px_failed }
    }
    fun runAction(done: StringResource? = Res.string.px_done, action: suspend () -> Unit) {
        if (busy) return
        busy = true; error = false; message = null
        scope.launch {
            try { action(); if (done != null) message = done }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true; message = Res.string.px_failed }
            finally { busy = false }
            refresh()
        }
    }
    LaunchedEffect(manager, store) {
        refresh()
        var owned = manager.running(store)
        while (true) {
            delay(1000); now = System.currentTimeMillis() / 1000
            val live = manager.running(store)
            otherRunning = manager.anyRunning()
            if (owned != live && !busy) { refresh(); owned = live }
        }
    }
    val ready = status != null && !busy
    val running = status?.running == true
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().desktopHeroContainer(DesktopExpressive.pane),
        shape = DesktopExpressive.pane,
        color = Color.Transparent,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                MonicaMorphingMedallion(
                    icon = MonicaIcons.Field.security, active = running,
                    idlePolygon = MaterialShapes.Cookie9Sided, activePolygon = MaterialShapes.Clover4Leaf,
                    containerColor = if (running) colors.primary else colors.secondaryContainer,
                    contentColor = if (running) colors.onPrimary else colors.onSecondaryContainer,
                    size = 48.dp, iconSize = 22.dp, rotationDegrees = 0f,
                )
                val label = stringResource(when {
                    status == null && error -> Res.string.px_unknown
                    status == null -> Res.string.px_checking
                    running -> Res.string.px_on
                    else -> Res.string.px_off
                })
                Text(
                    listOfNotNull(label, manager.servingGrant(store)).joinToString(" · "),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(stringResource(if (model) Res.string.px_scope_model else Res.string.px_scope_issue), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (running && manager.running(store)) Button({ runAction { manager.stop(ticket, store) } }, enabled = ready, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.px_stop)) }
                if (!running && !model) Button({ form = Form.ADD }, enabled = ready, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.px_new)) }
                if (!running && model) Button({
                    if (status?.initialized == true) { file = null; form = Form.READ }
                    else runAction(null) {
                        file = pick?.invoke(null)
                        if (file != null) form = Form.READ
                    }
                }, enabled = ready && (status?.initialized == true || pick != null), shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(if (status?.initialized == true) Res.string.px_load else Res.string.px_import))
                }
                if (model && !running && status?.initialized == true && status?.connections?.isEmpty() == true && status?.grants?.isEmpty() == true) {
                    TextButton({ runAction(null) { file = pick?.invoke(null); if (file != null) form = Form.READ } }, enabled = ready && pick != null) {
                        Text(stringResource(Res.string.px_change_file))
                    }
                }
                TextButton({ runAction(null) {} }, enabled = !busy) { Text(stringResource(Res.string.refresh)) }
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    message?.let { Text(stringResource(it), color = if (error) colors.error else colors.primary, style = MaterialTheme.typography.bodySmall) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.px_clients), modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (status?.connections?.isNotEmpty() == true && !running) {
            FilledTonalButton({ form = Form.GRANT }, enabled = ready, shapes = ButtonDefaults.shapes(),
                modifier = Modifier.widthIn(max = 216.dp)) {
                Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.px_newgrant))
            }
        }
    }
    if (status?.grants?.isEmpty() == true) Text(stringResource(Res.string.px_empty), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    status?.grants?.forEach { grant ->
        val active = !grant.spent && now < grant.expires
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DesktopExpressive.pane,
            color = colors.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(grant.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val end = Instant.ofEpochSecond(grant.expires).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    Surface(
                        shape = CircleShape,
                        color = if (active) colors.secondaryContainer else colors.surfaceContainerHigh,
                        contentColor = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    ) {
                        Text(
                            if (active) stringResource(Res.string.px_until, end) else stringResource(Res.string.px_inactive),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(if (model) grant.connection else grant.connection + " · " + grant.scope, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                if (grant.limit > 0) Text(stringResource(Res.string.px_calls, grant.used, grant.limit), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    if (!running) FilledTonalButton({ selected = grant.name; form = Form.START }, enabled = ready && active && !otherRunning, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.px_start)) }
                    TextButton({
                        if (model) runAction(null) {
                            val dest = pick?.invoke(grant.name + ".json")
                            if (dest != null) { manager.export(ticket, grant.name, dest); message = Res.string.px_saved }
                        } else runAction(Res.string.px_copied) { clip.setText(AnnotatedString(manager.preview(ticket, grant.name))) }
                    }, enabled = ready && active && (!model || pick != null)) { Text(stringResource(if (model) Res.string.px_save else Res.string.px_copy)) }
                    DesktopConnectedAction(
                        ActionStripItem(MonicaIcons.Action.linkOff, stringResource(Res.string.px_revoke),
                            { selected = grant.name; form = Form.REVOKE }, enabled = ready, tint = colors.error),
                        first = true, last = true, compact = true,
                    )
                }
                if (model) Text(stringResource(Res.string.px_file_note), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
    if (otherRunning && !running) Text(stringResource(Res.string.px_stop_first))
    form?.let { mode ->
        key(mode) { ProxyForm(mode,model,status ?: ProxyStatus(),selected,file,keys,{ clearSelection(); form=null },{ values ->
            form=null
            runAction(if(mode == Form.READ) null else Res.string.px_done) {
                when(mode) {
                    Form.ADD -> manager.addIssues(ticket,values.name,values.provider,values.repo,values.password,values.token)
                    Form.GRANT -> manager.issue(ticket,store,values.name,values.connection,values.repo,values.password)
                    Form.READ -> {
                        keys = manager.modelEntries(ticket,file,values.password); file = null
                        if(keys.isNotEmpty()) { selectionPassword = values.password.toCharArray(); form=Form.BIND } else message=Res.string.px_no_entries
                    }
                    Form.BIND -> {
                        try {
                            val credential = checkNotNull(selectionPassword).concatToString()
                            manager.bind(ticket,values.name,keys.first { it.id == values.entry },values.protocol,credential)
                            manager.issue(ticket,store,values.name,values.name,"",credential)
                        } finally { clearSelection() }
                    }
                    Form.START -> manager.start(ticket,store,selected,values.password)
                    Form.REVOKE -> manager.revoke(ticket,store,selected)
                }
            }
        }) }
    }
}

// A transient form result: never log it or save it across recomposition of the dialog.
private class FormInput(val name:String,val provider:String,val repo:String,val password:String,val token:String,
    val connection:String,val entry:String,val protocol:String)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProxyForm(mode:Form, model:Boolean, status:ProxyStatus, selected:String, file:File?, keys:List<ProxyEntry>,
    dismiss:()->Unit, submit:(FormInput)->Unit) {
    var name by remember { mutableStateOf("") }; var repo by remember { mutableStateOf("") }
    var pwd by remember { mutableStateOf("") }; var confirm by remember { mutableStateOf("") }; var token by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf("github") }; var protocol by remember { mutableStateOf("openai") }
    var connection by remember { mutableStateOf(status.connections.singleOrNull().orEmpty()) }
    var entry by remember { mutableStateOf(keys.singleOrNull()?.id.orEmpty()) }
    val named = mode in setOf(Form.ADD,Form.BIND,Form.GRANT)
    val newVault = mode==Form.ADD && !status.initialized
    val ready = (!named || DesktopCredentialGateway.grantName.matches(name)) &&
        (mode==Form.REVOKE || mode==Form.BIND || pwd.isNotBlank()) && (!newVault || (pwd.length>=8 && confirm==pwd)) &&
        (mode!=Form.ADD || token.isNotBlank() && DesktopProxyManager.validRepo(repo,provider)) &&
        (mode!=Form.GRANT || connection.isNotBlank() && (model || DesktopProxyManager.validRepo(repo,"gitlab"))) &&
        (mode!=Form.BIND || entry.isNotBlank())
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = dismiss,
        shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerLow,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val revoke = mode == Form.REVOKE
                Surface(Modifier.size(46.dp), shape = MaterialShapes.Cookie7Sided.toShape(),
                    color = if (revoke) colors.errorContainer else colors.primaryContainer) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (revoke) MonicaIcons.Action.linkOff else MonicaIcons.Field.security, null)
                    }
                }
                Text(stringResource(mode.label), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
        Column(Modifier.fillMaxWidth().heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(mode==Form.REVOKE || mode==Form.START) Text(selected,style=MaterialTheme.typography.titleMedium)
            Text(stringResource(when(mode) {
                Form.REVOKE -> Res.string.px_revoke_note
                Form.START -> if(model) Res.string.px_start_model else Res.string.px_start_issue
                Form.READ -> Res.string.px_import_detail
                Form.BIND -> Res.string.px_model_limits
                else -> if(model) Res.string.px_model_limits else Res.string.px_issue_limits
            }))
            if(mode==Form.READ && file!=null) Text(file.name)
            if (mode == Form.BIND) {
                ConnectedFieldGroup({
                    FormChoiceRow(stringResource(Res.string.px_choose), keys.map { it.id to it.title }, entry) { entry = it }
                }, {
                    FormChoiceRow(stringResource(Res.string.px_protocol), listOf("openai" to "OpenAI", "anthropic" to "Anthropic"), protocol) { protocol = it }
                })
            }
            if (mode == Form.GRANT) {
                FormChoiceRow(stringResource(Res.string.px_conn), status.connections.map { it to it }, connection) { connection = it }
            }
            if(named) ProxyText(Res.string.px_name,name,"name"){ name=it.take(64) }
            if (mode == Form.ADD) {
                FormChoiceRow(stringResource(Res.string.px_provider), listOf("github" to "GitHub", "gitlab" to "GitLab"), provider) { provider = it }
            }
            if(mode==Form.ADD || mode==Form.GRANT && !model) ProxyText(Res.string.px_repo,repo,"repo"){repo=it.take(256)}
            if(mode==Form.ADD) ProxyText(Res.string.px_token,token,"token",true){token=it.take(4096)}
            if(newVault) Text(stringResource(Res.string.px_new_pwd_info))
            if(mode!=Form.REVOKE && mode!=Form.BIND) ProxyText(if (mode==Form.READ) Res.string.px_mdbx_pwd else Res.string.px_pwd,pwd,"pwd",true){pwd=it.take(1024)}
            if(newVault) ProxyText(Res.string.px_confirm_pwd,confirm,"confirm",true){confirm=it.take(1024)}
        }
    },confirmButton={ Button({
        submit(FormInput(name,provider,repo,pwd,token,connection,entry,protocol));pwd="";token="";confirm=""
    },enabled=ready,shapes=ButtonDefaults.shapes(),colors=if(mode==Form.REVOKE) ButtonDefaults.buttonColors(containerColor=colors.error,contentColor=colors.onError) else ButtonDefaults.buttonColors(),modifier=Modifier.testTag("proxy-submit")) { Text(stringResource(if(mode==Form.ADD || mode==Form.GRANT) Res.string.px_apply else mode.label)) } },
        dismissButton={ TextButton(dismiss) {Text(stringResource(Res.string.providers_cancel))} })
}

@Composable
private fun ProxyText(label:StringResource,value:String,tag:String,secret:Boolean=false,change:(String)->Unit) {
    ExpressiveFormField(value,change,Modifier.fillMaxWidth().testTag("proxy-"+tag),singleLine=true,shape=RoundedCornerShape(16.dp),label={Text(stringResource(label))},
        visualTransformation=if(secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
}
