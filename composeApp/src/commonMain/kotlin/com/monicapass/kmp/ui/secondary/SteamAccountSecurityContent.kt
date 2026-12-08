package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.steam.SteamAuthorizedDevice
import com.monicapass.kmp.steam.SteamPendingLogin
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Mirrors Android SteamLoginApprovalSection and SteamAuthorizedDevicesSection. */
@Composable
internal fun SteamAccountSecurityContent(state: VaultAppState, itemId: String?, review: (SteamActionReview) -> Unit) {
    val session = itemId?.let(state::steamSession)
    var qr by remember(itemId, session) { mutableStateOf("") }
    var loginDetails by remember(itemId, session) { mutableStateOf<SteamPendingLogin?>(null) }
    var revokeDevice by remember(itemId, session) { mutableStateOf<SteamAuthorizedDevice?>(null) }
    val canRead = session?.accessToken?.isNotBlank() == true && !state.steamNetworkBusy && state.steamForeground
    val canWrite = canRead && state.pendingSteamAction(itemId) == null
    LaunchedEffect(state.isUnlocked, state.steamForeground, state.desktopSessionVersion,
        state.steamPendingLogins, state.steamAuthorizedDevices) {
        if (!state.isUnlocked || !state.steamForeground) { qr = ""; loginDetails = null; revokeDevice = null }
        else {
            if (loginDetails !in state.steamPendingLogins) loginDetails = null
            if (revokeDevice !in state.steamAuthorizedDevices) revokeDevice = null
        }
    }
    val canRefresh = state.secureItems.firstOrNull { it.id == itemId }?.authenticator?.steamRefreshToken?.isNotBlank() == true
    if (canRefresh) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(enabled = state.steamAuthenticationAvailable && !state.steamAuthBusy && canRead,
            onClick = { itemId?.let(state::refreshSteamSession) }, modifier = Modifier.testTag("steam_session_refresh")) {
            Text(stringResource(Res.string.pc_steam_refresh_session))
        }
    }
    if (state.steamAuthTargetItemId == itemId && state.steamAuthError != null) Text(stringResource(Res.string.pc_steam_refresh_session_failed), color = MaterialTheme.colorScheme.error)
    SteamAndroidSectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.steam_login_approval_label), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { itemId?.let(state::refreshSteamPendingLogins) }, enabled = canRead) {
                Icon(MonicaIcons.Action.refresh, stringResource(Res.string.pc_steam_refresh_logins))
            }
        }
        Text(stringResource(Res.string.pc_steam_login_warning), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.steamPendingLogins.isEmpty()) Text(stringResource(Res.string.steam_no_pending_logins),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.steamPendingLogins.forEach { login ->
            Card(
                shape = RoundedCornerShape(16.dp),
                border = if (isDesktopUi) desktopCardBorder() else null,
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                colors = CardDefaults.cardColors(containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(login.deviceName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(login.city, login.country, login.ip).filter(String::isNotBlank).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { loginDetails = login }, enabled = canRead,
                        modifier = Modifier.testTag("steam_login_details_${login.clientId}")) { Text(stringResource(Res.string.details)) }
                }
            }
        }
        OutlinedTextField(qr, { if (it.length <= 2048) qr = it }, label = { Text(stringResource(Res.string.pc_steam_qr_link)) },
            leadingIcon = { Icon(MonicaIcons.Action.scan, null) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("steam_approval_qr"), singleLine = true)
        FilledTonalButton(onClick = { itemId?.let { state.inspectSteamLoginQr(it, qr) }; qr = "" }, enabled = canRead && qr.isNotBlank(),
            shape = CircleShape,
            modifier = Modifier.testTag("steam_approval_inspect")) { Text(stringResource(Res.string.pc_steam_inspect_login)) }
    }
    SteamAndroidSectionCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.steam_authorized_devices_label), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { itemId?.let(state::refreshSteamAuthorizedDevices) }, enabled = canRead,
                modifier = Modifier.testTag("steam_devices_refresh")) {
                Icon(MonicaIcons.Action.refresh, stringResource(Res.string.pc_steam_refresh_devices))
            }
        }
        if (state.steamAuthorizedDevices.isEmpty()) Text(stringResource(Res.string.steam_no_authorized_devices),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.steamAuthorizedDevices.forEach { device ->
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                border = if (isDesktopUi) desktopCardBorder() else null,
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                colors = CardDefaults.cardColors(containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(device.description, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                        Text(stringResource(if (device.isCurrent) Res.string.pc_steam_current_device else if (device.loggedIn)
                            Res.string.steam_device_logged_in else Res.string.steam_device_logged_out), style = MaterialTheme.typography.labelMedium,
                            color = if (device.isCurrent || device.loggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SteamDeviceDetails(device)
                    if (!device.isCurrent) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { revokeDevice = device }, enabled = canWrite && state.steamAuthenticationAvailable && session?.sharedSecret?.isNotBlank() == true,
                            modifier = Modifier.testTag("steam_device_revoke_${device.tokenId}"),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(Res.string.remove)) }
                    }
                }
            }
        }
    }
    val warning = stringResource(Res.string.pc_steam_remove_warning)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(enabled = canWrite && session?.revocationCode?.isNotBlank() == true,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.testTag("steam_authenticator_remove"), onClick = {
                if (itemId != null) review(SteamActionReview(itemId, session?.steamId.orEmpty(), warning, Res.string.pc_steam_remove,
                    destructive = true) { state.removeSteamAuthenticator(itemId, it) })
            }) { Text(stringResource(Res.string.pc_steam_remove)) }
    }
    loginDetails?.let { login ->
        SteamLoginRequestDialog(login, canWrite && session?.sharedSecret?.isNotBlank() == true,
            onResponse = { approve ->
                loginDetails = null
                if (itemId != null) review(SteamActionReview(itemId, login.deviceName, login.description,
                    if (approve) Res.string.steam_approve else Res.string.steam_reject) { state.respondSteamLogin(itemId, login, approve, it) })
            }, onDismiss = { loginDetails = null })
    }
    revokeDevice?.let { device -> if (itemId != null) SteamRevokeDeviceDialog(state, itemId, device) { revokeDevice = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SteamLoginRequestDialog(login: SteamPendingLogin, canRespond: Boolean,
    onResponse: (Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        modifier = Modifier.testTag("steam_login_request_dialog"),
        title = { Text(stringResource(Res.string.steam_login_request_title)) },
        text = { SteamDialogBody(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(login.deviceName, fontWeight = FontWeight.SemiBold)
            Text(listOf(login.city, login.country, login.ip).filter(String::isNotBlank).joinToString(" · "))
            Text(login.clientId, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("steam_login_request_client"))
        } }, confirmButton = { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            listOf(false, true).forEach { approve ->
                TextButton(enabled = canRespond,
                    modifier = Modifier.testTag("steam_login_${if (approve) "approve" else "reject"}_${login.clientId}"),
                    onClick = { onResponse(approve) }) { Text(stringResource(if (approve) Res.string.steam_approve else Res.string.steam_reject)) }
            }
        } }, dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("steam_login_request_cancel")) {
            Text(stringResource(Res.string.cancel))
        } })
}

@Composable
internal fun SteamAndroidSectionCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(16.dp),
        border = if (isDesktopUi) desktopCardBorder() else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun SteamDeviceDetails(device: SteamAuthorizedDevice) {
    Text(stringResource(when (device.platformType) { 1 -> Res.string.steam_platform_client; 2 -> Res.string.steam_platform_web;
        3 -> Res.string.steam_platform_mobile; else -> Res.string.steam_platform_unknown }),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    device.lastSeen?.let { last ->
        Text(listOf(last.location, if (last.timeSeconds > 0) com.monicapass.kmp.ui.password.passwordTimestampLabel(last.timeSeconds * 1000) else "")
            .filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
