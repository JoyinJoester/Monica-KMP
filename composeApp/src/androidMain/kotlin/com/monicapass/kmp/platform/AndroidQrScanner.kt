package com.monicapass.kmp.platform

import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AndroidQrScanner(
    private val activity: ComponentActivity,
) : QrScanner {
    private var pending: CancellableContinuation<String?>? = null
    private val launcher = activity.registerForActivityResult(ScanContract()) { result ->
        val continuation = pending ?: return@registerForActivityResult
        pending = null
        if (continuation.isActive) continuation.resume(result.contents)
    }

    override val isAvailable: Boolean
        get() = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    override suspend fun scan(): String? = suspendCancellableCoroutine { continuation ->
        check(pending == null) { "A QR scan is already active" }
        pending = continuation
        continuation.invokeOnCancellation { if (pending === continuation) pending = null }
        launcher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES)
                .setPrompt("扫描 OTP、Wi-Fi 或条码")
                .setBeepEnabled(false)
                .setOrientationLocked(false),
        )
    }
}
