package com.monicapass.kmp.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCardCropGeometry
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.platform.encodeImportedPhoto
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.*

/** One child editor's resources; closing it never discards another draft owned by its parent. */
internal class EmbeddedWalletDraftSession(
    val ownerId: String,
    val generation: Long,
    private val uiGeneration: Long,
    private val vault: SecureVaultService,
    private val scope: CoroutineScope,
    private val current: () -> Boolean,
    private val now: () -> Long,
    private val openFile: suspend (Boolean) -> ExchangeFile?,
    private val openPhoto: suspend (Boolean) -> PhotoImportSelection?,
    private val readExisting: suspend (String) -> ByteArray?,
    private val saveFile: (suspend (ExchangeSaveRequest) -> Unit)? = null,
) {
    private var closed = false
    private val created = linkedSetOf<String>()
    private var pendingImports by mutableIntStateOf(0)
    val busy: Boolean get() = pendingImports > 0
    var failed by mutableStateOf(false)
        private set
    val isCurrent: Boolean get() = !closed && current() && vault.sessionGeneration == generation

    suspend fun read(id: String): ByteArray? {
        if (!isCurrent) return null
        val bytes = try { if (id in created) vault.readPasswordDraftAttachment(ownerId, id) else readExisting(id) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        return if (isCurrent) bytes else { bytes?.fill(0); null }
    }

    suspend fun export(file: VaultAttachment) {
        val save = saveFile ?: return
        val bytes = read(file.id) ?: error("Attachment is unavailable")
        try {
            if (!isCurrent) return
            val name = file.fileName.substringAfterLast('/').substringAfterLast('\\')
                .filterNot { it.code < 32 }.take(200).ifBlank { "attachment" }
            save(ExchangeSaveRequest(name, bytes, file.mimeType))
        } finally { bytes.fill(0) }
    }

    suspend fun pick(imageOnly: Boolean): VaultAttachment? {
        if (!isCurrent) return null
        pendingImports++
        failed = false
        return try {
            val file = openFile(imageOnly) ?: return null
            try {
                if (!isCurrent) return null
                require(file.bytes.size <= MAX_BYTES) { "Attachment exceeds 32 MB" }
                val type = mimeType(file.displayName)
                if (imageOnly) require(type in setOf("image/png", "image/jpeg", "image/webp")) { "Unsupported image format" }
                store(file.bytes, file.displayName, type, null)
            } finally { file.bytes.fill(0) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { if (isCurrent) failed = true; null }
        finally { pendingImports-- }
    }

    suspend fun preparePhoto(camera: Boolean): PhotoImportSelection? {
        if (!isCurrent) return null
        pendingImports++
        return try {
            val selection = openPhoto(camera) ?: return null
            selection.takeIf { isCurrent && it.ownerId == ownerId && it.vaultGeneration == generation && it.uiGeneration == uiGeneration }
        } finally { pendingImports-- }
    }

    suspend fun confirmPhoto(selection: PhotoImportSelection, quality: Int,
        crop: VaultCardCropGeometry?, role: String?): VaultAttachment? {
        if (!isCurrent || selection.ownerId != ownerId || selection.vaultGeneration != generation ||
            selection.uiGeneration != uiGeneration || selection.used || selection.confirming) return null
        require(role == null || role == VaultAttachment.PHOTO_FRONT || role == VaultAttachment.PHOTO_BACK)
        selection.confirming = true
        pendingImports++
        return try {
            val bytes = encodeImportedPhoto(selection.photo, quality, crop)
            try { store(bytes, selection.fileName, "image/jpeg", role)?.also { selection.used = true } }
            finally { bytes.fill(0) }
        } finally { selection.confirming = false; pendingImports-- }
    }

    private suspend fun store(bytes: ByteArray, name: String, mime: String, role: String?): VaultAttachment? {
        if (!isCurrent) return null
        var result: VaultAttachment? = null
        try {
            // Assignment remains inside the non-cancellable return boundary, so disposal can
            // account for a blob even if the UI job is cancelled just after the encrypted write.
            withContext(NonCancellable) {
                result = vault.createLocalWalletDraftAttachment(ownerId, generation, bytes, name, mime, role, now())
                created += requireNotNull(result).id
            }
            currentCoroutineContext().ensureActive()
            if (isCurrent) return result
        } catch (failure: Throwable) {
            result?.let { withContext(NonCancellable) { discard(listOf(it.id)) } }
            throw failure
        }
        result?.let { withContext(NonCancellable) { discard(listOf(it.id)) } }
        return null
    }

    /** Retained ids are already synchronously accepted by the parent; every other new blob is retired. */
    fun finish(retainedIds: Set<String>) {
        if (closed) return
        closed = true
        val discarded = created.filterNot { it in retainedIds }
        scope.launch(NonCancellable) { discard(discarded) }
    }

    fun cancel() = finish(emptySet())

    private suspend fun discard(ids: List<String>) {
        vault.discardLocalWalletAttachmentDrafts(ownerId, generation, ids)
        created.removeAll(ids.toSet())
    }

    private companion object {
        const val MAX_BYTES = 32 * 1024 * 1024
        fun mimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "txt" -> "text/plain"; "json" -> "application/json"; "csv" -> "text/csv"; "pdf" -> "application/pdf"
            "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"
            else -> "application/octet-stream"
        }
    }
}
