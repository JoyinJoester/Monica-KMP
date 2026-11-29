package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.SavedBitwardenConnection
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.providerIdentity
import kotlin.uuid.Uuid
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/** Access to the snapshot and publication is serialized by the owning workspace. */
@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
internal class BitwardenOutbox(
    private val service: BitwardenVaultService,
    private val connections: () -> ProviderConnections,
    private val persist: suspend (ProviderConnections, Long) -> Unit,
    private val view: () -> BitwardenVaultView?,
    private val publish: (BitwardenVaultView) -> Unit,
) {
    private var authenticated: String? = null
    fun authenticate(account: BitwardenVaultAccount) { authenticated = account.providerIdentity() }
    fun lock() { authenticated = null }

    suspend fun stage(identity: String, draft: BitwardenVaultCipherDraft, revision: String?, closed: Boolean, token: Long) {
        val c = connections()
        val saved = c.bitwarden.singleOrNull { it.account.providerIdentity() == identity } ?: denied()
        val account = saved.account
        if (!service.queuedWritesAvailable || account.securityOperationId != null || account.serverDeleted ||
            account.requiresReconciliation || "bitwarden:$identity" in c.pendingWrites) denied()
        if (draft.reprompt != 0 || draft.type !in 1..5 || draft.name.isBlank() || draft.name.length > 4096 ||
            (draft.id == null) != (revision == null)) denied()
        if (closed && (draft.type != 1 || draft.id != null || draft.folderId != null)) denied()
        if (!closed) {
            val active = view()?.takeIf { it.account.providerIdentity() == identity && it.account.vaultKeyBase64 == account.vaultKeyBase64 } ?: denied()
            draft.id?.let { id ->
                val cipher = active.ciphers.singleOrNull { it.id == id && it.revisionDate == revision } ?: conflict()
                if (!cipher.editable || cipher.reprompt != 0 || cipher.deletedDate != null || cipher.type != draft.type) denied()
                if (c.bitwardenOutbox.any { it.accountIdentity == identity && it.draft.id == id }) conflict()
            }
        }
        val size = draft.name.length.toLong() + draft.notes.length + draft.values.entries.sumOf { it.key.length.toLong() + it.value.length } +
            draft.customFields.orEmpty().sumOf { it.name.length.toLong() + it.value.length } + draft.uris.orEmpty().sumOf { it.uri.length.toLong() }
        if (c.bitwardenOutbox.size >= 64 || size > 256_000 || draft.values.size > 128 || draft.customFields.orEmpty().size > 256 ||
            draft.uris.orEmpty().size > 256) throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
        val item = BitwardenQueuedCipher(Uuid.random().toString(), identity, account.outboxKeyFingerprint(),
            draft, revision, closed || account.requiresReauthentication)
        persist(c.copy(bitwardenOutbox = c.bitwardenOutbox + item), token)
    }

    suspend fun drain(token: Long, manual: Boolean = false) {
        val identity = view()?.account?.providerIdentity() ?: return
        val key = "bitwarden:$identity"
        while (true) {
            val c = connections()
            if (!manual && identity in c.bitwardenManualUpload) return
            val item = c.bitwardenOutbox.firstOrNull { it.accountIdentity == identity } ?: return
            val account = c.bitwarden.singleOrNull { it.account.providerIdentity() == identity }?.account ?: conflict()
            if (account.serverDeleted || account.securityOperationId != null || account.requiresReauthentication ||
                (item.requiresPasswordLogin && authenticated != identity)) return
            if (account.outboxKeyFingerprint() != item.keyFingerprint) conflict()
            if (key in c.pendingBitwardenAccountSecurity || key in c.pendingBitwardenAttachments || key in c.pendingBitwardenSteamReplacements) return
            if (item.wirePatch == null && (key in c.pendingWrites || account.requiresReconciliation) ||
                item.wirePatch != null && key !in c.pendingWrites) return
            val scopeContext = currentCoroutineContext().minusKey(Job)
            val result = if (item.wirePatch != null) service.reconcileQueuedCipher(account, item)
            else try {
                service.submitQueuedCipher(account, item) { wire -> withContext(scopeContext) {
                    val current = connections()
                    if (wire.isBlank() || wire.length > 4_000_000 || key in current.pendingWrites ||
                        current.bitwardenOutbox.singleOrNull { it.operationId == item.operationId } != item) conflict()
                    persist(current.copy(bitwardenOutbox = current.bitwardenOutbox.map { if (it == item) it.copy(wirePatch = wire) else it },
                        pendingWrites = current.pendingWrites + key), token)
                } }
            } catch (failure: BitwardenVaultException) {
                // Only a known rejection from this submission may reset its checkpoint. A crash/unknown stays fenced.
                if (failure.error in setOf(BitwardenVaultError.AUTHENTICATION, BitwardenVaultError.CONFLICT, BitwardenVaultError.READ_ONLY)) {
                    val current = connections()
                    if (current.bitwardenOutbox.singleOrNull { it.operationId == item.operationId }?.wirePatch != null)
                        persist(current.copy(bitwardenOutbox = current.bitwardenOutbox.map { if (it.operationId == item.operationId) item else it },
                            pendingWrites = current.pendingWrites - key), token)
                }
                throw failure
            }
            if (result.account.providerIdentity() != identity || result.account.vaultKeyBase64 != account.vaultKeyBase64 ||
                result.account.requiresReconciliation) conflict()
            val current = connections()
            if (key !in current.pendingWrites || current.bitwardenOutbox.singleOrNull { it.operationId == item.operationId }?.wirePatch == null) conflict()
            persist(current.copy(bitwarden = current.bitwarden.map {
                if (it.account.providerIdentity() == identity) SavedBitwardenConnection(result.account, result.snapshot) else it
            }, bitwardenOutbox = current.bitwardenOutbox.filterNot { it.operationId == item.operationId },
                pendingWrites = current.pendingWrites - key), token)
            publish(result)
        }
    }

    private fun denied(): Nothing = throw BitwardenVaultException(BitwardenVaultError.READ_ONLY)
    private fun conflict(): Nothing = throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
}
