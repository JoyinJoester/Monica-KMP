package com.monicapass.kmp.providers.bitwarden

import kotlinx.serialization.Serializable
import com.monicapass.kmp.providers.providerSha256

internal suspend fun BitwardenVaultAccount.outboxKeyFingerprint(): String {
    val bytes = vaultKeyBase64.encodeToByteArray()
    return try { providerSha256(bytes) } finally { bytes.fill(0) }
}

/** Stored only inside the authenticated, encrypted Monica snapshot. Null wirePatch means no dispatch. */
@Serializable
data class BitwardenQueuedCipher(
    val operationId: String,
    val accountIdentity: String,
    val keyFingerprint: String,
    val draft: BitwardenVaultCipherDraft,
    val expectedRevision: String?,
    val requiresPasswordLogin: Boolean,
    val wirePatch: String? = null,
) {
    override fun toString() = "BitwardenQueuedCipher(<redacted>)"
}
