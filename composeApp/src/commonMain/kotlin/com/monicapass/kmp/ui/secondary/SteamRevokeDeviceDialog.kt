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
import com.monicapass.kmp.steam.SteamAuthorizedDevice
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SteamRevokeDeviceDialog(state: VaultAppState, itemId: String, device: SteamAuthorizedDevice, dismiss: () -> Unit) {
    var account by remember { mutableStateOf(state.secureItems.firstOrNull { it.id == itemId }?.authenticator?.accountName.orEmpty()) }
    var steamPassword by remember { mutableStateOf("") }
    var masterPassword by remember { mutableStateOf("") }
    val session = remember { state.steamSession(itemId) }
    val generation = remember { state.desktopSessionVersion }
    val current = state.isUnlocked && state.steamForeground && state.desktopSessionVersion == generation &&
        state.steamNetworkItemId == itemId && state.steamSession(itemId) == session && device in state.steamAuthorizedDevices && !device.isCurrent
    LaunchedEffect(current) { if (!current) { steamPassword = ""; masterPassword = ""; dismiss() } }
    val fieldShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    AlertDialog(
        onDismissRequest = dismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        modifier = Modifier.testTag("steam_revoke_review"),
        title = { Text(stringResource(Res.string.steam_authorized_devices_label)) },
        text = {
            SteamDialogBody(Modifier, maxHeight = 480.dp, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(device.description, style = MaterialTheme.typography.titleMedium)
                SteamDeviceDetails(device)
                Text(stringResource(Res.string.steam_authorized_device_revoke_password_warning), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(account, { account = it }, label = { Text(stringResource(Res.string.steam_login_account_label)) },
                    singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth().testTag("steam_revoke_account"))
                OutlinedTextField(steamPassword, { steamPassword = it }, label = { Text(stringResource(Res.string.steam_login_password_label)) },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth().testTag("steam_revoke_password"))
                OutlinedTextField(masterPassword, { masterPassword = it }, label = { Text(stringResource(Res.string.master_password)) },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth().testTag("steam_revoke_master"))
            }
        },
        confirmButton = {
            Button(
                enabled = current && !state.steamNetworkBusy && state.pendingSteamAction(itemId) == null &&
                    account.isNotBlank() && steamPassword.isNotBlank() && masterPassword.isNotEmpty(),
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.testTag("steam_revoke_submit"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = {
                    state.revokeSteamDevice(itemId, device, account, steamPassword, masterPassword)
                    steamPassword = ""; masterPassword = ""; dismiss()
                },
            ) { Text(stringResource(Res.string.remove)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
