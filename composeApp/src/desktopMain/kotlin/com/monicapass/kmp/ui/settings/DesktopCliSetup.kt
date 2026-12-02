package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.ui.desktop.LocalDesktopToolOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopCliSetup(binary: File, installation: DesktopCliInstallation? = null) {
    val owner = LocalCommandOwner.current ?: return
    val manager = installation ?: remember(owner,binary,owner.revision) { DesktopCliInstallation(binary.parentFile,owner.directory,owner.permission()) }
    val window = LocalDesktopToolOwner.current
    val picker = remember(window) { window?.let { DesktopExchangeFileGateway(it) } }
    val scope = rememberCoroutineScope()
    var installations by remember { mutableStateOf<List<LegacyCli>?>(null) }
    var installed by remember { mutableStateOf<CliInstalled?>(null) }
    var preview by remember { mutableStateOf<LegacyPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var complete by remember { mutableStateOf(false) }
    var registrationFailed by remember { mutableStateOf(false) }
    var skipped by remember { mutableStateOf(false) }
    fun operation(action: suspend () -> Unit) {
        if(busy) return
        busy=true; failed=false
        scope.launch {
            try { action() } catch(e: CancellationException) { throw e }
            catch(_: Exception) { failed=true }
            finally { busy=false }
        }
    }
    LaunchedEffect(manager) {
        busy=true
        try { installations=manager.discover(); installed=manager.installed() }
        catch(e: CancellationException) { throw e }
        catch(_: Exception) { failed=true }
        finally { busy=false }
    }
    SettingsSectionCard(stringResource(Res.string.cs_title),stringResource(Res.string.cs_description)) {
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("cli-setup-progress"))
        if(failed) Text(stringResource(Res.string.cs_failed),color=MaterialTheme.colorScheme.error)
        installed?.let {
            Text(stringResource(Res.string.cs_installed),style=MaterialTheme.typography.titleSmall)
            SelectionContainer { Text(it.directory.absolutePath,style=MaterialTheme.typography.bodySmall) }
            Text(stringResource(Res.string.cs_terminal),style=MaterialTheme.typography.bodySmall)
            if (it.config.parentFile.name.startsWith("import-")) {
                if (registrationFailed) Text(stringResource(Res.string.cs_register_failed), color=MaterialTheme.colorScheme.error)
                TextButton({
                    operation {
                        val imported = manager.preview(LegacyCli(null,it.config,emptyMap()))
                        owner.registerImported(imported.databases)
                        registrationFailed = false
                        complete = true
                    }
                }, enabled=!busy) { Text(stringResource(Res.string.cs_register)) }
            }
        }
        if(complete) Text(stringResource(Res.string.cs_completed),color=MaterialTheme.colorScheme.primary)
        if(!skipped) {
            installations?.let { found ->
                Text(stringResource(if(found.isEmpty()) Res.string.cs_none else Res.string.cs_found))
                found.forEach { legacy ->
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        SelectionContainer { Text((legacy.directory ?: legacy.config)?.absolutePath.orEmpty(),style=MaterialTheme.typography.bodySmall) }
                        if(legacy.config!=null) TextButton({ operation { preview=manager.preview(legacy) } },enabled=!busy) { Text(stringResource(Res.string.cs_review)) }
                        else Text(stringResource(Res.string.cs_no_data),style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button({ operation { installed=manager.install(); complete=true } },enabled=!busy,modifier=Modifier.testTag("cli-install")) {
                Text(stringResource(if(installed==null) Res.string.cs_install else Res.string.cs_update))
            }
            OutlinedButton({ operation {
                val file=picker?.chooseFile(false,null,listOf(ExchangeFileType("CLI / JSON",listOf("exe","json"))))
                if(file!=null) { val selected=manager.selected(file); preview=manager.preview(selected) }
            } },enabled=!busy && picker!=null) { Text(stringResource(Res.string.cs_choose)) }
            TextButton({ skipped=!skipped },enabled=!busy) { Text(stringResource(if(skipped) Res.string.cs_show else Res.string.cs_skip)) }
            TextButton({ operation { installations=manager.discover(); installed=manager.installed(); skipped=false } },enabled=!busy) { Text(stringResource(Res.string.refresh)) }
        }
    }
    preview?.let { value ->
        key(value) { CliMigrationDialog(value,busy,failed,picker,{ if(!busy) preview=null },{ credentials,remove ->
            operation {
                val config=manager.migrate(value,credentials)
                val imported=manager.preview(LegacyCli(null,config,emptyMap()))
                installed=manager.install(config,value.source,remove)
                preview=null
                try {
                    owner.registerImported(imported.databases)
                    registrationFailed=false; complete=true
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { registrationFailed=true; complete=false }
                installations=manager.discover()
            }
        }) }
    }
}

@Composable
private fun CliMigrationDialog(preview: LegacyPreview,busy: Boolean,failed: Boolean,picker: DesktopExchangeFileGateway?,
    dismiss: () -> Unit, submit: (JsonObject,Boolean) -> Unit) {
    val passwords=remember { mutableStateMapOf<String,String>() }
    val keys=remember { mutableStateMapOf<String,File>() }
    var remove by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { passwords.clear(); keys.clear() } }
    AlertDialog(onDismissRequest=dismiss,title={ Text(stringResource(Res.string.cs_review)) },text={
        Column(Modifier.fillMaxWidth().heightIn(max=520.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.cs_migration_help))
            Text(stringResource(Res.string.cs_renew,preview.grants))
            if(preview.running) Text(stringResource(Res.string.cs_running),color=MaterialTheme.colorScheme.error)
            if(failed) Text(stringResource(Res.string.cs_failed),color=MaterialTheme.colorScheme.error)
            preview.databases.forEach { database ->
                Text(database.name,style=MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(database.path.absolutePath,style=MaterialTheme.typography.bodySmall) }
                OutlinedTextField(passwords[database.id].orEmpty(),{ passwords[database.id]=it },
                    label={ Text(stringResource(Res.string.cs_password)) },visualTransformation=PasswordVisualTransformation(),
                    enabled=!busy,singleLine=true,modifier=Modifier.fillMaxWidth().testTag("cli-migration-password-${database.id}"))
                Row {
                    TextButton({ scope.launch {
                        picker?.chooseFile(false,null,emptyList())?.let { keys[database.id]=it }
                    } },enabled=!busy && picker!=null) { Text(keys[database.id]?.name ?: stringResource(Res.string.cs_keyfile)) }
                    if(keys.containsKey(database.id)) TextButton({ keys.remove(database.id) },enabled=!busy) { Text(stringResource(Res.string.cs_clear_key)) }
                }
            }
            if(preview.source.directory!=null) {
                Row {
                    Checkbox(remove,{ remove=it },enabled=!busy)
                    Text(stringResource(Res.string.cs_remove),modifier=Modifier.weight(1f))
                }
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    },confirmButton={
        Button({
            val input=buildJsonObject { preview.databases.forEach { db -> putJsonObject(db.id) {
                put("password",passwords[db.id].orEmpty()); keys[db.id]?.let { put("key_file",it.absolutePath) }
            } } }
            submit(input,remove)
        },enabled=!busy && !preview.running && preview.databases.all { !passwords[it.id].isNullOrBlank() },modifier=Modifier.testTag("cli-migrate")) {
            Text(stringResource(Res.string.cs_migrate))
        }
    },dismissButton={ TextButton(dismiss,enabled=!busy) { Text(stringResource(Res.string.cancel)) } })
}
