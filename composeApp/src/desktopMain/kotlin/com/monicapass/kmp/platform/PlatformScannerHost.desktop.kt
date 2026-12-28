package com.monicapass.kmp.platform

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun decodeClipboardBarcode(clipboard: Clipboard): ScannedBarcode? {
    if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return null
    val image = clipboard.getData(DataFlavor.imageFlavor) as? Image ?: return null
    val width = image.getWidth(null)
    val height = image.getHeight(null)
    if (width <= 0 || height <= 0 || width.toLong() * height > 32_000_000) return null
    val copy = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val graphics = copy.createGraphics()
    try {
        if (!graphics.drawImage(image, 0, 0, java.awt.Color.WHITE, null)) return null
    } finally { graphics.dispose() }
    val pixels = copy.getRGB(0, 0, width, height, null, 0, width)
    return try { decodeBarcodeSource(com.google.zxing.RGBLuminanceSource(width, height, pixels)) }
    finally { pixels.fill(0); copy.flush() }
}

internal class DesktopQrScanner(private val files: ExchangeFileGateway) : QrScanner {
    override val isAvailable = true
    var pending by mutableStateOf<CompletableDeferred<ScannedBarcode?>?>(null)
        private set

    override suspend fun scan() = scanBarcode()?.rawValue
    override suspend fun scanBarcode(): ScannedBarcode? {
        if (pending != null) return null
        val request = CompletableDeferred<ScannedBarcode?>()
        pending = request
        return try { request.await() } finally { request.cancel(); pending = null }
    }

    suspend fun readImage(): ScannedBarcode? {
        val file = files.openBounded(listOf(ExchangeFileType("PNG / JPEG / BMP / GIF", listOf("png", "jpg", "jpeg", "bmp", "gif"))), 16 * 1024 * 1024)
            ?: return null
        return try { withContext(Dispatchers.Default) { decodeBarcodeImage(file.bytes) } }
        finally { file.bytes.fill(0) }
    }
}

@Composable
internal actual fun PlatformScannerHost(scanner: QrScanner) {
    if (scanner !is DesktopQrScanner) return
    val request = scanner.pending ?: return
    DisposableEffect(request) { onDispose { request.complete(null) } }
    val scope = rememberCoroutineScope()
    var busy by remember(request) { mutableStateOf(false) }
    var failed by remember(request) { mutableStateOf(false) }
    fun read(fromClipboard: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val result = if (fromClipboard) withContext(Dispatchers.IO) {
                    decodeClipboardBarcode(Toolkit.getDefaultToolkit().systemClipboard)
                } else scanner.readImage()
                if (result == null) failed = true else request.complete(result)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    AlertDialog(onDismissRequest = { request.complete(null) }, title = { Text(stringResource(Res.string.scan_qr_code)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { read(false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.qr_pick_from_gallery))
                }
                FilledTonalButton(onClick = { read(true) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.scan_paste_image))
                }
                if (failed && !busy) Text(stringResource(Res.string.qr_not_found), color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { TextButton(onClick = { request.complete(null) }) { Text(stringResource(Res.string.cancel)) } })
}
