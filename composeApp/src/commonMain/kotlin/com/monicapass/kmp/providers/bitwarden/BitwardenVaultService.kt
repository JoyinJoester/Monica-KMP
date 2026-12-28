package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.BitwardenTwoFactorChallenge
import com.monicapass.kmp.send.BitwardenPasswordVerification
import kotlinx.serialization.Serializable

/** Persist only inside the unlocked, encrypted Monica vault. Never put this in metadata or logs. */
@Serializable
data class BitwardenVaultAccount(
    val accountId: String,
    val vaultUrl: String,
    val identityUrl: String,
    val apiUrl: String,
    val email: String,
    val deviceIdentifier: String,
    val accessToken: String,
    val refreshToken: String = "",
    val accessTokenExpiresAtEpochMillis: Long = 0,
    val vaultKeyBase64: String,
    val requiresReconciliation: Boolean = false,
    val passwordVerification: BitwardenPasswordVerification? = null,
    val requiresReauthentication: Boolean = false,
    val securityOperationId: String? = null,
    val serverDeleted: Boolean = false,
) {
    override fun toString(): String = "BitwardenVaultAccount(<redacted>)"
}

/** Contains server ciphertext, not a lossy decrypted export. Protected by the local vault at rest. */
@Serializable
data class BitwardenVaultSnapshot(
    val accountId: String,
    val vaultUrl: String,
    val email: String,
    val encryptedSyncJson: String,
    val syncedAtEpochMillis: Long,
) {
    override fun toString(): String = "BitwardenVaultSnapshot(<redacted>)"
}

@Serializable
data class BitwardenVaultCustomField(val name: String, val value: String, val type: Int = 0, val linkedId: Int? = null) {
    override fun toString(): String = "BitwardenVaultCustomField(<redacted>)"
}

@Serializable
data class BitwardenVaultUri(val uri: String, val match: Int? = null) {
    override fun toString(): String = "BitwardenVaultUri(<redacted>)"
}

data class BitwardenVaultAttachment(val id: String, val fileName: String, val sizeBytes: Long) {
    override fun toString(): String = "BitwardenVaultAttachment(<redacted>)"
}

enum class BitwardenVaultReadOnlyReason { UNSUPPORTED_TYPE, KEY_UNAVAILABLE, SERVER_READ_ONLY, PARTIAL_FORMAT, UNREADABLE, TRASHED, PASSWORD_REQUIRED, VERIFIED_PROTECTED }

@Serializable
data class BitwardenLoginVersion(val password: String, val lastUsedDate: String) {
    override fun toString() = "BitwardenLoginVersion(<redacted>)"
}

data class BitwardenVaultCipher(
    val id: String,
    val type: Int,
    val name: String,
    val notes: String,
    val folderId: String?,
    val favorite: Boolean,
    val reprompt: Int,
    val values: Map<String, String>,
    val customFields: List<BitwardenVaultCustomField>,
    val uris: List<BitwardenVaultUri>,
    val attachments: List<BitwardenVaultAttachment>,
    val revisionDate: String,
    val deletedDate: String? = null,
    val organizationId: String? = null,
    val readOnlyReason: BitwardenVaultReadOnlyReason? = null,
    val protectedEditable: Boolean = false,
    val nativePasskeyCount: Int = 0,
    /** Null marks an opaque history that must stay on the source. */
    val passwordHistory: List<BitwardenLoginVersion>? = emptyList(),
    val opaqueTransferMetadata: Boolean = false,
) {
    val editable: Boolean get() = readOnlyReason == null
    fun draft(): BitwardenVaultCipherDraft = BitwardenVaultCipherDraft(id, type, name, notes, folderId, favorite, reprompt, values)
    override fun toString(): String = "BitwardenVaultCipher(<redacted>)"
}

@Serializable
data class BitwardenVaultCipherDraft(
    val id: String? = null,
    val type: Int = 1,
    val name: String,
    val notes: String = "",
    val folderId: String? = null,
    val favorite: Boolean = false,
    val reprompt: Int = 0,
    /** Native section keys, e.g. username/password/totp for login or number/expMonth/code for card. */
    val values: Map<String, String> = emptyMap(),
    /** Null retains complete existing native fields/URIs, including extension properties. */
    val customFields: List<BitwardenVaultCustomField>? = null,
    val uris: List<BitwardenVaultUri>? = null,
    val passwordHistory: List<BitwardenLoginVersion>? = null,
) {
    override fun toString(): String = "BitwardenVaultCipherDraft(<redacted>)"
}

data class BitwardenVaultFolder(val id: String, val name: String, val revisionDate: String = "") {
    override fun toString(): String = "BitwardenVaultFolder(<redacted>)"
}

data class BitwardenVaultView(
    val account: BitwardenVaultAccount,
    val snapshot: BitwardenVaultSnapshot,
    val ciphers: List<BitwardenVaultCipher>,
    val folders: List<BitwardenVaultFolder>,
    val accountSecuritySupported: Boolean = false,
) {
    override fun toString(): String = "BitwardenVaultView(<redacted>)"
}

sealed interface BitwardenVaultLoginResult {
    data class Ready(val view: BitwardenVaultView) : BitwardenVaultLoginResult
    data class ChallengeRequired(val challenge: BitwardenTwoFactorChallenge) : BitwardenVaultLoginResult
    data class CaptchaRequired(val siteKey: String?) : BitwardenVaultLoginResult
    data class Failure(val error: BitwardenVaultError) : BitwardenVaultLoginResult
}

enum class BitwardenVaultError { AUTHENTICATION, NETWORK, INVALID_RESPONSE, UNSUPPORTED, READ_ONLY, CONFLICT, LOCKED, UNKNOWN_WRITE_RESULT, IDENTITY_MISMATCH, LIMIT_EXCEEDED }

class BitwardenVaultException(val error: BitwardenVaultError, val account: BitwardenVaultAccount? = null) : Exception("Bitwarden operation failed: $error")

interface BitwardenVaultService {
    suspend fun loginRequests(account: BitwardenVaultAccount): BitwardenLoginInbox =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    suspend fun answerLogin(account: BitwardenVaultAccount, shown: BitwardenLoginRequest, approve: Boolean,
        password: String): BitwardenVaultAccount = throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    val available: Boolean
    val queuedWritesAvailable: Boolean get() = false
    /** The callback must durably record the exact encrypted request before any POST/PUT. */
    suspend fun submitQueuedCipher(account: BitwardenVaultAccount, intent: BitwardenQueuedCipher,
        beforeSend: suspend (String) -> Unit): BitwardenVaultView =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    /** Only reads the server; an ambiguous create must never be posted twice. */
    suspend fun reconcileQueuedCipher(account: BitwardenVaultAccount, intent: BitwardenQueuedCipher): BitwardenVaultView =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    val sendsAvailable: Boolean get() = false
    suspend fun send(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot,
        command: BitwardenAccountSendCommand): BitwardenAccountSendResult =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String? = null): BitwardenVaultLoginResult
    suspend fun submitTwoFactor(pendingSessionId: String, code: String, provider: Int, remember: Boolean = false): BitwardenVaultLoginResult
    suspend fun requestEmailCode(pendingSessionId: String): Boolean
    fun cancelLogin(pendingSessionId: String)
    suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView
    /** Decodes cached data without replacing the service's active account or snapshot. No network. */
    suspend fun inspectCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    /** Refreshes the server view. A GET is never evidence resolving an unknown write. */
    suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView
    /** Replaces authentication only after verifying the original account, environment and user key. */
    suspend fun reauthenticate(account: BitwardenVaultAccount, password: String, captchaResponse: String? = null): BitwardenVaultLoginResult =
        BitwardenVaultLoginResult.Failure(BitwardenVaultError.UNSUPPORTED)
    suspend fun changeAccountSecurity(account: BitwardenVaultAccount, password: String, action: BitwardenAccountSecurityAction, journal: BitwardenAccountSecurityJournal): BitwardenAccountSecurityOutcome =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    suspend fun recoverAccountSecurity(account: BitwardenVaultAccount, operationId: String, password: String, journal: BitwardenAccountSecurityJournal, captchaResponse: String? = null): BitwardenVaultLoginResult =
        BitwardenVaultLoginResult.Failure(BitwardenVaultError.UNSUPPORTED)
    /** Returns one read-only projection; the caller must revoke it on detail/page/session exit. */
    suspend fun revealProtectedCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, password: String): BitwardenVaultCipher =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    suspend fun performProtectedCipherOperation(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, password: String, action: BitwardenProtectedAction): BitwardenProtectedResult =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    suspend fun saveCipher(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft, expectedRevisionDate: String? = null): BitwardenVaultView
    suspend fun trashCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String): BitwardenVaultView
    suspend fun restoreCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String): BitwardenVaultView
    suspend fun saveFolder(account: BitwardenVaultAccount, name: String, folderId: String? = null): BitwardenVaultView
    suspend fun deleteFolder(account: BitwardenVaultAccount, folderId: String): BitwardenVaultView
    suspend fun downloadAttachment(account: BitwardenVaultAccount, cipherId: String, attachmentId: String): ByteArray
    /** Enforces the plaintext and encrypted response bounds before buffering the file. */
    suspend fun downloadAttachmentBounded(account: BitwardenVaultAccount, cipherId: String, attachmentId: String, maxPlaintextBytes: Int): ByteArray =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    suspend fun uploadAttachment(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, fileName: String, bytes: ByteArray): BitwardenVaultView
    suspend fun uploadAttachmentDurably(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, fileName: String, bytes: ByteArray, journal: BitwardenAttachmentJournal): BitwardenVaultView =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    /** Exact ciphertext proof can resolve this attachment only; ordinary sync never clears uncertainty. */
    suspend fun recoverAttachment(account: BitwardenVaultAccount, operationId: String, journal: BitwardenAttachmentJournal): BitwardenVaultView =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    suspend fun deleteAttachment(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, attachmentId: String): BitwardenVaultView
    suspend fun replaceSteamSession(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String,
        attachmentId: String, expectedMaFile: String, authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession,
        journal: BitwardenSteamReplacementJournal): BitwardenSteamReplacementOutcome =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    /** Read-only reconciliation by default. An uncertain DELETE is never replayed, even with removeOriginal=true. */
    suspend fun recoverSteamReplacement(account: BitwardenVaultAccount, operationId: String,
        journal: BitwardenSteamReplacementJournal, removeOriginal: Boolean = false): BitwardenSteamReplacementOutcome =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    /** Restore the exact old payload as a new full replacement, only against this history's final state. */
    suspend fun restoreSteamReplacement(account: BitwardenVaultAccount, historyId: String,
        history: BitwardenSteamReplacementHistory, journal: BitwardenSteamReplacementJournal): BitwardenSteamReplacementOutcome =
        throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    /** Revokes pending authentication and operations. The caller clears account/view references too. */
    fun lock()
}

object UnavailableBitwardenVaultService : BitwardenVaultService {
    override val available: Boolean = false
    private fun unavailable(): Nothing = throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
    override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?): BitwardenVaultLoginResult = BitwardenVaultLoginResult.Failure(BitwardenVaultError.UNSUPPORTED)
    override suspend fun submitTwoFactor(pendingSessionId: String, code: String, provider: Int, remember: Boolean): BitwardenVaultLoginResult = BitwardenVaultLoginResult.Failure(BitwardenVaultError.UNSUPPORTED)
    override suspend fun requestEmailCode(pendingSessionId: String): Boolean = false
    override fun cancelLogin(pendingSessionId: String) = Unit
    override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView = unavailable()
    override suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView = unavailable()
    override suspend fun saveCipher(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft, expectedRevisionDate: String?): BitwardenVaultView = unavailable()
    override suspend fun trashCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String): BitwardenVaultView = unavailable()
    override suspend fun restoreCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String): BitwardenVaultView = unavailable()
    override suspend fun saveFolder(account: BitwardenVaultAccount, name: String, folderId: String?): BitwardenVaultView = unavailable()
    override suspend fun deleteFolder(account: BitwardenVaultAccount, folderId: String): BitwardenVaultView = unavailable()
    override suspend fun downloadAttachment(account: BitwardenVaultAccount, cipherId: String, attachmentId: String): ByteArray = unavailable()
    override suspend fun uploadAttachment(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, fileName: String, bytes: ByteArray): BitwardenVaultView = unavailable()
    override suspend fun deleteAttachment(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, attachmentId: String): BitwardenVaultView = unavailable()
    override fun lock() = Unit
}
