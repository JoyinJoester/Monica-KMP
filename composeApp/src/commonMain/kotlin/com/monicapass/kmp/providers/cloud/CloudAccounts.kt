package com.monicapass.kmp.providers.cloud

import kotlinx.serialization.Serializable

@Serializable
enum class CloudProvider { ONEDRIVE, GOOGLE_DRIVE }

/** Stored only inside the encrypted vault snapshot. Never an OS UI preference. */
@Serializable
data class CloudOAuthTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtEpochSeconds: Long,
    val scopes: Set<String>,
) {
    init {
        require(accessToken.isNotBlank() && accessToken.length <= 32_768 && accessToken.none { it <= ' ' || it == '\u007f' })
        require(refreshToken == null || refreshToken.isNotBlank() && refreshToken.length <= 32_768 && refreshToken.none { it <= ' ' || it == '\u007f' })
        require(expiresAtEpochSeconds > 0 && scopes.size <= 32 && scopes.all { it.isNotBlank() && it.length <= 512 })
    }
    override fun toString() = "CloudOAuthTokens(<redacted>)"
}

@Serializable
data class SavedCloudAccount(
    val provider: CloudProvider,
    val clientId: String,
    val accountId: String,
    val email: String,
    val displayName: String,
    val tokens: CloudOAuthTokens,
) {
    init {
        require(clientId.isNotBlank() && clientId.length <= 512)
        require(accountId.isNotBlank() && accountId.length <= 512)
        require(email.length <= 1024 && displayName.length <= 1024)
    }
    /** Do not bind a refresh token or saved file to a mutable email address. */
    val identity: String get() = listOf(provider.name, clientId, accountId).joinToString("") { "${it.length}:$it" }
    override fun toString() = "SavedCloudAccount(<redacted>)"
}

enum class CloudAuthFailure { CONFIGURATION, BUSY, BROWSER, TIMEOUT, DENIED, AUTHENTICATION, IDENTITY, PROTOCOL, NETWORK }

/** Provider bodies, callback codes and transport exception text must not reach UI/logs. */
class CloudAuthException(val failure: CloudAuthFailure) : Exception("Cloud authorization: ${failure.name}")
