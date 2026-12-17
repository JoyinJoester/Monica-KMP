package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.buildOtpAuthUri
import com.monicapass.kmp.domain.supportsOtpAuthExport
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Original in-place QR presentation. The file picker opens only for an explicit Save action. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AuthenticatorQrDialog(item: VaultSecureItem, onDismiss: () -> Unit, onSave: () -> Unit) {
    val data = item.authenticator ?: return
    if (!supportsOtpAuthExport(data)) return
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val subtitle = listOf(data.issuer, data.accountName).filter(String::isNotBlank).distinct().joinToString(" · ")
    if (desktop) com.monicapass.kmp.ui.TrackDesktopModal()
    Dialog(onDismissRequest = onDismiss) {
        // The modal owns the QR generation and cancels it when the modal leaves composition.
        var bitmap by remember(item) { mutableStateOf<ImageBitmap?>(null) }
        var failed by remember(item) { mutableStateOf(false) }
        LaunchedEffect(item) {
            try {
                bitmap = withContext(Dispatchers.Default) {
                    val png = renderQrCodePng(buildOtpAuthUri(data.copy(accountName = data.accountName.ifBlank { item.title })), 800)
                    try { decodeImageBitmap(png) ?: error("QR image decoding failed") } finally { png.fill(0) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
        }
        Surface(
            Modifier
                .fillMaxWidth()
                .padding(if (desktop) 8.dp else 16.dp)
                .then(if (desktop) com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(Unit, modal = true) else Modifier),
            shape = if (desktop) DesktopExpressive.dialog else RoundedCornerShape(16.dp),
            color = if (desktop) colors.surfaceContainerHigh else colors.surface,
            tonalElevation = 0.dp,
            shadowElevation = if (desktop) 16.dp else 0.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (subtitle.isNotBlank() && subtitle != item.title) {
                    Spacer(Modifier.height(4.dp))
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(20.dp))
                Box(
                    Modifier
                        .size(248.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (failed) colors.errorContainer else Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    val current = bitmap
                    when {
                        current != null -> Image(current, stringResource(Res.string.show_qr_code), Modifier.fillMaxSize().padding(14.dp))
                        failed -> Text(stringResource(Res.string.migration_auth_qr_failed), Modifier.padding(16.dp), textAlign = TextAlign.Center)
                        else -> com.monicapass.kmp.ui.components.MonicaLoadingIndicator()
                    }
                }
                Spacer(Modifier.height(22.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                    TextButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(Res.string.close)) }
                    Button(onClick = onSave, enabled = bitmap != null, shapes = ButtonDefaults.shapes()) { Icon(MonicaIcons.Action.save, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(Res.string.save)) }
                }
            }
        }
    }
}
