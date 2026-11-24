package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import kotlinx.coroutines.*

/** Saved details carry an exact owner revision and a revocable UI/session capability. */
internal class SavedAttachmentDetailAccess(
    attachments: List<VaultAttachment>,
    private val current: () -> Boolean,
    private val readFile: suspend (String) -> ByteArray,
    private val saveFile: suspend (ExchangeSaveRequest) -> Unit,
) {
    private var closed = false
    private val byId = attachments.filterNot { it.isDeleted }.groupBy { it.id }
    val isCurrent: Boolean get() = !closed && current()

    suspend fun read(id: String): ByteArray? {
        if (!isCurrent || byId[id]?.size != 1) return null
        var bytes: ByteArray? = null
        try {
            withContext(NonCancellable) { bytes = readFile(id) }
            currentCoroutineContext().ensureActive()
            if (!isCurrent) { bytes?.fill(0); return null }
            return bytes
        } catch (failure: Throwable) { bytes?.fill(0); throw failure }
    }

    suspend fun export(id: String) {
        val attachment = byId[id]?.singleOrNull() ?: return
        val bytes = read(id) ?: return
        try {
            currentCoroutineContext().ensureActive()
            if (!isCurrent) return
            val name = attachment.fileName.substringAfterLast('/').substringAfterLast('\\')
                .filterNot { it.code < 32 }.take(200).ifBlank { "attachment" }
            saveFile(ExchangeSaveRequest(name, bytes, attachment.mimeType.ifBlank { "application/octet-stream" }))
        } finally { bytes.fill(0) }
    }

    fun close() { closed = true }
}
