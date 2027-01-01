package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.components.MoreActionsButton
import com.monicapass.kmp.ui.components.ActionStripItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.LocalDesktopToolOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import java.io.File

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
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
    var importedRegistered by remember { mutableStateOf(false) }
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
    val colors = MaterialTheme.colorScheme
    val migrationAvailable = !skipped && installations.orEmpty().any { it.config != null }
    SettingsSectionCard(stringResource(Res.string.cs_title),stringResource(Res.string.cs_description)) {
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("cli-setup-progress"))
        if(failed) Text(stringResource(Res.string.cs_failed),color=colors.error,style=MaterialTheme.typography.bodySmall)
        installed?.let {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.secondaryContainer.copy(alpha = 0.55f),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(Res.string.cs_installed),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=colors.onSecondaryContainer)
                    Surface(shape = RoundedCornerShape(10.dp), color = colors.surface.copy(alpha = 0.72f)) {
                        SelectionContainer {
                            Text(
                                it.directory.absolutePath,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                    Text(stringResource(Res.string.cs_terminal),style=MaterialTheme.typography.bodySmall,color=colors.onSecondaryContainer.copy(alpha = 0.85f))
                    if (it.config.parentFile.name.startsWith("import-") && !importedRegistered) {
                        if (registrationFailed) Text(stringResource(Res.string.cs_register_failed), color=colors.error, style=MaterialTheme.typography.bodySmall)
                        FilledTonalButton({
                            operation {
                                val imported = manager.preview(LegacyCli(null,it.config,emptyMap()))
                                owner.registerImported(imported.databases)
                                importedRegistered = true
                                registrationFailed = false
                                complete = true
                            }
                        }, enabled=!busy, shapes = ButtonDefaults.shapes(), modifier=Modifier.testTag("cli-register-imported")) { Text(stringResource(Res.string.cs_register)) }
                    }
                }
            }
        }
        if(complete) Text(stringResource(Res.string.cs_completed),color=colors.primary,style=MaterialTheme.typography.bodySmall,fontWeight=FontWeight.Medium,modifier=Modifier.testTag("cli-setup-complete"))
        if(!skipped) {
            installations?.let { found ->
                if(found.isNotEmpty() || installed==null) Text(stringResource(if(found.isEmpty()) Res.string.cs_none else Res.string.cs_found), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                found.forEachIndexed { index, legacy ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceContainer,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            SelectionContainer {
                                Text(
                                    (legacy.directory ?: legacy.config)?.absolutePath.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            if(legacy.config!=null) Button({ operation { preview=manager.preview(legacy) } },enabled=!busy,
                                shapes=ButtonDefaults.shapes(),modifier=Modifier.testTag("cli-review-$index")) {
                                Text(stringResource(Res.string.cs_start_migration))
                            }
                            else Text(stringResource(Res.string.cs_no_data),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val install: () -> Unit = { operation { installed = manager.install(); complete = true } }
            Box(Modifier.weight(1f)) {
                if (migrationAvailable) {
                    FilledTonalButton(install, enabled = !busy, modifier = Modifier.testTag("cli-install")) {
                        Text(stringResource(if (installed == null) Res.string.cs_install_only else Res.string.cs_update))
                    }
                } else {
                    Button(install, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("cli-install")) {
                        Text(stringResource(if (installed == null) Res.string.cs_install else Res.string.cs_update))
                    }
                }
            }
            MoreActionsButton(buildList {
                add(ActionStripItem(MonicaIcons.Action.folder, stringResource(Res.string.cs_choose), {
                    operation {
                        val file = picker?.chooseFile(false, null, listOf(ExchangeFileType("CLI / JSON", listOf("exe", "json"))))
                        if (file != null) preview = manager.preview(manager.selected(file))
                    }
                }, enabled = !busy && picker != null))
                if (!installations.isNullOrEmpty()) {
                    add(ActionStripItem(if (skipped) MonicaIcons.Action.visibility else MonicaIcons.Action.visibilityOff,
                        stringResource(if (skipped) Res.string.cs_show else Res.string.cs_skip), { skipped = !skipped }, enabled = !busy))
                }
                add(ActionStripItem(MonicaIcons.Action.refresh, stringResource(Res.string.refresh), {
                    operation {
                        installations = manager.discover()
                        installed = manager.installed()
                        skipped = false
                    }
                }, enabled = !busy, modifier = Modifier.testTag("cli-refresh")))
            }, Modifier.testTag("cli-more"))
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
                    importedRegistered=true
                    registrationFailed=false; complete=true
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { importedRegistered=false; registrationFailed=true; complete=false }
                installations=manager.discover()
            }
        }) }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CliMigrationDialog(
    preview: LegacyPreview,
    busy: Boolean,
    failed: Boolean,
    picker: DesktopExchangeFileGateway?,
    dismiss: () -> Unit,
    submit: (JsonObject, Boolean) -> Unit,
) {
    val passwords = remember { mutableStateMapOf<String, String>() }
    val keys = remember { mutableStateMapOf<String, File>() }
    var remove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    DisposableEffect(Unit) { onDispose { passwords.clear(); keys.clear() } }
    AlertDialog(
        onDismissRequest = dismiss,
        shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.cs_review)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.cs_migration_help), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text(stringResource(Res.string.cs_renew, preview.grants), style = MaterialTheme.typography.bodyMedium)
                if (preview.running) Text(stringResource(Res.string.cs_running), color = colors.error, style = MaterialTheme.typography.bodySmall)
                if (failed) Text(stringResource(Res.string.cs_failed), color = colors.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("cli-migration-error"))
                preview.databases.forEach { database ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceContainerLow,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(database.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            SelectionContainer {
                                Text(
                                    database.path.absolutePath,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            OutlinedTextField(
                                passwords[database.id].orEmpty(),
                                { passwords[database.id] = it },
                                label = { Text(stringResource(Res.string.cs_password)) },
                                visualTransformation = PasswordVisualTransformation(),
                                enabled = !busy,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().testTag("cli-migration-password-${database.id}"),
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        scope.launch {
                                            picker?.chooseFile(false, null, emptyList())?.let { keys[database.id] = it }
                                        }
                                    },
                                    enabled = !busy && picker != null,
                                    shapes = ButtonDefaults.shapes(),
                                ) { Text(keys[database.id]?.name ?: stringResource(Res.string.cs_keyfile)) }
                                if (keys.containsKey(database.id)) {
                                    TextButton({ keys.remove(database.id) }, enabled = !busy) { Text(stringResource(Res.string.cs_clear_key)) }
                                }
                            }
                        }
                    }
                }
                if (preview.source.directory != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(remove, { remove = it }, enabled = !busy, modifier = Modifier.testTag("cli-migration-retire"))
                        Text(stringResource(Res.string.cs_remove), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val input = buildJsonObject {
                        preview.databases.forEach { db ->
                            putJsonObject(db.id) {
                                put("password", passwords[db.id].orEmpty())
                                keys[db.id]?.let { put("key_file", it.absolutePath) }
                            }
                        }
                    }
                    submit(input, remove)
                },
                enabled = !busy && !preview.running && preview.databases.all { !passwords[it.id].isNullOrBlank() },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("cli-migrate"),
            ) {
                Text(stringResource(Res.string.cs_migrate))
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) } },
    )
}
