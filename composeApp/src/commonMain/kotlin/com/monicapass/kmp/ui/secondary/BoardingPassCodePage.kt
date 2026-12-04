package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.VaultBoardingPassBarcode
import com.monicapass.kmp.platform.ScannedBarcode
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.isSupportedBoardingPass
import com.monicapass.kmp.platform.renderBoardingPassBarcodePng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Full-window rendering, matching the original page for portrait, landscape and expanded views. */
@Composable
internal fun BoardingPassCodePage(code: VaultBoardingPassBarcode, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoardingPassCodeContent(code, onDismiss)
    }
}

@Composable
internal fun BoardingPassCodeContent(code: VaultBoardingPassBarcode, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember(code) { mutableStateOf(false) }
    val original = remember(code) {
        if (ScannedBarcode(code.rawValue, code.format).isSupportedBoardingPass()) WalletBoardingPassParser.parse(code.rawValue) else null
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var bitmap by remember(code, size, expanded) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(code, size, expanded) { mutableStateOf(true) }
    LaunchedEffect(code, size, expanded) {
        if (size.width > 0 && size.height > 0) {
            bitmap = withContext(Dispatchers.Default) {
                renderBoardingPassBarcodePng(code, size.width, size.height, rotateToFit = expanded)?.let { bytes ->
                    try { decodeImageBitmap(bytes) } finally { bytes.fill(0) }
                }
            }
            loading = false
        }
    }
    val labels: @Composable () -> Unit = {
        if (original != null) {
            Text("${original.origin} → ${original.destination}", Modifier.testTag("boarding_pass_original_route"), style = MaterialTheme.typography.headlineMedium)
            Text("${original.serviceNumber} · ${original.passenger}", Modifier.testTag("boarding_pass_original_passenger"), style = MaterialTheme.typography.bodyLarge)
        }
    }
    val hint: @Composable () -> Unit = {
        Text(when (code.format) { "PDF_417" -> "PDF417"; "QR_CODE" -> "QR"; "DATA_MATRIX" -> "Data Matrix"; "AZTEC" -> "Aztec"; else -> code.format },
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("boarding_pass_original_format"))
        Text(stringResource(Res.string.boarding_code_original_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val preview: @Composable (Modifier) -> Unit = { previewModifier ->
        Box(previewModifier.background(Color.White, RoundedCornerShape(28.dp)).padding(if (expanded) 4.dp else 20.dp)
            .onSizeChanged { size = it }.testTag("boarding_pass_code_viewport"), contentAlignment = Alignment.Center) {
            val rendered = bitmap
            when {
                rendered != null -> Image(rendered, stringResource(Res.string.boarding_code_show), Modifier.fillMaxSize().testTag("boarding_pass_barcode"),
                    contentScale = ContentScale.Inside, filterQuality = FilterQuality.None)
                loading -> MonicaExpressiveLoader(modifier = Modifier.testTag("boarding_pass_code_loading"), size = 40.dp, color = Color.Black)
                else -> Text(stringResource(Res.string.boarding_code_unavailable), color = Color.Black,
                    modifier = Modifier.verticalScroll(rememberScrollState()).testTag("boarding_pass_code_error"))
            }
        }
    }
    Surface(modifier.fillMaxSize().testTag("boarding_pass_code_page"), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > maxHeight
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("boarding_pass_code_close")) { Icon(Icons.Default.Close, stringResource(Res.string.migration_wallet_close)) }
                    Text(stringResource(Res.string.boarding_code_show), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                if (wide) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!expanded) Column(Modifier.weight(.4f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            labels(); hint()
                        }
                        preview(Modifier.weight(if (expanded) 1f else .6f).fillMaxHeight())
                    }
                } else {
                    if (!expanded && original != null) Column(Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { labels() }
                    if (expanded) preview(Modifier.weight(1f).fillMaxWidth())
                    else Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        preview(Modifier.fillMaxWidth().height(if (code.format == "PDF_417") 220.dp else 360.dp))
                    }
                    if (!expanded) Column(Modifier.fillMaxWidth().heightIn(max = 112.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { hint() }
                }
                FilledTonalButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("boarding_pass_code_expand")) {
                    Icon(if (expanded) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (expanded) Res.string.boarding_code_collapse else Res.string.boarding_code_expand))
                }
            }
        }
    }
}
