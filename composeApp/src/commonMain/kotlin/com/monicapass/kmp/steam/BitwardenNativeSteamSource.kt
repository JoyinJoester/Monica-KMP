package com.monicapass.kmp.steam

import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.exchange.SteamMaFilePayload
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.providers.bitwarden.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Android's external maFile contract. A pending or ambiguous marker is never ready. */
object BitwardenSteamPayload {
    const val MAX_BYTES = 1024 * 1024
    fun readable(cipher: BitwardenVaultCipher): Boolean = marked(cipher) && cipher.reprompt == 0 &&
        (cipher.readOnlyReason == null || cipher.readOnlyReason == BitwardenVaultReadOnlyReason.SERVER_READ_ONLY)
    fun protectedReadable(cipher: BitwardenVaultCipher): Boolean = marked(cipher) && cipher.reprompt == 1 &&
        cipher.readOnlyReason == BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED
    private fun marked(cipher: BitwardenVaultCipher): Boolean {
        val markers = cipher.customFields.filter { it.name.trim().equals("Monica.Type", true) }
        return markers.size == 1 && markers.single().type == 0 && markers.single().linkedId == null &&
            markers.single().value.trim().equals("steam_mafile_v1", true) && cipher.deletedDate == null &&
            cipher.type in 1..2
    }
    internal fun candidates(cipher: BitwardenVaultCipher): List<BitwardenVaultAttachment> {
        require(cipher.attachments.size <= 16 && cipher.attachments.map { it.id }.distinct().size == cipher.attachments.size)
        val named = cipher.attachments.filter { it.fileName.trim().endsWith(".mafile", true) }
        // Never silently choose one of multiple named authenticators.
        require(named.size <= 1)
        return named.ifEmpty { cipher.attachments }
    }
}

/** Process-only source. Writes require an exact provider-owned encrypted replacement journal. */
class BitwardenNativeSteamSource(override val key: String, override val name: String,
    private val service: BitwardenVaultService, private val initial: BitwardenVaultView,
    private val eligible: (BitwardenVaultView) -> Boolean,
    private val onSynced: suspend (BitwardenVaultView) -> Unit,
    private val writer: (suspend (BitwardenVaultView, BitwardenVaultCipher, String, String, SteamAuthenticatedSession) -> Unit)? = null) : NativeSteamSource {
    private val mutex = Mutex()
    private var bound: BitwardenVaultView? = null
    private var retired = false
    private val selectedAttachments = mutableMapOf<NativeSteamAccount, String>()
    override val current get() = !retired && safe(bound ?: initial) && eligible(bound ?: initial)
    override val requiresSessionReview get() = writer != null
    private fun safe(view: BitwardenVaultView) = view.account.providerIdentity() == initial.account.providerIdentity() &&
        view.account.vaultKeyBase64 == initial.account.vaultKeyBase64 &&
        view.account.deviceIdentifier == initial.account.deviceIdentifier &&
        !view.account.requiresReauthentication && !view.account.requiresReconciliation &&
        view.account.securityOperationId == null && !view.account.serverDeleted
    private fun guard() {
        if (!current) throw BitwardenVaultException(BitwardenVaultError.LOCKED)
    }
    private suspend fun sync(expected: BitwardenVaultView, first: Boolean): BitwardenVaultView {
        guard(); currentCoroutineContext().ensureActive()
        val next = service.sync(expected.account)
        guard(); currentCoroutineContext().ensureActive()
        if (!safe(next)) throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
        if (!first && next.snapshot.encryptedSyncJson != expected.snapshot.encryptedSyncJson)
            throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
        onSynced(next)
        currentCoroutineContext().ensureActive()
        bound = next
        guard()
        return next
    }
    private suspend fun read(view: BitwardenVaultView, cipher: BitwardenVaultCipher): Pair<String, SteamMaFilePayload> {
        var result: Pair<String, SteamMaFilePayload>? = null
        var total = 0L
        val candidates = BitwardenSteamPayload.candidates(cipher)
        require(candidates.isNotEmpty())
        val named = candidates.singleOrNull()?.fileName?.trim()?.endsWith(".mafile", true) == true
        for (attachment in candidates) {
            guard(); currentCoroutineContext().ensureActive()
            require(attachment.sizeBytes in 1..(BitwardenSteamPayload.MAX_BYTES.toLong() + 65))
            total += attachment.sizeBytes; require(total <= 8 * 1024 * 1024)
            val bytes = service.downloadAttachmentBounded(view.account, cipher.id, attachment.id, BitwardenSteamPayload.MAX_BYTES)
            try {
                guard(); currentCoroutineContext().ensureActive()
                require(bytes.size in 1..BitwardenSteamPayload.MAX_BYTES)
                val payload = try {
                    // Legacy encrypted filenames still use the same content parser.
                    requireUnambiguousSteamJson(bytes.decodeToString(throwOnInvalidSequence = true))
                    SteamMaFileParser.parse(bytes, if (named) attachment.fileName else "source.maFile")
                } catch (failure: Exception) {
                    if (named) throw BitwardenVaultException(BitwardenVaultError.INVALID_RESPONSE) else continue
                }
                require(result == null) { "Ambiguous Steam attachments" }
                result = attachment.id to payload
            } finally { bytes.fill(0) }
        }
        return result ?: throw BitwardenVaultException(BitwardenVaultError.INVALID_RESPONSE)
    }
    override suspend fun accounts(): List<NativeSteamAccount> = mutex.withLock {
        require(bound == null) { "Reload requires a new source lease" }
        val view = sync(initial, true)
        require(view.ciphers.size <= 5000 && view.ciphers.map { it.id }.distinct().size == view.ciphers.size)
        val readable = view.ciphers.filter(BitwardenSteamPayload::readable)
        require(readable.sumOf { cipher -> BitwardenSteamPayload.candidates(cipher).sumOf { it.sizeBytes.coerceAtLeast(0) } } <= 8 * 1024 * 1024)
        val accounts = mutableListOf<NativeSteamAccount>(); var total = 0L
        for (cipher in readable) {
            val (attachmentId, payload) = read(view, cipher)
            total += payload.rawJson.encodeToByteArray().size; require(total <= 8 * 1024 * 1024)
            val writable = writer != null && cipher.readOnlyReason == null &&
                BitwardenSteamPayload.candidates(cipher).size == 1 && cipher.revisionDate.isNotBlank()
            val account = NativeSteamAccount(this, cipher.id, payload, cipher, writable)
            accounts += account
            selectedAttachments[account] = attachmentId
            require(accounts.size <= 1000)
        }
        // No publication until a second server read proves the attachment context stayed unchanged.
        sync(view, false); guard()
        accounts
    }
    override suspend fun validateCurrent(): Unit = mutex.withLock {
        sync(requireNotNull(bound), false); Unit
    }
    override suspend fun validate(account: NativeSteamAccount): Unit = mutex.withLock { validateAccount(account) }
    private suspend fun validateAccount(account: NativeSteamAccount) {
        guard(); require(account.owner === this && account in selectedAttachments)
        val view = sync(requireNotNull(bound), false)
        val cipher = view.ciphers.singleOrNull { it.id == account.entryId }
            ?: throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
        if (!BitwardenSteamPayload.readable(cipher) || cipher != account.original ||
            read(view, cipher) != (selectedAttachments.getValue(account) to account.payload))
            throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
        sync(view, false); guard()
    }
    override suspend fun saveSession(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession) = update(account, authenticated, false)
    override suspend fun completeIdentity(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession) = update(account, authenticated, true)
    private suspend fun update(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession, completingIdentity: Boolean): Unit = mutex.withLock {
        val write = writer ?: throw BitwardenVaultException(BitwardenVaultError.READ_ONLY)
        require(account.writable)
        // Validate both the complete native document and the selected original payload before ownership transfer.
        validateAccount(account)
        val bytes = if (completingIdentity) SteamMaFileSessionUpdate.completeIdentity(account.payload, authenticated, BitwardenSteamPayload.MAX_BYTES)
            else SteamMaFileSessionUpdate.encode(account.payload, authenticated, BitwardenSteamPayload.MAX_BYTES)
        bytes.fill(0)
        guard(); currentCoroutineContext().ensureActive()
        try {
            write(requireNotNull(bound), account.original as BitwardenVaultCipher, selectedAttachments.getValue(account), account.payload.rawJson, authenticated)
        } finally {
            // Any submitted/failed write requires a fresh authoritative source; never reuse this projection.
            retired = true; selectedAttachments.clear()
        }
    }
}
