package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LocalSteamCredentialCard(item: VaultSecureItem, bound: VaultEntry?, generation: Long,
    reduceMotion: Boolean, onEditRemark: () -> Unit, onBind: () -> Unit,
    onClear: suspend () -> Boolean, onMessage: (String) -> Unit) {
    val data = item.authenticator ?: return
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    key(item.id, generation) {
        var clearing by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        Card(
            Modifier.fillMaxWidth().testTag("steam_credentials"),
            shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp),
            border = if (desktop) desktopCardBorder() else null,
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        ) {
            Column(Modifier.fillMaxWidth().padding(if (desktop) 20.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(Res.string.steam_credentials_label), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth().testTag("steam_remark_row"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.steam_remark_label), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(localSteamRemark(item).ifBlank { stringResource(Res.string.steam_empty_field) },
                            style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("steam_remark_value"))
                    }
                    IconButton(onClick = onEditRemark, modifier = Modifier.testTag("steam_edit_remark")) {
                        Icon(MonicaIcons.Action.edit, stringResource(Res.string.steam_edit_remark_title))
                    }
                }
                LocalSteamDetailValue("account", stringResource(Res.string.steam_account_label), localSteamAccountLabel(item), onMessage = onMessage)
                LocalSteamDetailValue("device", stringResource(Res.string.steam_device_label), data.steamDeviceId, onMessage = onMessage)
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.28f))
                Text(stringResource(Res.string.bind_password), style = MaterialTheme.typography.labelLarge, color = colors.primary, modifier = Modifier.testTag("steam_binding_label"))
                Text(bound?.title ?: stringResource(Res.string.steam_revoke_credential_not_set),
                    color = colors.onSurfaceVariant, modifier = Modifier.testTag("steam_binding_title"))
                bound?.let {
                    LocalSteamDetailValue("username", stringResource(Res.string.steam_login_account_label), it.username, onMessage = onMessage)
                    key(it.id, it.password) {
                        LocalSteamDetailValue("password", stringResource(Res.string.steam_login_password_label), it.password, sensitive = true,
                            reduceMotion = reduceMotion, copiedMessage = stringResource(Res.string.steam_login_password_copied), onMessage = onMessage)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("steam_binding_actions")) {
                    FilledTonalButton(
                        onClick = onBind,
                        enabled = !clearing,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.testTag("steam_bind_password"),
                    ) {
                        Icon(MonicaIcons.Field.key, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (bound == null) Res.string.steam_revoke_credential_set else Res.string.steam_revoke_credential_change))
                    }
                    if (data.boundPasswordId != null) TextButton(enabled = !clearing, modifier = Modifier.testTag("steam_unbind_password"), onClick = {
                        clearing = true; failed = false
                        scope.launch { try { failed = !onClear() } finally { clearing = false } }
                    }) { Text(stringResource(Res.string.steam_revoke_credential_clear)) }
                }
                if (failed) Text(stringResource(Res.string.save_failed), color = colors.error, modifier = Modifier.testTag("steam_unbind_error"))
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.28f))
                LocalSteamDetailValue("recovery", stringResource(Res.string.steam_revocation_code_label), data.steamRevocationCode, sensitive = true,
                    reduceMotion = reduceMotion, copiedMessage = stringResource(Res.string.steam_revocation_code_copied), onMessage = onMessage)
            }
        }
    }
}

@Composable
private fun LocalSteamDetailValue(tag: String, label: String, value: String, sensitive: Boolean = false,
    reduceMotion: Boolean = false, copiedMessage: String? = null, onMessage: (String) -> Unit) {
    var visible by remember(value) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val hasValue = value.isNotBlank()
    val feedback = copiedMessage ?: stringResource(Res.string.copied_text, label)
    Row(Modifier.fillMaxWidth().then(if (sensitive && !reduceMotion) Modifier.animateContentSize(
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow,
            visibilityThreshold = IntSize.VisibilityThreshold), alignment = Alignment.TopStart) else Modifier).testTag("steam_${tag}_row"),
        verticalAlignment = if (sensitive) Alignment.Top else Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(when { !hasValue -> stringResource(Res.string.steam_empty_field); sensitive && !visible -> "•".repeat(8); else -> value },
                style = MaterialTheme.typography.bodyLarge, maxLines = if (!sensitive) 2 else if (visible) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("steam_${tag}_value"))
        }
        if (hasValue) {
            if (sensitive) IconButton(onClick = { visible = !visible }, modifier = Modifier.testTag("steam_${tag}_reveal")) {
                Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                    stringResource(if (visible) Res.string.hide else Res.string.show))
            }
            IconButton(onClick = { scope.launch { clipboard.copySensitive(value); onMessage(feedback) } }, modifier = Modifier.testTag("steam_${tag}_copy")) {
                Icon(MonicaIcons.Action.copy, stringResource(Res.string.copy))
            }
        }
    }
}
