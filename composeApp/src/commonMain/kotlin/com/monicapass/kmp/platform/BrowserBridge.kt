package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultEntry
import kotlinx.serialization.Serializable

enum class BrowserAuthorization {
    AUTHORIZED,
    INVALID_TOKEN,
    ORIGIN_NOT_ALLOWED,
    VAULT_LOCKED,
}

data class BrowserBridgeCapability(
    val available: Boolean = false,
    val loopbackEndpoint: String = "",
    val allowedOriginCount: Int = 0,
)

class BrowserRequestGate(
    private val sessionToken: String,
    allowedOrigins: Set<String> = emptySet(),
) {
    private val origins = allowedOrigins.map(String::trim).filter(String::isNotEmpty).toSet()

    fun authorize(
        authorizationHeader: String?,
        origin: String?,
        vaultUnlocked: Boolean,
    ): BrowserAuthorization {
        val supplied = authorizationHeader
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substringAfter(' ', "")
            .orEmpty()
        if (!constantTimeEquals(supplied, sessionToken)) return BrowserAuthorization.INVALID_TOKEN
        if (!origin.isNullOrBlank() && origin !in origins) return BrowserAuthorization.ORIGIN_NOT_ALLOWED
        if (!vaultUnlocked) return BrowserAuthorization.VAULT_LOCKED
        return BrowserAuthorization.AUTHORIZED
    }

    private fun constantTimeEquals(left: String, right: String): Boolean {
        var difference = left.length xor right.length
        val max = maxOf(left.length, right.length)
        for (index in 0 until max) {
            val a = if (index < left.length) left[index].code else 0
            val b = if (index < right.length) right[index].code else 0
            difference = difference or (a xor b)
        }
        return difference == 0
    }
}

@Serializable
data class BrowserCredentialCandidate(
    val id: String,
    val title: String,
    val username: String,
    val password: String,
    val website: String,
)

fun findBrowserCredentialCandidates(
    entries: List<VaultEntry>,
    targetUrl: String,
    maxResults: Int = 8,
): List<BrowserCredentialCandidate> {
    val host = browserHost(targetUrl) ?: return emptyList()
    return entries.asSequence()
        .filter { !it.isDeleted && !it.isArchived }
        .filter { entry ->
            val restricted = entry.customFields.any { it.title == com.monicapass.kmp.domain.PasswordUrlRules.FIELD }
            entry.hostMatchWebsites.any { website ->
                if (restricted) browserHost(targetUrl, false) == browserHost(website, false)
                else browserHost(website)?.let { hostMatches(host, it) } == true
            }
        }
        .take(maxResults.coerceIn(1, 32))
        .map { entry ->
            BrowserCredentialCandidate(
                id = entry.id,
                title = entry.title,
                username = entry.username,
                password = entry.password,
                website = entry.website,
            )
        }
        .toList()
}

private fun browserHost(value: String, stripWww: Boolean = true): String? {
    val trimmed = value.trim().lowercase()
    if (trimmed.isBlank() || trimmed.any(Char::isWhitespace)) return null
    val withoutScheme = trimmed.substringAfter("://", trimmed)
    val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    val host = authority.substringBeforeLast(':').trim('.').let { if (stripWww) it.removePrefix("www.") else it }
    return host.takeIf { it.isNotBlank() && it != "localhost" && !it.contains('@') }
}

private fun hostMatches(target: String, stored: String): Boolean =
    target == stored || target.endsWith(".$stored")
