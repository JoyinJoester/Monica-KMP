package com.monicapass.kmp.passkey

import java.security.MessageDigest

/** Process-local identity for a future provider PendingIntent; contains no records or keys.
 * The adapter must cancel on CancellationSignal/background/destruction and re-resolve
 * the system caller before claiming. A matching JSON extra alone never proves a caller. */
internal class AndroidCredentialRequestLease(
    val caller: AndroidCallerIdentity,
    val site: PasskeySite,
    val kind: PasskeyOperationKind,
    requestJson: String,
    clientDataHash: ByteArray?,
    private val sessionGeneration: Long,
    timeoutMillis: Long,
    val selectedRecordId: String? = null,
    private val currentGeneration: () -> Long,
    private val monotonicNanos: () -> Long = System::nanoTime,
) {
    val id: String = PasskeyWebAuthn.base64Url(PasskeyWebAuthn.randomCredentialId())
    private val monitor = Any()
    private val received = monotonicNanos()
    private val duration = timeoutMillis.also { require(it in 1..120_000) } * 1_000_000L
    private val optionDigest = digest(requestJson)
    private val hash = clientDataHash?.copyOf()?.also { require(it.size == 32) { "Invalid client data hash" } }
    private var state = State.OFFERED
    private enum class State { OFFERED, CLAIMED, COMPLETE, CANCELLED }

    init {
        require(site.rpId == (if (kind == PasskeyOperationKind.CREATE) PasskeyWebAuthn.parseRegistration(requestJson).rpId
            else PasskeyWebAuthn.parseAssertion(requestJson).rpId)) { "Request RP differs from verified site" }
        require(kind != PasskeyOperationKind.CREATE || selectedRecordId == null)
        require(selectedRecordId == null || selectedRecordId.length in 1..128)
    }

    fun claim(verifiedCaller: AndroidCallerIdentity, verifiedSite: PasskeySite, operation: PasskeyOperationKind,
              actualRequestJson: String, actualClientDataHash: ByteArray?, recordId: String?): Boolean = synchronized(monitor) {
        if (!currentLocked() || state != State.OFFERED) return@synchronized false
        val matching = runCatching { caller.key == verifiedCaller.key && site == verifiedSite && kind == operation &&
            selectedRecordId == recordId && MessageDigest.isEqual(optionDigest, digest(actualRequestJson)) &&
            (if (hash == null) actualClientDataHash == null else actualClientDataHash != null && MessageDigest.isEqual(hash, actualClientDataHash)) }.getOrDefault(false)
        if (!matching) { cancelLocked(); return@synchronized false }
        state = State.CLAIMED
        true
    }

    fun matchesOption(requestJson: String, clientDataHash: ByteArray?): Boolean = synchronized(monitor) {
        currentLocked() && runCatching {
            MessageDigest.isEqual(optionDigest, digest(requestJson)) &&
                (if (hash == null) clientDataHash == null else clientDataHash != null && MessageDigest.isEqual(hash, clientDataHash))
        }.getOrDefault(false)
    }

    fun isCurrent(): Boolean = synchronized(monitor) { currentLocked() }
    fun cancel() = synchronized(monitor) { cancelLocked() }

    /** Callback must be short. Cancel and publication share a single linearization point. */
    fun publish(action: () -> Unit): Boolean = synchronized(monitor) {
        if (!currentLocked() || state != State.CLAIMED) return@synchronized false
        state = State.COMPLETE
        hash?.fill(0)
        action()
        true
    }

    private fun currentLocked(): Boolean {
        if (state == State.COMPLETE || state == State.CANCELLED) return false
        if (monotonicNanos() - received !in 0 until duration || currentGeneration() != sessionGeneration) cancelLocked()
        return state != State.CANCELLED
    }
    private fun cancelLocked() { state = State.CANCELLED; hash?.fill(0) }
    private fun digest(value: String): ByteArray {
        require(value.length in 1..BrowserCredentialRequestDecoder.MAX_REQUEST_BYTES)
        val bytes = value.toByteArray(Charsets.UTF_8)
        return try {
            require(bytes.size <= BrowserCredentialRequestDecoder.MAX_REQUEST_BYTES)
            MessageDigest.getInstance("SHA-256").digest(bytes)
        } finally { bytes.fill(0) }
    }
    override fun toString() = "AndroidCredentialRequestLease(<opaque>)"
}
