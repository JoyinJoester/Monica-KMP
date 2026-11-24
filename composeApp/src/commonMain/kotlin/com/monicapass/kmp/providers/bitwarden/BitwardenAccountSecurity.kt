package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.BitwardenPasswordVerification
import kotlinx.serialization.Serializable

@Serializable
data class BitwardenKdfSettings(val type: Int, val iterations: Int, val memoryMiB: Int? = null, val parallelism: Int? = null)

sealed class BitwardenAccountSecurityAction {
    final override fun toString() = "BitwardenAccountSecurityAction(<redacted>)"
    class Password(val password: String, val confirmation: String) : BitwardenAccountSecurityAction()
    class Kdf(val settings: BitwardenKdfSettings) : BitwardenAccountSecurityAction()
    class Delete(val typedEmail: String) : BitwardenAccountSecurityAction()
}

@Serializable
enum class BitwardenAccountSecurityKind { PASSWORD, KDF, DELETE }
@Serializable
enum class BitwardenAccountSecurityPhase { PREPARED, SENDING, CONFIRMED, UNCERTAIN, RECOVERED }

/** No master password, request body or reusable authentication hash belongs in this record. */
@Serializable
data class BitwardenAccountSecurityRecord(
    val id: String,
    val accountBinding: String,
    val kind: BitwardenAccountSecurityKind,
    val oldVerification: BitwardenPasswordVerification,
    val nextVerification: BitwardenPasswordVerification,
    val securityStamp: String,
    val phase: BitwardenAccountSecurityPhase = BitwardenAccountSecurityPhase.PREPARED,
    val recoverySha256: String = "",
) { override fun toString() = "BitwardenAccountSecurityRecord(<redacted>)" }

/** Creates and verifies an independent encrypted vault recovery bundle before recording the intent. */
interface BitwardenAccountSecurityJournal {
    val available: Boolean
    suspend fun stage(record: BitwardenAccountSecurityRecord): BitwardenAccountSecurityRecord
    suspend fun save(record: BitwardenAccountSecurityRecord)
    suspend fun load(id: String): BitwardenAccountSecurityRecord
}

data class BitwardenAccountSecurityOutcome(val record: BitwardenAccountSecurityRecord, val account: BitwardenVaultAccount) {
    override fun toString() = "BitwardenAccountSecurityOutcome(<redacted>)"
}
