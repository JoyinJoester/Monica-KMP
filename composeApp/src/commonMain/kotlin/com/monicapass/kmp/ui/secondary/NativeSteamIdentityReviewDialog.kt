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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeSteamIdentityReviewDialog(state: VaultAppState, review: NativeSteamIdentityReview, onDismiss: () -> Unit) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag("steam_native_identity_review"),
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog, containerColor = colors.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.steam_steamid_completion_title), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
        text = { SteamDialogBody(Modifier, maxHeight = 520.dp, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLow, border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(review.sourceName, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    Text(review.title, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.28f))
                    Text(stringResource(Res.string.account_name), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(review.accountName)
                    Text(stringResource(Res.string.steam_id_label), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(review.steamId, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
            Text(stringResource(Res.string.steam_steamid_completion_login_message), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } },
        confirmButton = {
            Button(
                onClick = { state.confirmNativeSteamIdentity(review) },
                enabled = !state.steamAuthBusy,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("steam_native_identity_confirm"),
            ) { Text(stringResource(Res.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("steam_native_identity_cancel")) {
            Text(stringResource(Res.string.cancel)) } })
}
