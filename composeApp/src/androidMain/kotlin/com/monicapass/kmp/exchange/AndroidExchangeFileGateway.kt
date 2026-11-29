package com.monicapass.kmp.exchange

import android.net.Uri
import android.content.Context
import android.content.Intent
import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContract
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class AndroidExchangeFileGateway(
    private val activity: ComponentActivity,
) : ExchangeFileGateway {
    private data class PendingOpen(
        val types: List<ExchangeFileType>,
        val maxBytes: Int?,
        val continuation: CancellableContinuation<ExchangeFile?>,
        var readJob: Job? = null,
    )

    private data class PendingSave(
        val continuation: CancellableContinuation<Uri?>,
    )

    private data class SaveTarget(val name: String, val mimeType: String)

    private var pendingOpen: PendingOpen? = null
    private var pendingSave: PendingSave? = null
    val isSelectionPending get() = pendingOpen != null || pendingSave != null
    val hasActiveSelection get() = pendingOpen?.continuation?.isActive == true || pendingSave?.continuation?.isActive == true

    private val openLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pending = pendingOpen ?: return@registerForActivityResult
        pendingOpen = null
        if (!pending.continuation.isActive) return@registerForActivityResult
        if (uri == null) {
            pending.continuation.resume(null)
        } else {
            pending.readJob = activity.lifecycleScope.launch(Dispatchers.IO) {
                var loaded: ByteArray? = null
                var delivered = false
                try {
                    currentCoroutineContext().ensureActive()
                    val file = readSelectedFile(uri, pending.types, pending.maxBytes)
                    val bytes = file.bytes
                    loaded = bytes
                    withContext(Dispatchers.Main.immediate) {
                        if (pending.continuation.isActive) {
                            pending.continuation.resume(file, onCancellation = { _, value, _ ->
                                value?.bytes?.fill(0)
                            })
                            delivered = true
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    val message = localizedExchangeReadError(failure)
                    withContext(Dispatchers.Main.immediate) {
                        if (pending.continuation.isActive) pending.continuation.resumeWithException(IOException(message, failure))
                    }
                } finally {
                    if (!delivered) loaded?.fill(0)
                }
            }
        }
    }

    internal suspend fun readSelectedFile(uri: Uri, types: List<ExchangeFileType>, maxBytes: Int?): ExchangeFile {
        var loaded: ByteArray? = null
        try { return withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            val metadata = activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    (if (index >= 0) cursor.getString(index) else null) to
                        (if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null)
                } else null
            }
            val name = metadata?.first ?: uri.lastPathSegment ?: "import"
            val limit = ExchangeReadLimits.forSelection(types, name, maxBytes)
            if ((metadata?.second ?: 0L) > limit.toLong()) {
                throw ExchangeFileTooLargeException(limit)
            }
            currentCoroutineContext().ensureActive()
            val bytes = activity.contentResolver.openInputStream(uri)?.use { input ->
                input.readExchangeBytes(limit)
            } ?: throw IOException("Selected content is unavailable")
            loaded = bytes
            // MIME is optional metadata. A provider failure cannot invalidate bytes
            // already read under the bounded content permission checks.
            val mime = try { activity.contentResolver.getType(uri) } catch (_: Exception) { null }
            currentCoroutineContext().ensureActive()
            ExchangeFile(name, bytes, mime)
        } } catch (failure: Throwable) { loaded?.fill(0); throw failure }
    }

    private val saveLauncher = activity.registerForActivityResult(object : ActivityResultContract<SaveTarget, Uri?>() {
        override fun createIntent(context: Context, input: SaveTarget): Intent =
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(input.mimeType).putExtra(Intent.EXTRA_TITLE, input.name)

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
            if (resultCode == Activity.RESULT_OK) intent?.data else null
    }) { uri ->
        val pending = pendingSave ?: return@registerForActivityResult
        pendingSave = null
        if (!pending.continuation.isActive) return@registerForActivityResult
        pending.continuation.resume(uri)
    }

    override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? =
        launchOpen(types, null)

    override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile? {
        require(maxBytes > 0) { "Maximum file size must be positive" }
        return launchOpen(types, maxBytes)
    }

    private suspend fun launchOpen(types: List<ExchangeFileType>, maxBytes: Int?): ExchangeFile? =
        withContext(Dispatchers.Main.immediate) { suspendCancellableCoroutine { continuation ->
            check(pendingOpen == null && pendingSave == null) { "Another file operation is active" }
            val pending = PendingOpen(types, maxBytes, continuation)
            pendingOpen = pending
            continuation.invokeOnCancellation {
                activity.runOnUiThread {
                    // Keep the picker reservation until its result returns. Otherwise an old
                    // ActivityResult could be mistaken for a subsequent request's selection.
                    pending.readJob?.cancel()
                }
            }
            if (!continuation.isActive) {
                if (pendingOpen === pending) pendingOpen = null
                return@suspendCancellableCoroutine
            }
            val mimeTypes = types.flatMap(ExchangeFileType::mimeTypes).distinct()
            try {
                openLauncher.launch(mimeTypes.ifEmpty { listOf("*/*") }.toTypedArray())
            } catch (failure: Exception) {
                if (pendingOpen === pending) pendingOpen = null
                continuation.resumeWithException(failure)
            }
        } }

    override suspend fun save(request: ExchangeSaveRequest): String? {
        val uri = chooseSaveTarget(SaveTarget(request.suggestedName, request.mimeType)) ?: return null
        // The caller owns these bytes. Structured IO completes before its finally can wipe them.
        writeExchangeBytes(request.bytes) {
            activity.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot write selected file")
        }
        return uri.toString()
    }

    private suspend fun chooseSaveTarget(target: SaveTarget): Uri? =
        withContext(Dispatchers.Main.immediate) { suspendCancellableCoroutine { continuation ->
            check(pendingOpen == null && pendingSave == null) { "Another file operation is active" }
            val pending = PendingSave(continuation)
            pendingSave = pending
            // A cancelled caller still owns this outstanding ActivityResult until it returns.
            if (!continuation.isActive) {
                if (pendingSave === pending) pendingSave = null
                return@suspendCancellableCoroutine
            }
            try {
                saveLauncher.launch(target)
            } catch (failure: Exception) {
                if (pendingSave === pending) pendingSave = null
                continuation.resumeWithException(failure)
            }
        } }

}
