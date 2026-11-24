package com.monicapass.kmp.steam

data class SteamLoginChallenge(
    val confirmationType: Int,
    val associatedMessage: String = "",
) {
    val requiresCode: Boolean
        get() = confirmationType == EMAIL_CODE || confirmationType == DEVICE_CODE

    val supportsPolling: Boolean
        get() = confirmationType == DEVICE_CONFIRMATION || confirmationType == EMAIL_CONFIRMATION

    companion object {
        const val EMAIL_CODE = 2
        const val DEVICE_CODE = 3
        const val DEVICE_CONFIRMATION = 4
        const val EMAIL_CONFIRMATION = 5
    }
}

@kotlinx.serialization.Serializable
data class SteamAuthenticatedSession(
    val steamId: String,
    val accountName: String,
    val accessToken: String,
    val refreshToken: String = "",
) {
    val steamLoginSecure: String
        get() = "$steamId||$accessToken"
    override fun toString() = "SteamAuthenticatedSession(<redacted>)"
}

sealed interface SteamCredentialLoginResult {
    data class ChallengeRequired(
        val pendingSessionId: String,
        val steamId: String,
        val challenges: List<SteamLoginChallenge>,
        val message: String? = null,
    ) : SteamCredentialLoginResult

    data class Ready(val session: SteamAuthenticatedSession) : SteamCredentialLoginResult

    data class Failure(
        val message: String,
        val retryable: Boolean = true,
    ) : SteamCredentialLoginResult
}

sealed interface SteamQrLoginResult {
    data class ChallengeRequired(
        val pendingSessionId: String,
        val challengeUrl: String,
    ) : SteamQrLoginResult

    data class Ready(val session: SteamAuthenticatedSession) : SteamQrLoginResult

    data class Failure(
        val message: String,
        val retryable: Boolean = true,
    ) : SteamQrLoginResult
}

interface SteamAuthenticationService {
    suspend fun beginAuthenticator(enrollment: SteamEnrollment): SteamEnrollmentStart =
        error("Steam enrollment is unavailable")

    suspend fun finalizeAuthenticator(enrollment: SteamEnrollment, activationCode: String): SteamEnrollmentFinish =
        error("Steam enrollment is unavailable")

    suspend fun beginCredentialLogin(accountName: String, password: String): SteamCredentialLoginResult

    suspend fun submitCredentialCode(
        pendingSessionId: String,
        code: String,
        confirmationType: Int,
    ): SteamCredentialLoginResult

    suspend fun pollCredentialLogin(pendingSessionId: String): SteamCredentialLoginResult

    suspend fun beginQrLogin(): SteamQrLoginResult

    suspend fun pollQrLogin(pendingSessionId: String): SteamQrLoginResult

    suspend fun refreshSession(steamId: String, refreshToken: String): SteamAuthenticatedSession?

    suspend fun revokeDevice(session: SteamSession, tokenId: String, accountName: String, password: String): Unit =
        error("Steam device revocation is unavailable")

    fun cancel(pendingSessionId: String)
}

object UnavailableSteamAuthenticationService : SteamAuthenticationService {
    private fun unavailable(): Nothing = throw SteamServiceUnavailableException(
        "Steam authentication service is unavailable",
    )

    override suspend fun beginCredentialLogin(accountName: String, password: String): SteamCredentialLoginResult = unavailable()

    override suspend fun submitCredentialCode(
        pendingSessionId: String,
        code: String,
        confirmationType: Int,
    ): SteamCredentialLoginResult = unavailable()

    override suspend fun pollCredentialLogin(pendingSessionId: String): SteamCredentialLoginResult = unavailable()

    override suspend fun beginQrLogin(): SteamQrLoginResult = unavailable()

    override suspend fun pollQrLogin(pendingSessionId: String): SteamQrLoginResult = unavailable()

    override suspend fun refreshSession(steamId: String, refreshToken: String): SteamAuthenticatedSession? = unavailable()

    override fun cancel(pendingSessionId: String) = Unit
}
