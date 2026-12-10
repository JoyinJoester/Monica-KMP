package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import monica_kmp.composeapp.generated.resources.*

internal class SteamActionReview(val itemId: String, val title: String, val detail: String,
    val action: StringResource, val destructive: Boolean = false, val submit: (String) -> Unit)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SteamProtectedActionDialog(state: VaultAppState, review: SteamActionReview, dismiss: () -> Unit) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    var password by remember(review) { mutableStateOf("") }
    val session = remember(review) { state.steamSession(review.itemId) }
    val generation = remember(review) { state.desktopSessionVersion }
    val current = state.isUnlocked && state.steamForeground && generation == state.desktopSessionVersion &&
        state.steamNetworkItemId == review.itemId && session != null && state.steamSession(review.itemId) == session
    LaunchedEffect(current) { if (!current) { password = ""; dismiss() } }
    AlertDialog(onDismissRequest = dismiss, modifier = Modifier.testTag("steam_action_review"),
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog, containerColor = colors.surfaceContainerHigh, tonalElevation = 6.dp,
        icon = { Surface(shape = CircleShape, color = (if (review.destructive) colors.errorContainer else colors.primaryContainer).copy(alpha = .5f)) {
            Icon(Icons.Default.Warning, null, tint = if (review.destructive) colors.error else colors.primary,
                modifier = Modifier.padding(10.dp))
        } },
        title = { Text(stringResource(Res.string.verify_identity), style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
        text = { SteamDialogBody(Modifier, maxHeight = 440.dp, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.pc_steam_confirm_detail, session?.steamId.orEmpty()), color = colors.onSurfaceVariant)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerLow,
                border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(review.action), style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text(review.title, style = MaterialTheme.typography.bodyMedium)
                    Text(review.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            OutlinedTextField(password, { password = it }, label = { Text(stringResource(Res.string.master_password)) },
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("steam_action_password"))
        } },
        confirmButton = {
            Button(
                enabled = current && password.isNotEmpty() && !state.steamNetworkBusy && state.pendingSteamAction(review.itemId) == null,
                shapes = ButtonDefaults.shapes(),
                colors = if (review.destructive) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError) else ButtonDefaults.buttonColors(),
                onClick = { val input = password; password = ""; review.submit(input); dismiss() },
                modifier = Modifier.testTag("steam_action_submit"),
            ) { Text(stringResource(review.action)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } })
}
