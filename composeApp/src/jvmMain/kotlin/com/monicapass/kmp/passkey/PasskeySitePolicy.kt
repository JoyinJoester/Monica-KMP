package com.monicapass.kmp.passkey

import java.net.URI
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class PasskeySite(val origin: String, val rpId: String)

/**
 * Validates the site relationship only. The origin MUST come from a verified platform
 * caller or browser sender, never a request JSON field or page message. This policy does
 * not establish browser/app trust and is not sufficient to enable a credential adapter.
 */
object PasskeySitePolicy {
    fun validateWebOrigin(vettedOrigin: String, requestedRpId: String, allowLocalhostDevelopment: Boolean = false): PasskeySite {
        require(vettedOrigin.length <= 2048 && vettedOrigin.isNotBlank() &&
            vettedOrigin.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) { "Invalid web origin" }
        val uri = runCatching { URI(vettedOrigin) }.getOrElse { throw IllegalArgumentException("Invalid web origin") }
        require(uri.rawUserInfo == null && uri.rawAuthority != null && '%' !in uri.rawAuthority &&
            uri.rawPath in setOf("", "/") && uri.rawQuery == null && uri.rawFragment == null) { "Expected a web origin, not a URL" }
        val url = vettedOrigin.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid web origin")
        val rpId = PasskeyWebAuthn.normalizeRpId(requestedRpId)
        val host = PasskeyWebAuthn.normalizeRpId(url.host)
        val local = allowLocalhostDevelopment && host == "localhost" && rpId == "localhost"
        require(url.scheme == "https" || local && url.scheme == "http") { "Passkeys require a secure origin" }
        require(local || "https://$rpId".toHttpUrlOrNull()?.topPrivateDomain() != null) { "RP ID must not be a public suffix or an IP address" }
        require(host == rpId || host.endsWith(".$rpId")) { "Origin does not match RP ID" }
        require(url.port in 1..65535) { "Invalid origin port" }
        val port = if (url.port == (if (url.scheme == "https") 443 else 80)) "" else ":${url.port}"
        return PasskeySite("${url.scheme}://$host$port", rpId)
    }
}
