package com.monicapass.kmp.platform

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.exchange.readExchangeBytes
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One outstanding ActivityResult owns its reservation, including after caller cancellation. */
class AndroidPhotoCaptureGateway(private val activity: ComponentActivity) : PhotoCaptureGateway {
    private enum class Phase { PERMISSION, CAMERA, READING }
    private class Request(val continuation: CancellableContinuation<ExchangeFile?>?, var phase: Phase = Phase.PERMISSION) {
        var file: File? = null
        var uri: Uri? = null
        var readJob: Job? = null
        var ownsFile: Boolean = false
    }

    private val files = PhotoCaptureFiles(activity.cacheDir)
    private var pending: Request? = activity.savedStateRegistry.consumeRestoredStateForKey(STATE_KEY)?.let { saved ->
        val phase = Phase.entries.firstOrNull { it.name == saved.getString("phase") }
        if (phase == null || phase == Phase.READING) null else Request(null, phase).apply {
            file = files.restored(saved.getString("file"))
            uri = file?.let { FileProvider.getUriForFile(activity, "${activity.packageName}.photo-capture", it) }
        }
    }
    private val cameraLauncher = activity.activityResultRegistry.register("monica-photo-camera", activity, ActivityResultContracts.TakePicture()) cameraResult@ { success ->
        val request = pending?.takeIf { it.phase == Phase.CAMERA } ?: return@cameraResult
        val continuation = request.continuation
        if (!success || continuation == null || !continuation.isActive) {
            finish(request, null)
        } else {
            request.phase = Phase.READING
            request.readJob = activity.lifecycleScope.launch {
                var bytes: ByteArray? = null
                var delivered = false
                try {
                    withContext(Dispatchers.IO) {
                        val file = request.file ?: throw IOException("Captured photo is unavailable")
                        if (!file.isFile || file.length() == 0L) throw IOException("Captured photo is empty")
                        if (file.length() > PHOTO_MAX_BYTES) throw IOException("Captured photo exceeds 32 MB")
                        bytes = file.inputStream().use { it.readExchangeBytes(PHOTO_MAX_BYTES) }
                    }
                    ensureActive()
                    if (pending === request && continuation.isActive) {
                        continuation.resume(ExchangeFile("photo.jpg", checkNotNull(bytes)), onCancellation = { _, value, _ ->
                            value?.bytes?.fill(0)
                        })
                        delivered = true
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                } finally {
                    if (!delivered) bytes?.fill(0)
                    cleanup(request)
                    if (pending === request) pending = null
                }
            }
        }
    }
    private val permissionLauncher = activity.activityResultRegistry.register("monica-photo-permission", activity, ActivityResultContracts.RequestPermission()) permissionResult@ { granted ->
        val request = pending?.takeIf { it.phase == Phase.PERMISSION } ?: return@permissionResult
        when {
            request.continuation?.isActive != true -> finish(request, null)
            granted -> launchCamera(request)
            else -> finish(request, IOException("Camera permission is required"))
        }
    }

    init {
        activity.savedStateRegistry.registerSavedStateProvider(STATE_KEY) {
            Bundle().apply { pending?.let { request ->
                putString("phase", request.phase.name)
                putString("file", request.file?.name)
            } }
        }
        // A restored request is intentionally abandoned. Its result slot remains occupied
        // until the old camera/permission result returns, so it cannot complete a new draft.
        pending?.let(::cleanup)
        activity.lifecycleScope.launch(Dispatchers.IO) { runCatching { files.removeOrphans() } }
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                pending?.let { request ->
                    request.continuation?.cancel()
                    request.readJob?.cancel()
                    cleanup(request)
                }
                pending = null
            }
        })
    }

    override val isAvailable: Boolean
        get() = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) &&
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(activity.packageManager) != null

    override suspend fun capture(): ExchangeFile? = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            check(pending == null) { "Another photo capture is active" }
            check(isAvailable) { "No camera application is available" }
            val request = Request(continuation)
            pending = request
            continuation.invokeOnCancellation {
                activity.runOnUiThread {
                    request.readJob?.cancel()
                    // Revoke access and remove only this capture. Keep its result slot reserved.
                    cleanup(request)
                }
            }
            if (!continuation.isActive) {
                finish(request, null)
            } else if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                launchCamera(request)
            } else {
                try { permissionLauncher.launch(Manifest.permission.CAMERA) }
                catch (failure: Exception) { finish(request, failure) }
            }
        }
    }

    private fun launchCamera(request: Request) {
        if (pending !== request || request.continuation?.isActive != true) {
            finish(request, null)
            return
        }
        try {
            val file = files.create()
            request.file = file
            request.ownsFile = true
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.photo-capture", file)
            request.uri = uri
            request.phase = Phase.CAMERA
            cameraLauncher.launch(uri)
        } catch (failure: Exception) { finish(request, failure) }
    }

    private fun finish(request: Request, failure: Exception?) {
        cleanup(request)
        if (pending === request) pending = null
        val continuation = request.continuation
        if (continuation?.isActive == true) {
            if (failure == null) continuation.resume(null)
            else continuation.resumeWithException(failure)
        }
    }

    private fun cleanup(request: Request) {
        request.uri?.let { uri -> runCatching {
            activity.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } }
        request.file?.let { file -> runCatching {
            if (request.ownsFile) files.release(file) else files.discardOrphan(file)
        } }
    }

    private companion object { const val STATE_KEY = "monica-photo-capture" }
}
