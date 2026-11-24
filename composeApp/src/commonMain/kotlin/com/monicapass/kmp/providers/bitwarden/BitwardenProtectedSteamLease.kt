package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.exchange.SteamMaFilePayload
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One selected authenticator, memory only. A read lease never authorizes a mutation. */
class BitwardenProtectedSteamMaterial internal constructor(val cipher: BitwardenVaultCipher,
    val attachmentId: String, val payload: SteamMaFilePayload) {
    override fun toString() = "BitwardenProtectedSteamMaterial(<redacted>)"
}

class BitwardenProtectedSteamLease internal constructor(material: BitwardenProtectedSteamMaterial,
    val expiresAtEpochMillis: Long, current: () -> Boolean,
    validate: suspend (BitwardenProtectedSteamMaterial) -> Unit) {
    private var material: BitwardenProtectedSteamMaterial? = material
    private var currentCheck: (() -> Boolean)? = current
    private var validator: (suspend (BitwardenProtectedSteamMaterial) -> Unit)? = validate
    val current: Boolean get() {
        if (material == null || currentCheck?.invoke() != true) { close(); return false }
        return true
    }
    fun material(): BitwardenProtectedSteamMaterial {
        if (!current) throw BitwardenVaultException(BitwardenVaultError.LOCKED)
        return material ?: throw BitwardenVaultException(BitwardenVaultError.LOCKED)
    }
    suspend fun validate() {
        val selected = material()
        val check = validator ?: throw BitwardenVaultException(BitwardenVaultError.LOCKED)
        try {
            currentCoroutineContext().ensureActive(); check(selected)
            currentCoroutineContext().ensureActive()
            if (!current || material !== selected) throw BitwardenVaultException(BitwardenVaultError.LOCKED)
        } catch (failure: Throwable) { close(); throw failure }
    }
    fun close() { material = null; currentCheck = null; validator = null }
    override fun toString() = "BitwardenProtectedSteamLease(<redacted>)"
    companion object { const val MAX_DURATION_MILLIS = 120_000L }
}
