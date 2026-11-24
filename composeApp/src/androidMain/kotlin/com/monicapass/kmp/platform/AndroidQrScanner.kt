package com.monicapass.kmp.platform

import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AndroidQrScanner(
    internal val activity: ComponentActivity,
    internal val fileGateway: ExchangeFileGateway,
) : QrScanner {
    internal var boardingRequest by mutableStateOf<CancellableContinuation<ScannedBarcode?>?>(null)
        private set
    private var pending: CancellableContinuation<ScannedBarcode?>? = null
    private val launcher = activity.registerForActivityResult(ScanContract()) { result ->
        val continuation = pending ?: return@registerForActivityResult
        pending = null
        if (continuation.isActive) continuation.resume(result.contents?.let { ScannedBarcode(it, result.formatName ?: "QR_CODE") })
    }

    override val isAvailable: Boolean
        get() = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    override suspend fun scan(): String? = scanBarcode()?.rawValue

    override suspend fun scanBarcode(): ScannedBarcode? = suspendCancellableCoroutine { continuation ->
        check(pending == null && boardingRequest == null) { "A QR scan is already active" }
        pending = continuation
        // Retain this launcher reservation until its result returns; a late result
        // must never be delivered to a newer scan request.
        launcher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES)
                .setPrompt("扫描 OTP、Wi-Fi 或条码")
                .setBeepEnabled(false)
                .setOrientationLocked(false),
        )
    }

    override suspend fun scanBoardingPass(): ScannedBarcode? = suspendCancellableCoroutine { continuation ->
        check(pending == null && boardingRequest == null) { "A QR scan is already active" }
        boardingRequest = continuation
        continuation.invokeOnCancellation {
            activity.runOnUiThread { if (boardingRequest === continuation) boardingRequest = null }
        }
    }

    internal fun completeBoardingScan(request: CancellableContinuation<ScannedBarcode?>, value: ScannedBarcode?) {
        if (boardingRequest !== request) return
        if (value != null && !value.isSupportedBoardingPass()) return
        boardingRequest = null
        if (request.isActive) request.resume(value)
    }
}
