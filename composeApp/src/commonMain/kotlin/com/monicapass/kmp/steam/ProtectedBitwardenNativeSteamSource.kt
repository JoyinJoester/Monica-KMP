package com.monicapass.kmp.steam

import com.monicapass.kmp.providers.bitwarden.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An independent password grants one bounded online source; saving always needs a new password. */
class ProtectedBitwardenNativeSteamSource(override val key: String, override val name: String,
    private val lease: BitwardenProtectedSteamLease, private val eligible: () -> Boolean,
    private val writer: (suspend (BitwardenProtectedSteamMaterial, SteamAuthenticatedSession, String) -> Unit)? = null) : NativeSteamSource {
    private val mutex = Mutex()
    private var selected: NativeSteamAccount? = null
    override val current get() = lease.current && eligible()
    override val requiresSessionReview = true
    override val requiresSessionPassword = true
    override val expiresAtEpochMillis get() = lease.expiresAtEpochMillis
    override fun close() { selected = null; lease.close() }
    private fun guard() { if (!current) { close(); throw BitwardenVaultException(BitwardenVaultError.LOCKED) } }
    override suspend fun accounts(): List<NativeSteamAccount> = mutex.withLock {
        guard(); require(selected == null); lease.validate(); guard()
        val material = lease.material()
        val writable = writer != null && material.cipher.protectedEditable && material.cipher.revisionDate.isNotBlank() &&
            BitwardenSteamPayload.candidates(material.cipher).size == 1
        listOf(NativeSteamAccount(this, material.cipher.id, material.payload, material.cipher, writable).also { selected = it })
    }
    override suspend fun validateCurrent(): Unit = mutex.withLock { guard(); lease.validate(); guard() }
    override suspend fun validate(account: NativeSteamAccount): Unit = mutex.withLock { validateSelected(account) }
    private suspend fun validateSelected(account: NativeSteamAccount) {
        guard(); require(selected === account && account.owner === this)
        lease.validate(); guard(); currentCoroutineContext().ensureActive()
        require(lease.material().payload == account.payload && lease.material().cipher == account.original)
    }
    override suspend fun saveSession(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession): Unit =
        throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
    override suspend fun completeIdentity(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession): Unit =
        throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
    override suspend fun saveSessionAuthorized(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession,
        password: String?, completeIdentity: Boolean): Unit = mutex.withLock {
        require(account.writable)
        if (password.isNullOrBlank()) throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
        val write = writer ?: throw BitwardenVaultException(BitwardenVaultError.READ_ONLY)
        validateSelected(account)
        val preview = if (completeIdentity) SteamMaFileSessionUpdate.completeIdentity(account.payload, authenticated, BitwardenSteamPayload.MAX_BYTES)
            else SteamMaFileSessionUpdate.encode(account.payload, authenticated, BitwardenSteamPayload.MAX_BYTES)
        preview.fill(0)
        try { write(lease.material(), authenticated, password) } finally { close() }
    }
}
