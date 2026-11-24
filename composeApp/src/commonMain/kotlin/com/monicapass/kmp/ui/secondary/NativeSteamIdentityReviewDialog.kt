package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.steam.NativeSteamIdentityReview
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NativeSteamIdentityReviewDialog(state: VaultAppState, review: NativeSteamIdentityReview, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag("steam_native_identity_review"),
        shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.steam_steamid_completion_title)) },
        text = { SteamDialogBody(Modifier, maxHeight = 520.dp, verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(review.sourceName, style=MaterialTheme.typography.labelLarge)
            Text(review.title, style=MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.steam_steamid_completion_login_message))
            Text(stringResource(Res.string.account_name), style=MaterialTheme.typography.labelLarge)
            Text(review.accountName)
            Text(stringResource(Res.string.steam_id_label), style=MaterialTheme.typography.labelLarge)
            Text(review.steamId)
        } },
        confirmButton = { TextButton(onClick = { state.confirmNativeSteamIdentity(review) }, enabled = !state.steamAuthBusy,
            modifier=Modifier.testTag("steam_native_identity_confirm")) { Text(stringResource(Res.string.confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier=Modifier.testTag("steam_native_identity_cancel")) {
            Text(stringResource(Res.string.cancel)) } })
}
