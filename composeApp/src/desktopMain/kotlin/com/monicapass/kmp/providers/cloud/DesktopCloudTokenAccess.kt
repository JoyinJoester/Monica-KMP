package com.monicapass.kmp.providers.cloud

import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/** One request grant also carries revocation checks. Never cache it in UI preferences. */
internal class CloudAccessGrant(val account: SavedCloudAccount, val validate: suspend () -> Unit) {
    override fun toString() = "CloudAccessGrant(<redacted>)"
}

/** Bound to the original authenticated vault generation, including after a lock and unlock. */
class DesktopCloudTokenAccess internal constructor(
    private val vault: SecureVaultService,
    val accountIdentity: String,
    private val refresh: suspend (SavedCloudAccount) -> SavedCloudAccount,
    private val nowSeconds: () -> Long = { Instant.now().epochSecond },
) {
    constructor(vault: SecureVaultService, account: SavedCloudAccount, oauth: DesktopCloudOAuth) :
        this(vault, account.identity, oauth::refresh)

    private val generation = vault.sessionGeneration
    private val gate = Mutex()

    private fun guard() {
        if (!vault.isUnlocked || vault.sessionGeneration != generation) throw CancellationException("Cloud session revoked")
    }

    private suspend fun current(): SavedCloudAccount {
        currentCoroutineContext().ensureActive(); guard()
        val value = vault.getProviderConnections().cloudAccounts.singleOrNull { it.identity == accountIdentity }
            ?: throw CloudFileException(CloudFileFailure.IDENTITY)
        currentCoroutineContext().ensureActive(); guard()
        return value
    }

    internal suspend fun acquire(): CloudAccessGrant = gate.withLock {
        var account = current()
        if (account.tokens.expiresAtEpochSeconds - nowSeconds() <= 60) {
            val previous = account
            val rotated = refresh(previous)
            currentCoroutineContext().ensureActive(); guard()
            if (rotated.identity != accountIdentity || rotated.tokens.expiresAtEpochSeconds - nowSeconds() <= 60)
                throw CloudFileException(CloudFileFailure.IDENTITY)
            vault.saveCloudAccount(rotated, previous, generation)
            account = rotated
        }
        val granted = account
        CloudAccessGrant(granted) {
            if (current() != granted) throw CloudFileException(CloudFileFailure.IDENTITY)
        }
    }

    override fun toString() = "DesktopCloudTokenAccess(<redacted>)"
}
