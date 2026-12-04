package com.monicapass.kmp.ui.generator

import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GeneratorSshResult(key: Map<String, String>, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    var menu by remember(key) { mutableStateOf(false) }
    Box(modifier) {
        Card(onClick = { menu = true }, modifier = Modifier.fillMaxWidth().desktopPointerHand().testTag("ssh_result"), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.generator_ssh_key), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    val moreLabel = stringResource(Res.string.more_options); DesktopTooltip(moreLabel) { IconButton(onClick = { menu = true }, modifier = Modifier.desktopPointerHand()) { Icon(MonicaIcons.Action.more, moreLabel) } }
                }
                Text(key["fingerprintSha256"].orEmpty(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleLarge)
                Text(key["algorithm"].orEmpty(), style = MaterialTheme.typography.bodyMedium)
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

@Composable
internal fun GeneratorGpgResult(key: Map<String, String>, onCopy: (String) -> Unit, onExport: (String) -> Unit, onCreateEntry: () -> Unit, modifier: Modifier = Modifier) {
    var menu by remember(key) { mutableStateOf(false) }
    var visible by remember(key) { mutableStateOf(false) }
    Box(modifier) {
        Card(onClick = { menu = true }, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth().desktopPointerHand().testTag("gpg_result")) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(key["userId"].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                }
                SelectionContainer { Text(key["fingerprint"].orEmpty().chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium) }
                if (visible) SelectionContainer { Text(key["privateKey"].orEmpty(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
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
