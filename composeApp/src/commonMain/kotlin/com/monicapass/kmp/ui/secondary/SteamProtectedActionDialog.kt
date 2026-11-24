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

@Composable
internal fun SteamProtectedActionDialog(state: VaultAppState, review: SteamActionReview, dismiss: () -> Unit) {
    var password by remember(review) { mutableStateOf("") }
    val session = remember(review) { state.steamSession(review.itemId) }
    val generation = remember(review) { state.desktopSessionVersion }
    val current = state.isUnlocked && state.steamForeground && generation == state.desktopSessionVersion &&
        state.steamNetworkItemId == review.itemId && session != null && state.steamSession(review.itemId) == session
    LaunchedEffect(current) { if (!current) { password = ""; dismiss() } }
    AlertDialog(onDismissRequest = dismiss, modifier = Modifier.testTag("steam_action_review"),
        shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 6.dp,
        icon = { Surface(shape = CircleShape, color = (if (review.destructive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer).copy(alpha = .35f)) {
            Icon(Icons.Default.Warning, null, tint = if (review.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(10.dp))
        } },
        title = { Text(stringResource(Res.string.verify_identity), style = MaterialTheme.typography.headlineSmall) },
        text = { SteamDialogBody(Modifier, maxHeight = 440.dp, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.pc_steam_confirm_detail, session?.steamId.orEmpty()), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(review.action), style = MaterialTheme.typography.titleMedium)
            Text(review.title); Text(review.detail)
            OutlinedTextField(password, { password = it }, label = { Text(stringResource(Res.string.master_password)) },
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("steam_action_password"))
        } },
        confirmButton = { TextButton(enabled = current && password.isNotEmpty() && !state.steamNetworkBusy && state.pendingSteamAction(review.itemId) == null,
            colors = ButtonDefaults.textButtonColors(contentColor = if (review.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
            onClick = { val input = password; password = ""; review.submit(input); dismiss() }, modifier = Modifier.testTag("steam_action_submit")) { Text(stringResource(review.action)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) } })
}
