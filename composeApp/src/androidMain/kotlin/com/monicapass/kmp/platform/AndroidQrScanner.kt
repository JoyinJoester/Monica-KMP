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
    internal var embeddedRequest by mutableStateOf<CancellableContinuation<ScannedBarcode?>?>(null)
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
        check(pending == null && embeddedRequest == null) { "A QR scan is already active" }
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

    // A separate capture activity would background the app and revoke the active handshake.
    internal var rtcScan = false
        private set
    override suspend fun scanRtcCode() = embeddedScan(rtc = true)?.rawValue
    override suspend fun scanBoardingPass() = embeddedScan(rtc = false)

    internal fun accepts(value: ScannedBarcode) = if (rtcScan) {
        value.format == "QR_CODE" && value.rawValue.startsWith("MRTC1:") && value.rawValue.length <= 32768
    } else value.isSupportedBoardingPass()

    private suspend fun embeddedScan(rtc: Boolean): ScannedBarcode? = suspendCancellableCoroutine { continuation ->
        check(pending == null && embeddedRequest == null) { "A QR scan is already active" }
        rtcScan = rtc
        embeddedRequest = continuation
        continuation.invokeOnCancellation {
            activity.runOnUiThread { if (embeddedRequest === continuation) embeddedRequest = null }
        }
    }

    internal fun completeEmbeddedScan(request: CancellableContinuation<ScannedBarcode?>, value: ScannedBarcode?) {
        if (embeddedRequest !== request) return
        if (value != null && !accepts(value)) return
        embeddedRequest = null
        if (request.isActive) request.resume(value)
    }
}
