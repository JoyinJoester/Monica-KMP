package com.monicapass.kmp.ui.generator

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GeneratorSshResult(key: Map<String, String>, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    var menu by remember(key) { mutableStateOf(false) }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        if (desktop) {
            Surface(
                onClick = { menu = true },
                modifier = Modifier.fillMaxWidth().testTag("ssh_result"),
                shape = DesktopExpressive.identity,
                color = colors.surfaceContainerLow,
                border = desktopCardBorder(),
            ) {
                Column(
                    Modifier.fillMaxWidth().desktopHeroContainer(DesktopExpressive.identity).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = RoundedCornerShape(12.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(MonicaIcons.Field.key, null, Modifier.size(20.dp)) }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(Res.string.generator_ssh_key), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(key["algorithm"].orEmpty(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                    }
                    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest, border = desktopCardBorder()) {
                        SelectionContainer {
                            Text(
                                key["fingerprintSha256"].orEmpty(),
                                Modifier.fillMaxWidth().padding(16.dp),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val publicKey = key["publicKeyOpenSsh"].orEmpty()
                        val fingerprint = key["fingerprintSha256"].orEmpty()
                        val privateKey = key["privateKeyOpenSsh"].orEmpty()
                        if (publicKey.isNotBlank()) {
                            FilledTonalButton(
                                onClick = { onCopy(publicKey) },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Icon(MonicaIcons.Action.copy, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.ssh_key_copy_public))
                            }
                        }
                        if (fingerprint.isNotBlank()) {
                            OutlinedButton(
                                onClick = { onCopy(fingerprint) },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(Res.string.ssh_key_copy_fingerprint))
                            }
                        }
                        if (privateKey.isNotBlank()) {
                            OutlinedButton(
                                onClick = { onCopy(privateKey) },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(stringResource(Res.string.ssh_key_copy_private))
                            }
                        }
                    }
                }
            }
        } else {
            ElevatedCard(onClick = { menu = true }, modifier = Modifier.fillMaxWidth().testTag("ssh_result")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.generator_ssh_key), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                    }
                    Text(key["fingerprintSha256"].orEmpty(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleLarge)
                    Text(key["algorithm"].orEmpty(), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        MonicaDropdownMenu(menu, { menu = false }, Modifier.widthIn(max = 360.dp)) {
            listOf(Triple(Res.string.ssh_key_copy_public, "publicKeyOpenSsh", false),
                Triple(Res.string.ssh_key_copy_fingerprint, "fingerprintSha256", false),
                Triple(Res.string.ssh_key_copy_private, "privateKeyOpenSsh", true)).forEach { (label, field, secret) ->
                val value = key[field].orEmpty()
                if (value.isNotBlank()) MonicaDropdownMenuItem(leadingIcon = { Icon(MonicaIcons.Action.copy, null) },
                    text = { Column { Text(stringResource(label)); if (!secret) Text(value, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) } },
                    onClick = { menu = false; onCopy(value) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GeneratorGpgResult(key: Map<String, String>, onCopy: (String) -> Unit, onExport: (String) -> Unit, onCreateEntry: () -> Unit, modifier: Modifier = Modifier) {
    var menu by remember(key) { mutableStateOf(false) }
    var visible by remember(key) { mutableStateOf(false) }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        Card(
            onClick = { menu = true },
            shape = if (desktop) DesktopExpressive.identity else RoundedCornerShape(16.dp),
            border = if (desktop) desktopCardBorder() else null,
            colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainer),
            modifier = Modifier.fillMaxWidth().testTag("gpg_result"),
        ) {
            Column(
                Modifier.fillMaxWidth().then(if (desktop) Modifier.desktopHeroContainer(DesktopExpressive.identity).padding(22.dp) else Modifier.padding(16.dp)),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (desktop) {
                        Surface(shape = RoundedCornerShape(12.dp), color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(MonicaIcons.Field.key, null, Modifier.size(20.dp)) }
                        }
                    }
                    Text(key["userId"].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                }
                if (desktop) {
                    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest, border = desktopCardBorder()) {
                        SelectionContainer {
                            Text(
                                key["fingerprint"].orEmpty().chunked(4).joinToString(" "),
                                Modifier.fillMaxWidth().padding(16.dp),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (visible) {
                        Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerLowest, border = desktopCardBorder()) {
                            SelectionContainer {
                                Text(
                                    key["privateKey"].orEmpty(),
                                    Modifier.fillMaxWidth().padding(14.dp),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onCreateEntry,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Icon(MonicaIcons.Action.add, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.save_to_vault))
                        }
                        if (!key["publicKey"].isNullOrBlank()) {
                            FilledTonalButton(
                                onClick = { onCopy(key["publicKey"].orEmpty()) },
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Icon(MonicaIcons.Action.copy, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.gpg_copy_public))
                            }
                        }
                        OutlinedButton(
                            onClick = { visible = !visible },
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (visible) Res.string.hide_password else Res.string.show_password))
                        }
                    }
                } else {
                    SelectionContainer { Text(key["fingerprint"].orEmpty().chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium) }
                    if (visible) SelectionContainer { Text(key["privateKey"].orEmpty(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        MonicaDropdownMenu(menu, { menu = false }, Modifier.widthIn(max = 340.dp)) {
            listOf(Res.string.gpg_copy_public to "publicKey", Res.string.gpg_copy_fingerprint to "fingerprint", Res.string.gpg_copy_private to "privateKey").forEach { (label, field) ->
                if (!key[field].isNullOrBlank()) MonicaDropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { Icon(MonicaIcons.Action.copy, null) }, onClick = { menu = false; onCopy(key[field].orEmpty()) })
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            listOf(Res.string.gpg_export_public to key["publicKey"].orEmpty(), Res.string.gpg_export_private to key["privateKey"].orEmpty(),
                Res.string.gpg_export_pair to (key["publicKey"].orEmpty().trimEnd() + "\n" + key["privateKey"].orEmpty().trimStart())).forEach { (label, value) ->
                MonicaDropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { Icon(MonicaIcons.Action.save, null) }, onClick = { menu = false; onExport(value) })
            }
            MonicaDropdownMenuItem(text = { Text(stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) }, leadingIcon = { Icon(MonicaIcons.Action.visibility, null) }, onClick = { menu = false; visible = !visible })
            HorizontalDivider()
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.save_to_vault)) }, leadingIcon = { Icon(MonicaIcons.Action.add, null) }, onClick = { menu = false; onCreateEntry() })
        }
    }
}
