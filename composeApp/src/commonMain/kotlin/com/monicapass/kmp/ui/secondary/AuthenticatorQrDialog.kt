package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.buildOtpAuthUri
import com.monicapass.kmp.domain.supportsOtpAuthExport
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Original in-place QR presentation. The file picker opens only for an explicit Save action. */
@Composable
internal fun AuthenticatorQrDialog(item: VaultSecureItem, onDismiss: () -> Unit, onSave: () -> Unit) {
    val data = item.authenticator ?: return
    if (!supportsOtpAuthExport(data)) return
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
    Dialog(onDismissRequest = onDismiss) {
        Card(Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(item.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                Box(Modifier.size(240.dp).background(if (failed) MaterialTheme.colorScheme.errorContainer else Color.White), contentAlignment = Alignment.Center) {
                    val current = bitmap
                    when {
                        current != null -> Image(current, stringResource(Res.string.show_qr_code), Modifier.fillMaxSize().padding(8.dp))
                        failed -> Text(stringResource(Res.string.migration_auth_qr_failed), Modifier.padding(16.dp), textAlign = TextAlign.Center)
                        else -> MonicaExpressiveLoader(contained = true, size = 48.dp)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, null); Spacer(Modifier.width(4.dp)); Text(stringResource(Res.string.close)) }
                    Button(onClick = onSave, enabled = bitmap != null) { Icon(MonicaIcons.Action.save, null); Spacer(Modifier.width(4.dp)); Text(stringResource(Res.string.save)) }
                }
            }
        }
    }
}
