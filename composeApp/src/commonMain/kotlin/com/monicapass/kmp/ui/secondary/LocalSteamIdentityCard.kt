package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.localSteamIdentity
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LocalSteamIdentityCard(steamId: String, onMessage: (String) -> Unit) {
    val identity = remember(steamId) { localSteamIdentity(steamId) }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (identity == null) {
        Card(
            Modifier.fillMaxWidth().testTag("steam_identity_unavailable"),
            shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(16.dp),
            border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.steam_identity_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(Res.string.local_steam_identity_unavailable), color = colors.onSurfaceVariant)
            }
        }
        return
    }
    var expanded by remember(steamId) { mutableStateOf(false) }
    var openFailed by remember(steamId) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val openFailure = stringResource(Res.string.steam_identity_open_failed)
    Card(
        onClick = { expanded = true; openFailed = false },
        modifier = Modifier.fillMaxWidth().testTag("steam_identity_card"),
        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(16.dp),
        border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
    ) {
        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(12.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Field.biometric, null, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Res.string.steam_identity_friend_code), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(identity.accountId, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                Text(stringResource(Res.string.steam_identity_tap_for_details), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, null, tint = colors.onSurfaceVariant)
        }
    }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false },
        modifier = Modifier.testTag("steam_identity_dialog"),
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        icon = { Icon(MonicaIcons.Field.biometric, null) },
        title = { Text(stringResource(Res.string.steam_identity_title)) },
        text = {
            SteamDialogBody(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.steam_identity_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val rows = listOf(
                    Triple("friend", stringResource(Res.string.steam_identity_friend_code), identity.accountId),
                    Triple("id3", stringResource(Res.string.steam_identity_steamid3), identity.steamId3),
                    Triple("id2", stringResource(Res.string.steam_identity_steamid2), identity.steamId2),
                    Triple("id64", stringResource(Res.string.steam_identity_steamid64), identity.steamId64))
                rows.forEachIndexed { index, (tag, label, value) ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    val feedback = stringResource(Res.string.copied_text, label)
                    Row(Modifier.fillMaxWidth().testTag("steam_identity_$tag"), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                                maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        // Retain the KMP clipboard ownership/expiry policy for every copied value.
                        IconButton(onClick = { scope.launch { clipboard.copySensitive(value); onMessage(feedback) } },
                            modifier = Modifier.size(48.dp).testTag("steam_identity_${tag}_copy")) { Icon(MonicaIcons.Action.copy, stringResource(Res.string.copy)) }
                    }
                }
                FilledTonalButton(onClick = { openFailed = runCatching { uriHandler.openUri(identity.communityProfileUrl) }.isFailure },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("steam_identity_open_profile")) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.steam_identity_open_profile))
                }
                if (openFailed) Text(openFailure, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("steam_identity_open_error"))
            }
        }, confirmButton = { TextButton(onClick = { expanded = false }, modifier = Modifier.testTag("steam_identity_close")) { Text(stringResource(Res.string.close)) } })
}
