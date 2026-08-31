package com.monicapass.kmp.exchange

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class AndroidExchangeFileGateway(
    private val activity: ComponentActivity,
) : ExchangeFileGateway {
    private data class PendingOpen(
        val maxBytes: Int?,
        val continuation: CancellableContinuation<ExchangeFile?>,
    )

    private data class PendingSave(
        val request: ExchangeSaveRequest,
        val continuation: CancellableContinuation<String?>,
    )

    private var pendingOpen: PendingOpen? = null
    private var pendingSave: PendingSave? = null

    private val openLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pending = pendingOpen ?: return@registerForActivityResult
        pendingOpen = null
        if (uri == null) {
            pending.continuation.resume(null)
        } else {
            activity.lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    val metadata = activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            (if (index >= 0) cursor.getString(index) else null) to
                                (if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null)
                        } else null
                    }
                    val name = metadata?.first ?: uri.lastPathSegment ?: "import"
                    pending.maxBytes?.let { max ->
                        metadata?.second?.let { size ->
                            require(size <= max.toLong()) { "Selected file exceeds the ${max / (1024 * 1024)} MiB limit" }
                        }
                    }
                    val bytes = activity.contentResolver.openInputStream(uri)?.use { input ->
                        pending.maxBytes?.let { max -> input.readBytesBounded(max) } ?: input.readBytes()
                    }
                        ?: error("Cannot read selected file")
                    ExchangeFile(name, bytes)
                }.onSuccess(pending.continuation::resume).onFailure(pending.continuation::resumeWithException)
            }
        }
    }

    private val saveLauncher = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val pending = pendingSave ?: return@registerForActivityResult
        pendingSave = null
        if (uri == null) {
            pending.continuation.resume(null)
        } else {
            write(uri, pending)
        }
    }

    override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? =
        launchOpen(types, null)

    override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile? {
        require(maxBytes > 0) { "Maximum file size must be positive" }
        return launchOpen(types, maxBytes)
    }

    private suspend fun launchOpen(types: List<ExchangeFileType>, maxBytes: Int?): ExchangeFile? =
        suspendCancellableCoroutine { continuation ->
            check(pendingOpen == null && pendingSave == null) { "Another file operation is active" }
            pendingOpen = PendingOpen(maxBytes, continuation)
            continuation.invokeOnCancellation { pendingOpen = null }
            val mimeTypes = types.flatMap(ExchangeFileType::mimeTypes).distinct()
            openLauncher.launch(if (mimeTypes.size == 1) arrayOf(mimeTypes.single()) else arrayOf("*/*"))
        }

    override suspend fun save(request: ExchangeSaveRequest): String? =
        suspendCancellableCoroutine { continuation ->
            check(pendingOpen == null && pendingSave == null) { "Another file operation is active" }
            pendingSave = PendingSave(request, continuation)
            continuation.invokeOnCancellation { pendingSave = null }
            saveLauncher.launch(request.suggestedName)
        }

    private fun write(uri: Uri, pending: PendingSave) {
        activity.lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                activity.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                    output.write(pending.request.bytes)
                    output.flush()
                } ?: error("Cannot write selected file")
                uri.toString()
            }.onSuccess(pending.continuation::resume).onFailure(pending.continuation::resumeWithException)
        }
    }
}

private fun java.io.InputStream.readBytesBounded(maxBytes: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        require(total <= maxBytes) { "Selected file exceeds the ${maxBytes / (1024 * 1024)} MiB limit" }
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
