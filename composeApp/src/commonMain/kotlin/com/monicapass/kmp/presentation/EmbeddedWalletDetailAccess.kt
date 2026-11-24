package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.*

internal data class EmbeddedWalletDetailAsset(
    val requirement: EmbeddedWalletAssetRequirement,
    val displayName: String,
    val mimeType: String,
)

/** A revocable read capability for one exact password revision, never a synthetic wallet owner. */
internal class EmbeddedWalletDetailAccess(
    private val parent: VaultEntry,
    assets: List<EmbeddedWalletDetailAsset>,
    private val generation: Long,
    private val vault: SecureVaultService,
    private val current: () -> Boolean,
    private val saveFile: suspend (ExchangeSaveRequest) -> Unit,
    private val expectedProjectMembers: List<VaultEntry>? = null,
) {
    private var closed = false
    private val byId = assets.associateBy { resolveEmbeddedWalletAttachment(it.requirement, parent.attachments).id }
    init { require(byId.size == assets.size) { "Ambiguous embedded attachment identity" } }
    val isCurrent: Boolean get() = !closed && vault.sessionGeneration == generation && current()

    suspend fun read(id: String): ByteArray? {
        if (!isCurrent) return null
        val asset = byId[id] ?: return null
        var bytes: ByteArray? = null
        try {
            // Capture inside the return boundary so cancellation cannot abandon plaintext.
            withContext(NonCancellable) {
                bytes = vault.readEmbeddedWalletAttachment(parent, asset.requirement, generation, expectedProjectMembers)
            }
            currentCoroutineContext().ensureActive()
            if (!isCurrent) { bytes?.fill(0); return null }
            return bytes
        } catch (failure: Throwable) {
            bytes?.fill(0)
            throw failure
        }
    }

    suspend fun export(id: String) {
        val asset = byId[id] ?: return
        val bytes = read(id) ?: return
        try {
            currentCoroutineContext().ensureActive()
            if (!isCurrent) return
            val name = asset.displayName.substringAfterLast('/').substringAfterLast('\\')
                .filterNot { it.code < 32 }.take(200).ifBlank { "attachment" }
            saveFile(ExchangeSaveRequest(name, bytes, asset.mimeType.ifBlank { "application/octet-stream" }))
        } finally { bytes.fill(0) }
    }

    fun close() { closed = true }
}
