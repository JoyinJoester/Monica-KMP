package com.monicapass.kmp.steam

/** Small HTTP boundary so Steam JSON/HTML behavior can be tested without a live network. */
data class SteamHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
)

data class SteamHttpResponse(
    val statusCode: Int,
    val headers: Map<String, List<String>> = emptyMap(),
    val body: ByteArray = ByteArray(0),
    val requestUrl: String = "",
) {
    val isSuccessful: Boolean
        get() = statusCode in 200..299

    val isRedirect: Boolean
        get() = statusCode in 300..399

    fun header(name: String): String? = headers.entries
        .firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value
        ?.firstOrNull()
}

interface SteamHttpTransport {
    suspend fun execute(request: SteamHttpRequest): SteamHttpResponse
}

class SteamNetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)
