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
    private data class PendingSave(
        val request: ExchangeSaveRequest,
        val continuation: CancellableContinuation<String?>,
    )

    private var pendingOpen: CancellableContinuation<ExchangeFile?>? = null
    private var pendingSave: PendingSave? = null

    private val openLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val continuation = pendingOpen ?: return@registerForActivityResult
        pendingOpen = null
        if (uri == null) {
            continuation.resume(null)
        } else {
            activity.lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    val name = activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
                    } ?: uri.lastPathSegment ?: "import"
                    val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Cannot read selected file")
                    ExchangeFile(name, bytes)
                }.onSuccess(continuation::resume).onFailure(continuation::resumeWithException)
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
        suspendCancellableCoroutine { continuation ->
            check(pendingOpen == null && pendingSave == null) { "Another file operation is active" }
            pendingOpen = continuation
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
