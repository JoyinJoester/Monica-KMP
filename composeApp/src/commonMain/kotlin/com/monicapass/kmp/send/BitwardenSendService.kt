package com.monicapass.kmp.send

import kotlinx.serialization.Serializable

@Serializable
data class BitwardenSendConnection(
    val vaultUrl: String,
    val identityUrl: String,
    val apiUrl: String,
    val email: String,
    val deviceIdentifier: String,
    val accessToken: String,
    val refreshToken: String = "",
    val accessTokenExpiresAtEpochMillis: Long = 0L,
    val vaultKeyBase64: String,
    val premium: Boolean = false,
) {
    override fun toString() = "BitwardenSendConnection(<redacted>)"
    val isConfigured: Boolean
        get() = vaultUrl.isNotBlank() && identityUrl.isNotBlank() && apiUrl.isNotBlank() &&
            email.isNotBlank() && accessToken.isNotBlank() && vaultKeyBase64.isNotBlank()
}

@Serializable
data class BitwardenSendItem(
    val id: String,
    val accessId: String,
    val keyBase64: String,
    val type: Int,
    val name: String,
    val notes: String = "",
    val textContent: String = "",
    val isTextHidden: Boolean = false,
    val fileName: String = "",
    val fileSize: String = "",
    val accessCount: Int = 0,
    val maxAccessCount: Int? = null,
    val hasPassword: Boolean = false,
    val disabled: Boolean = false,
    val hideEmail: Boolean = false,
    val revisionDate: String = "",
    val expirationAtEpochMillis: Long? = null,
    val deletionAtEpochMillis: Long? = null,
    val shareUrl: String = "",
    val encryptedJson: String = "",
) {
    override fun toString() = "BitwardenSendItem(<redacted>)"
    val isTextType: Boolean
        get() = type == TYPE_TEXT

    val isFileType: Boolean
        get() = type == TYPE_FILE

    companion object {
        const val TYPE_TEXT = 0
        const val TYPE_FILE = 1
    }
}

@Serializable
data class BitwardenSendPreferences(
    val connection: BitwardenSendConnection? = null,
    val cachedItems: List<BitwardenSendItem> = emptyList(),
    val lastSyncAtEpochMillis: Long = 0L,
    val pendingOperation: BitwardenSendPendingOperation? = null,
    val reviewedOperations: List<BitwardenSendPendingOperation> = emptyList(),
    val providerAccountIdentity: String? = null,
)

@Serializable
data class BitwardenSendPendingOperation(val id: String, val action: String, val title: String,
    val sendId: String? = null, val createdAtEpochMillis: Long, val knownIds: Set<String>) {
    override fun toString() = "BitwardenSendPendingOperation(<redacted>)"
}

enum class SendPasswordAction { KEEP, REPLACE, REMOVE }
data class BitwardenSendEditDraft(val name: String, val text: String, val notes: String,
    val disabled: Boolean, val hideEmail: Boolean, val hideText: Boolean,
    val maxAccessCount: Int?, val deletionAtEpochMillis: Long, val expirationAtEpochMillis: Long?,
    val passwordAction: SendPasswordAction = SendPasswordAction.KEEP, val password: String = "") {
    override fun toString() = "BitwardenSendEditDraft(<redacted>)"
    fun valid(now: Long, isText: Boolean) = name.isNotBlank() && (!isText || text.isNotEmpty()) &&
        (maxAccessCount == null || maxAccessCount > 0) && deletionAtEpochMillis > now &&
        deletionAtEpochMillis <= now + 31L * 86_400_000L &&
        (expirationAtEpochMillis == null || expirationAtEpochMillis <= deletionAtEpochMillis) &&
        (passwordAction != SendPasswordAction.REPLACE || password.isNotEmpty())
}

data class BitwardenTextSendDraft(
    val name: String,
    val text: String,
    val notes: String = "",
    val password: String = "",
    val maxAccessCount: Int? = null,
    val validDays: Int = 7,
    val hideEmail: Boolean = false,
    val hideText: Boolean = false,
) {
    val canCreate: Boolean
        get() = name.isNotBlank() && text.isNotBlank() && validDays in 1..30 &&
            (maxAccessCount == null || maxAccessCount > 0)
}

data class BitwardenFileSendDraft(
    val name: String,
    val fileName: String,
    val fileBytes: ByteArray,
    val notes: String = "",
    val password: String = "",
    val maxAccessCount: Int? = null,
    val validDays: Int = 7,
    val hideEmail: Boolean = false,
) {
    val canCreate: Boolean
        get() = name.isNotBlank() && fileName.isNotBlank() && fileName.length <= 255 &&
            fileBytes.isNotEmpty() && fileBytes.size <= MAX_FILE_BYTES && validDays in 1..30 &&
            (maxAccessCount == null || maxAccessCount > 0)

    companion object {
        const val MAX_FILE_BYTES = 32 * 1024 * 1024
    }
}

data class BitwardenTwoFactorChallenge(
    val pendingSessionId: String,
    val providers: List<Int>,
    val newDeviceVerification: Boolean = false,
)

/** Authenticated user-key envelope and KDF only; contains no password or reusable login hash. */
@Serializable
data class BitwardenPasswordVerification(
    val kdf: Int,
    val iterations: Int,
    val memoryMb: Int = 64,
    val parallelism: Int = 4,
    val keyEnvelope: String = "",
) {
    override fun toString() = "BitwardenPasswordVerification(<redacted>)"
}

sealed interface BitwardenLoginResult {
    data class Ready(val connection: BitwardenSendConnection, val passwordVerification: BitwardenPasswordVerification? = null) : BitwardenLoginResult

    data class ChallengeRequired(val challenge: BitwardenTwoFactorChallenge) : BitwardenLoginResult

    data class CaptchaRequired(
        val message: String,
        val siteKey: String? = null,
    ) : BitwardenLoginResult

    data class Failure(
        val message: String,
        val retryable: Boolean = true,
    ) : BitwardenLoginResult
}

data class BitwardenSendSyncResult(
    val connection: BitwardenSendConnection,
    val items: List<BitwardenSendItem>,
)

data class BitwardenSendCreateResult(
    val connection: BitwardenSendConnection,
    val item: BitwardenSendItem,
)

interface BitwardenSendService {
    suspend fun beginLogin(
        vaultUrl: String,
        email: String,
        password: String,
        captchaResponse: String? = null,
    ): BitwardenLoginResult

    suspend fun submitTwoFactor(
        pendingSessionId: String,
        code: String,
        provider: Int,
        remember: Boolean = false,
    ): BitwardenLoginResult

    suspend fun requestEmailCode(pendingSessionId: String): Boolean

    suspend fun sync(connection: BitwardenSendConnection): BitwardenSendSyncResult

    suspend fun createTextSend(
        connection: BitwardenSendConnection,
        draft: BitwardenTextSendDraft,
        nowEpochMillis: Long,
    ): BitwardenSendCreateResult

    suspend fun createFileSend(
        connection: BitwardenSendConnection,
        draft: BitwardenFileSendDraft,
        nowEpochMillis: Long,
    ): BitwardenSendCreateResult

    suspend fun deleteSend(
        connection: BitwardenSendConnection,
        sendId: String,
    ): BitwardenSendConnection

    suspend fun editSend(connection: BitwardenSendConnection, expected: BitwardenSendItem,
        draft: BitwardenSendEditDraft, nowEpochMillis: Long): BitwardenSendCreateResult =
        error("Send editing is unavailable")

    fun cancel(pendingSessionId: String)

    companion object {
        const val PROVIDER_AUTHENTICATOR = 0
        const val PROVIDER_EMAIL = 1
        const val PROVIDER_DUO = 2
        const val PROVIDER_YUBIKEY = 3
        const val PROVIDER_ORGANIZATION_DUO = 6
        const val PROVIDER_WEBAUTHN = 7
        const val PROVIDER_NEW_DEVICE_EMAIL = -100
    }
}

object UnavailableBitwardenSendService : BitwardenSendService {
    private fun unavailable(): Nothing = error("Bitwarden Send service is unavailable")

    override suspend fun beginLogin(
        vaultUrl: String,
        email: String,
        password: String,
        captchaResponse: String?,
    ): BitwardenLoginResult = unavailable()

    override suspend fun submitTwoFactor(
        pendingSessionId: String,
        code: String,
        provider: Int,
        remember: Boolean,
    ): BitwardenLoginResult = unavailable()

    override suspend fun requestEmailCode(pendingSessionId: String): Boolean = unavailable()

    override suspend fun sync(connection: BitwardenSendConnection): BitwardenSendSyncResult = unavailable()

    override suspend fun createTextSend(
        connection: BitwardenSendConnection,
        draft: BitwardenTextSendDraft,
        nowEpochMillis: Long,
    ): BitwardenSendCreateResult = unavailable()

    override suspend fun createFileSend(
        connection: BitwardenSendConnection,
        draft: BitwardenFileSendDraft,
        nowEpochMillis: Long,
    ): BitwardenSendCreateResult = unavailable()

    override suspend fun deleteSend(
        connection: BitwardenSendConnection,
        sendId: String,
    ): BitwardenSendConnection = unavailable()

    override fun cancel(pendingSessionId: String) = Unit
}
