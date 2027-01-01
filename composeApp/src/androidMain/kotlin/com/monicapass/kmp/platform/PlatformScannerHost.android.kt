package com.monicapass.kmp.platform

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun PlatformScannerHost(scanner: QrScanner) {
    val native = scanner as? AndroidQrScanner ?: return
    val request = native.embeddedRequest ?: return
    key(request) {
        val finish = { value: ScannedBarcode? -> native.completeEmbeddedScan(request, value) }
        DisposableEffect(request) { onDispose { finish(null) } }
        Dialog(onDismissRequest = { finish(null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            EmbeddedScanContent(native, onResult = finish, onBack = { finish(null) })
        }
    }
}

@Composable
private fun EmbeddedScanContent(scanner: AndroidQrScanner, onResult: (ScannedBarcode?) -> Unit, onBack: () -> Unit) {
    val activity = scanner.activity
    var permission by remember { mutableStateOf(activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permission = it }
    LaunchedEffect(Unit) { if (!permission) permissionLauncher.launch(Manifest.permission.CAMERA) }
    if (!permission) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text(stringResource(Res.string.qr_camera_permission_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Text(stringResource(Res.string.camera_permission_required), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(24.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text(stringResource(Res.string.grant_permission)) }
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = onBack) { Text(stringResource(Res.string.go_back)) }
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    var invalid by remember { mutableStateOf(false) }
    var galleryBusy by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var consumed by remember { mutableStateOf(false) }
    val currentResult by rememberUpdatedState(onResult)
    val accept: (ScannedBarcode?) -> Unit = { candidate ->
        if (!consumed) {
            if (candidate != null && scanner.accepts(candidate)) {
                consumed = true
                currentResult(candidate)
            } else invalid = true
        }
    }
    val currentAccept by rememberUpdatedState(accept)
    val camera = remember(activity) {
        BarcodeView(activity).apply {
            decoderFactory = DefaultDecoderFactory(if (scanner.rtcScan) listOf(BarcodeFormat.QR_CODE) else boardingPassFormats.map(BarcodeFormat::valueOf))
            decodeContinuous(object : BarcodeCallback {
                override fun barcodeResult(result: BarcodeResult) {
                    if (!galleryBusy && !consumed && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        currentAccept(ScannedBarcode(result.text, result.barcodeFormat.name))
                    }
                }
            })
        }
    }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!resumed) camera.pause()
            permission = activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer); camera.stopDecoding(); camera.pause() }
    }
    LaunchedEffect(resumed, galleryBusy, consumed) {
        if (resumed && !galleryBusy && !consumed) camera.resume() else camera.pause()
    }
    LaunchedEffect(Unit) { visible = true }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { camera }, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            MaterialTheme.colorScheme.scrim.copy(alpha = .46f), Color.Transparent, MaterialTheme.colorScheme.scrim.copy(alpha = .66f)))))
        AnimatedVisibility(visible, enter = fadeIn(tween(280)) + slideInVertically(tween(280)) { -it / 8 },
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).statusBarsPadding()) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = .85f), tonalElevation = 6.dp, shadowElevation = 8.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.go_back)) }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(stringResource(if (scanner.rtcScan) Res.string.rtc_title else Res.string.wallet_pass_scan_boarding_pass), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(if (scanner.rtcScan) Res.string.scan_qr_code else Res.string.wallet_pass_scan_boarding_pass_hint), style = MaterialTheme.typography.bodySmall)
                        if (invalid) Text(stringResource(if (scanner.rtcScan) Res.string.qr_not_found else Res.string.wallet_pass_boarding_pass_invalid), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        BoardingScannerFrame(Modifier.align(Alignment.Center))
        AnimatedVisibility(visible, enter = fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 6 },
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)) {
            ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .92f))) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.qr_align_hint), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    FilledTonalButton(onClick = {
                        galleryBusy = true
                        camera.pause()
                        scope.launch {
                            try {
                                val selected = scanner.fileGateway.openBounded(listOf(ExchangeFileType("Image", listOf("png", "jpg", "jpeg", "webp"), listOf("image/*"))), 32 * 1024 * 1024)
                                if (selected != null) {
                                    val decoded = try { withContext(Dispatchers.Default) { decodeBarcodeImage(selected.bytes) } }
                                        finally { selected.bytes.fill(0) }
                                    currentAccept(decoded)
                                }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { invalid = true }
                            finally { galleryBusy = false }
                        }
                    }, enabled = !galleryBusy && !consumed, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Icon(MonicaIcons.Action.image, null)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(Res.string.qr_pick_from_gallery))
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardingScannerFrame(modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary.copy(alpha = .95f)
    Box(modifier.size(268.dp).clip(RoundedCornerShape(28.dp))
        .border(2.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f), RoundedCornerShape(28.dp))
        .background(MaterialTheme.colorScheme.surface.copy(alpha = .08f))) {
        listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomStart, Alignment.BottomEnd).forEachIndexed { index, alignment ->
            Box(Modifier.align(alignment).padding(14.dp).size(30.dp)) {
                Box(Modifier.align(if (index < 2) Alignment.TopCenter else Alignment.BottomCenter).size(30.dp, 5.dp).clip(CircleShape).background(color))
                Box(Modifier.align(if (index % 2 == 0) Alignment.CenterStart else Alignment.CenterEnd).size(5.dp, 30.dp).clip(CircleShape).background(color))
            }
        }
    }
}
