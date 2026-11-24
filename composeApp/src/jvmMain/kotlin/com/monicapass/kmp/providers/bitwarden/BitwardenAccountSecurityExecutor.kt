package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject

/** Does not use refresh/retry transport for the mutation. A lost result can never dispatch twice. */
internal class BitwardenAccountSecurityExecutor(
    private val transport: BitwardenHttpTransport,
    private val requireCurrent: () -> Unit,
    private val freeze: (BitwardenVaultAccount) -> Unit,
    private val protocol: BitwardenAccountSecurityProtocol = BitwardenAccountSecurityProtocol(),
) {
    suspend fun execute(account: BitwardenVaultAccount, profile: JsonObject, binding: String, password: String,
        action: BitwardenAccountSecurityAction, journal: BitwardenAccountSecurityJournal): BitwardenAccountSecurityOutcome {
        if (!journal.available) throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
        val prepared = protocol.prepare(account, profile, binding, password, action)
        var staged: BitwardenAccountSecurityRecord? = null
        var blocked = account
        var bytes: ByteArray? = null
        try {
            currentCoroutineContext().ensureActive(); requireCurrent()
            staged = journal.stage(prepared.record)
            check(staged.copy(recoverySha256 = "") == prepared.record && Regex("[0-9a-f]{64}").matches(staged.recoverySha256))
            blocked = account.copy(securityOperationId = staged.id, requiresReauthentication = true)
            freeze(blocked)
            val sending = staged.copy(phase = BitwardenAccountSecurityPhase.SENDING)
            journal.save(sending); staged = sending
            currentCoroutineContext().ensureActive(); requireCurrent()
            bytes = prepared.consume().toString().encodeToByteArray()
            val response = transport.execute(BitwardenHttpRequest(prepared.method, account.apiUrl + prepared.path,
                mapOf("Authorization" to "Bearer ${account.accessToken}", "Content-Type" to "application/json",
                    "Accept" to "application/json", "Cache-Control" to "no-store",
                    "Bitwarden-Client-Name" to "desktop", "Bitwarden-Client-Version" to "2025.9.1"), bytes))
            val confirmed = try { response.isSuccessful && !response.isRedirect } finally { response.body.fill(0) }
            currentCoroutineContext().ensureActive(); requireCurrent()
            val result = sending.copy(phase = if (confirmed) BitwardenAccountSecurityPhase.CONFIRMED else BitwardenAccountSecurityPhase.UNCERTAIN)
            journal.save(result)
            blocked = blocked.copy(serverDeleted = confirmed && result.kind == BitwardenAccountSecurityKind.DELETE)
            freeze(blocked)
            return BitwardenAccountSecurityOutcome(result, blocked)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val expected = staged ?: throw failure
            // Failed persistence leaves PREPARED/SENDING; neither can be replayed by the caller.
            runCatching { journal.save(expected.copy(phase = BitwardenAccountSecurityPhase.UNCERTAIN)) }
            throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT, blocked)
        } finally { bytes?.fill(0); prepared.discard() }
    }
}
