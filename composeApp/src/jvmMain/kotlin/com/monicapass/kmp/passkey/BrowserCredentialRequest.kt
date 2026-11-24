package com.monicapass.kmp.passkey

import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Browser APIs supply this identity after authenticating the native connection.
 * Page request JSON is never allowed to set any of these fields. This type alone
 * does not authenticate a browser; the connector must verify its peer first. */
@ConsistentCopyVisibility
internal data class BrowserDocumentIdentity private constructor(
    val tabId: Int,
    val documentId: String,
    val url: String,
    val origin: String,
) {
    companion object {
        fun fromAuthenticatedSender(tabId: Int, frameId: Int, documentId: String, url: String, origin: String,
                                    allowLocalhostDevelopment: Boolean = false): BrowserDocumentIdentity {
            require(tabId >= 0 && frameId == 0) { "Only top-level browser documents are supported" }
            require(documentId.length in 1..128 && asciiIdentity(documentId)) { "Invalid browser document identity" }
            require(url.length in 1..2048 && url.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) { "Invalid browser URL" }
            val uri = URI(url)
            require(uri.rawUserInfo == null && uri.rawAuthority != null && '%' !in uri.rawAuthority) { "Invalid browser authority" }
            val parsed = url.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid browser URL")
            val vetted = PasskeySitePolicy.validateWebOrigin(origin, parsed.host, allowLocalhostDevelopment)
            val port = if (parsed.port == (if (parsed.scheme == "https") 443 else 80)) "" else ":${parsed.port}"
            require(vetted.origin == "${parsed.scheme}://${parsed.host}$port") { "Browser URL and origin disagree" }
            return BrowserDocumentIdentity(tabId, documentId, url, vetted.origin)
        }
    }
}

@Serializable
private data class BrowserPasskeyWireRequest(val version: Int, val id: String, val operation: String, val options: JsonObject)

internal data class BrowserPasskeyRequest(val id: String, val kind: PasskeyOperationKind, val requestJson: String,
                                        val site: PasskeySite, val document: BrowserDocumentIdentity, val timeoutMillis: Long)

/** Version two deliberately has no bulk-password request or caller-origin JSON field. */
internal object BrowserCredentialRequestDecoder {
    const val MAX_REQUEST_BYTES = 262_144
    private val json = Json { ignoreUnknownKeys = false; isLenient = false; coerceInputValues = false }
    fun decode(payload: ByteArray, document: BrowserDocumentIdentity, allowLocalhostDevelopment: Boolean = false): BrowserPasskeyRequest {
        require(payload.size in 1..MAX_REQUEST_BYTES) { "Invalid browser request size" }
        val root = json.parseToJsonElement(payload.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
            ?: throw IllegalArgumentException("Expected a browser request object")
        val version = root["version"] as? JsonPrimitive
        require(version != null && !version.isString && version.intOrNull == 2 &&
            (root["id"] as? JsonPrimitive)?.isString == true && (root["operation"] as? JsonPrimitive)?.isString == true) { "Invalid browser request field types" }
        val wire = json.decodeFromJsonElement<BrowserPasskeyWireRequest>(root)
        require(wire.id.length in 16..128 && asciiIdentity(wire.id)) { "Invalid browser request identity" }
        val options = wire.options.toString()
        val kind = when (wire.operation) {
            "passkey_create" -> PasskeyOperationKind.CREATE
            "passkey_get" -> PasskeyOperationKind.ASSERT
            else -> throw IllegalArgumentException("Unsupported browser credential operation")
        }
        val registration = if (kind == PasskeyOperationKind.CREATE) PasskeyWebAuthn.parseRegistration(options) else null
        val assertion = if (kind == PasskeyOperationKind.ASSERT) PasskeyWebAuthn.parseAssertion(options) else null
        val site = PasskeySitePolicy.validateWebOrigin(document.origin, registration?.rpId ?: checkNotNull(assertion).rpId, allowLocalhostDevelopment)
        return BrowserPasskeyRequest(wire.id, kind, options, site, document,
            registration?.timeoutMillis ?: checkNotNull(assertion).timeoutMillis)
    }
}

private fun asciiIdentity(value: String) = value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

/** Exact-document leases are irrevocable. Heartbeats cannot extend the original deadline.
 * The transport supplies observed identities, never a page-controlled liveness boolean. */
internal class BrowserDocumentLease(
    private val document: BrowserDocumentIdentity,
    timeoutMillis: Long,
    private val monotonicNanos: () -> Long = System::nanoTime,
) {
    private val live = AtomicBoolean(true)
    private val receivedAt = monotonicNanos()
    private val duration = timeoutMillis.also { require(it in 1..120_000) } * 1_000_000L
    fun isCurrent(): Boolean {
        if (monotonicNanos() - receivedAt !in 0 until duration) live.set(false)
        return live.get()
    }
    fun observe(observed: BrowserDocumentIdentity): Boolean {
        if (observed != document) cancel()
        return isCurrent()
    }
    fun cancel() { live.set(false) }
    fun verifiedCaller() = VerifiedPasskeyCaller("browser:${document.tabId}:${document.documentId}", document.origin, ::isCurrent)
}
