package com.monicapass.kmp.passkey

import java.net.IDN
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class PasskeyRegistrationRequest(
    val rpId: String,
    val rpName: String,
    val challenge: ByteArray,
    val challengeText: String,
    val userId: ByteArray,
    val userIdText: String,
    val userName: String,
    val userDisplayName: String,
    val discoverable: Boolean,
    val userVerificationRequired: Boolean,
    val excludedCredentialIds: Set<String>,
    val credentialPropertiesRequested: Boolean = false,
    val timeoutMillis: Long = 120_000,
    val authenticatorAttachment: String? = null,
    val algorithms: List<Int>,
)

data class PasskeyAssertionRequest(
    val rpId: String,
    val challenge: ByteArray,
    val challengeText: String,
    val allowedCredentialIds: Set<String>,
    val userVerificationRequired: Boolean,
    val timeoutMillis: Long = 120_000,
)

object PasskeyWebAuthn {
    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

    fun parseRegistration(requestJson: String): PasskeyRegistrationRequest {
        val root = parseRoot(requestJson)
        val rp = root.objectValue("rp", required = true)!!
        val user = root.objectValue("user", required = true)!!
        val rpId = normalizeRpId(rp.string("id"))
        val challenge = challenge(root)
        val challengeText = base64Url(challenge)
        val userId = decodeBase64Url(user.string("id")).also {
            require(it.isNotEmpty() && it.size <= 64) { "WebAuthn user id must contain 1..64 bytes" }
        }
        val userIdText = base64Url(userId)
        val userName = user.string("name").trim()
        require(userName.isNotBlank()) { "WebAuthn user name is required" }
        val algorithms = root.arrayValue("pubKeyCredParams", required = true)
        require(algorithms.isNotEmpty() && algorithms.size <= MAX_CREDENTIALS) { "Invalid algorithm list" }
        val requestedAlgorithms = algorithms.mapNotNull { element ->
            val value = element as? JsonObject ?: error("Invalid credential algorithm")
            if (value.string("type") != "public-key") return@mapNotNull null
            val number = value["alg"] as? JsonPrimitive
            require(number != null && !number.isString && number.intOrNull != null) { "Invalid credential algorithm" }
            number.intOrNull!!
        }
        require(requestedAlgorithms.any { it in com.monicapass.kmp.domain.VaultPasskey.SOFTWARE_ALGORITHMS }) {
            "No supported public-key algorithm was requested"
        }
        val excludeIds = descriptors(root, "excludeCredentials")
        val selection = root.objectValue("authenticatorSelection") ?: JsonObject(emptyMap())
        val residentKey = selection.choice("residentKey", setOf("required", "preferred", "discouraged"), "discouraged")
        val requireResident = selection.booleanValue("requireResidentKey")
        val attachment = if ("authenticatorAttachment" in selection)
            selection.choice("authenticatorAttachment", setOf("platform", "cross-platform"), "platform") else null
        val verification = selection.choice("userVerification", setOf("required", "preferred", "discouraged"), "preferred")
        root.choice("attestation", setOf("none", "direct", "indirect", "enterprise"), "none").also {
            require(it != "enterprise") { "Enterprise attestation is unsupported" }
        }
        val extensions = extensions(root)
        return PasskeyRegistrationRequest(
            rpId = rpId,
            rpName = rp.string("name").trim().ifBlank { rpId },
            challenge = challenge,
            challengeText = challengeText,
            userId = userId,
            userIdText = userIdText,
            userName = userName,
            userDisplayName = user.string("displayName").trim().ifBlank { userName },
            discoverable = if ("residentKey" in selection) residentKey != "discouraged" else requireResident,
            userVerificationRequired = verification == "required",
            excludedCredentialIds = excludeIds,
            credentialPropertiesRequested = extensions.booleanValue("credProps"),
            timeoutMillis = timeout(root),
            authenticatorAttachment = attachment,
            algorithms = requestedAlgorithms,
        )
    }

    fun parseAssertion(requestJson: String): PasskeyAssertionRequest {
        val root = parseRoot(requestJson)
        val rpId = normalizeRpId(root.string("rpId"))
        val challenge = challenge(root)
        val challengeText = base64Url(challenge)
        val allowedIds = descriptors(root, "allowCredentials")
        extensions(root)
        return PasskeyAssertionRequest(
            rpId,
            challenge,
            challengeText,
            allowedIds,
            root.choice("userVerification", setOf("required", "preferred", "discouraged"), "preferred") == "required",
            timeout(root),
        )
    }

    fun normalizeRpId(value: String?): String {
        val raw = value?.trim().orEmpty()
        require(raw.isNotBlank() && raw.length <= 253) { "RP ID is required" }
        require(!raw.contains('/') && !raw.contains(':') && !raw.contains('@')) { "RP ID must be a host" }
        val ascii = runCatching { IDN.toASCII(raw, IDN.USE_STD3_ASCII_RULES) }.getOrElse {
            throw IllegalArgumentException("Invalid RP ID")
        }.lowercase()
        require(ascii.isNotBlank() && !ascii.startsWith('.') && !ascii.endsWith('.')) { "Invalid RP ID" }
        require(ascii.length <= 253 && ascii.split('.').all { it.isNotBlank() && it.length <= 63 }) { "Invalid RP ID" }
        return ascii
    }

    fun normalizeCredentialId(value: String): String =
        base64Url(decodeBase64Url(value))

    fun decodeBase64Url(value: String): ByteArray {
        require(value.isNotBlank() && value.length <= MAX_BINARY_TEXT && value.matches(BASE64_URL)) { "Invalid Base64URL value" }
        val decoded = runCatching { java.util.Base64.getUrlDecoder().decode(value) }
            .getOrElse { throw IllegalArgumentException("Invalid Base64URL value") }
        require(base64Url(decoded) == value.trimEnd('=')) { "Noncanonical Base64URL value" }
        return decoded
    }

    fun base64Url(value: ByteArray): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(value)

    fun randomCredentialId(size: Int = 32): ByteArray = ByteArray(size).also(secureRandom::nextBytes)

    fun sha256(value: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(value)

    fun buildClientDataJson(type: String, challenge: String, origin: String): ByteArray {
        require(type in setOf("webauthn.create", "webauthn.get")) { "Invalid client data type" }
        val normalizedChallenge = base64Url(decodeBase64Url(challenge))
        require(origin.isNotBlank() && origin.none(Char::isISOControl)) { "Invalid client data origin" }
        return buildJsonObject {
            put("type", type); put("challenge", normalizedChallenge); put("origin", origin); put("crossOrigin", false)
        }.toString().toByteArray(Charsets.UTF_8)
    }

    fun createCoseEs256PublicKey(x: ByteArray, y: ByteArray): ByteArray {
        require(x.size == 32 && y.size == 32) { "ES256 coordinates must be 32 bytes" }
        return cborMap(
            cborInt(1) to cborInt(2),
            cborInt(3) to cborInt(-7),
            cborInt(-1) to cborInt(1),
            cborInt(-2) to cborBytes(x),
            cborInt(-3) to cborBytes(y),
        )
    }

    fun createAttestedAuthenticatorData(
        rpId: String,
        credentialId: ByteArray,
        cosePublicKey: ByteArray,
        signCount: Long = 0,
        userVerified: Boolean = false,
        backupEligible: Boolean = false,
        backedUp: Boolean = false,
    ): ByteArray {
        require(credentialId.isNotEmpty() && credentialId.size <= 1024) { "Invalid credential ID length" }
        require(signCount in 0..0xffff_ffffL) { "Invalid authenticator counter" }
        val result = java.io.ByteArrayOutputStream()
        result.write(sha256(rpId.toByteArray()))
        result.write(flags(userVerified, backupEligible, backedUp) or 0x40)
        result.write(intBytes(signCount.toInt()))
        result.write(ByteArray(16)) // Monica AAGUID, deliberately stable and non-identifying.
        result.write(byteArrayOf((credentialId.size ushr 8).toByte(), credentialId.size.toByte()))
        result.write(credentialId)
        result.write(cosePublicKey)
        return result.toByteArray()
    }

    fun createAssertionAuthenticatorData(
        rpId: String,
        signCount: Long = 0,
        userVerified: Boolean = false,
        backupEligible: Boolean = false,
        backedUp: Boolean = false,
    ): ByteArray {
        require(signCount in 0..0xffff_ffffL) { "Invalid authenticator counter" }
        return sha256(rpId.toByteArray(Charsets.UTF_8)) +
            byteArrayOf(flags(userVerified, backupEligible, backedUp).toByte()) + intBytes(signCount.toInt())
    }

    private fun flags(verified: Boolean, eligible: Boolean, backedUp: Boolean): Int {
        require(!backedUp || eligible) { "Backed up credentials must be backup eligible" }
        return 1 or (if (verified) 4 else 0) or (if (eligible) 8 else 0) or (if (backedUp) 16 else 0)
    }

    fun createNoneAttestationObject(authenticatorData: ByteArray): ByteArray = cborMap(
        cborText("fmt") to cborText("none"),
        cborText("attStmt") to cborMap(),
        cborText("authData") to cborBytes(authenticatorData),
    )

    private fun JsonObject.string(key: String): String {
        val value = this[key] ?: return ""
        require(value is JsonPrimitive && value != JsonNull && value.isString) { "$key must be a string" }
        return value.content
    }

    private fun JsonObject.objectValue(key: String, required: Boolean = false): JsonObject? {
        val value = this[key]
        require(value == null && !required || value is JsonObject) { "$key must be an object" }
        return value as? JsonObject
    }

    private fun JsonObject.arrayValue(key: String, required: Boolean = false): JsonArray {
        val value = this[key]
        require(value == null && !required || value is JsonArray) { "$key must be an array" }
        return value as? JsonArray ?: JsonArray(emptyList())
    }

    private fun JsonObject.booleanValue(key: String): Boolean {
        val value = this[key] ?: return false
        require(value is JsonPrimitive && !value.isString && value.booleanOrNull != null) { "$key must be a boolean" }
        return value.booleanOrNull!!
    }

    private fun JsonObject.choice(key: String, allowed: Set<String>, default: String): String {
        if (key !in this) return default
        return string(key).also { require(it in allowed) { "Invalid $key option" } }
    }

    private fun challenge(root: JsonObject): ByteArray = decodeBase64Url(root.string("challenge")).also {
        require(it.size in 16..1024) { "WebAuthn challenge must contain 16..1024 bytes" }
    }

    private fun descriptors(root: JsonObject, key: String): Set<String> {
        val values = root.arrayValue(key)
        require(values.size <= MAX_CREDENTIALS) { "Too many credential descriptors" }
        return values.mapTo(linkedSetOf()) { element ->
            val descriptor = element as? JsonObject ?: error("Invalid credential descriptor")
            require(descriptor.string("type") == "public-key") { "Unsupported credential descriptor type" }
            val bytes = decodeBase64Url(descriptor.string("id"))
            require(bytes.size in 1..1024) { "Invalid credential ID length" }
            descriptor.arrayValue("transports").forEach { transport ->
                require(transport is JsonPrimitive && transport.isString) { "Invalid credential transport" }
            }
            base64Url(bytes)
        }
    }

    private fun extensions(root: JsonObject): JsonObject {
        val values = root.objectValue("extensions") ?: return JsonObject(emptyMap())
        require("appid" !in values && "appidExclude" !in values) { "Legacy AppID extension is unsupported" }
        require(!values.booleanValue("enforceCredentialProtectionPolicy")) { "Required credential protection is unsupported" }
        values.objectValue("largeBlob")?.let { require(it.string("support") != "required") { "Required large blob storage is unsupported" } }
        return values
    }

    private fun timeout(root: JsonObject): Long {
        val value = root["timeout"] ?: return 120_000
        require(value is JsonPrimitive && !value.isString && value.content.toLongOrNull()?.let { it >= 0 } == true) { "Invalid timeout" }
        return value.content.toLong().coerceIn(5_000, 120_000)
    }

    private fun parseRoot(text: String): JsonObject {
        require(text.length <= MAX_REQUEST_BYTES && text.toByteArray(Charsets.UTF_8).size <= MAX_REQUEST_BYTES) { "WebAuthn request is too large" }
        val scopes = mutableListOf<MutableSet<String>?>()
        var offset = 0
        while (offset < text.length) {
            when (text[offset]) {
                '{' -> scopes.add(mutableSetOf())
                '[' -> scopes.add(null)
                '}', ']' -> { require(scopes.isNotEmpty()) { "Invalid JSON scope" }; scopes.removeAt(scopes.lastIndex) }
                '"' -> {
                    val start = offset++
                    while (offset < text.length && text[offset] != '"') {
                        if (text[offset] == '\\') offset++
                        offset++
                    }
                    require(offset < text.length) { "Unterminated JSON string" }
                    var next = offset + 1
                    while (next < text.length && text[next].isWhitespace()) next++
                    if (next < text.length && text[next] == ':') {
                        val key = json.decodeFromString<String>(text.substring(start, offset + 1))
                        require(scopes.lastOrNull()?.add(key) == true) { "Duplicate JSON property" }
                    }
                }
            }
            require(scopes.size <= 32) { "WebAuthn JSON is too deeply nested" }
            offset++
        }
        require(scopes.isEmpty()) { "Unclosed JSON scope" }
        return json.parseToJsonElement(text) as? JsonObject ?: error("WebAuthn request must be an object")
    }

    private const val MAX_REQUEST_BYTES = 256 * 1024
    private const val MAX_BINARY_TEXT = 2048
    private const val MAX_CREDENTIALS = 128
    private val BASE64_URL = Regex("[A-Za-z0-9_-]+={0,2}")

    private fun intBytes(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte(),
    )

    private fun cborInt(value: Int): ByteArray = if (value >= 0) cborMajor(0, value.toLong()) else cborMajor(1, (-1L - value))
    private fun cborText(value: String): ByteArray = cborMajor(3, value.toByteArray().size.toLong()) + value.toByteArray()
    private fun cborBytes(value: ByteArray): ByteArray = cborMajor(2, value.size.toLong()) + value
    private fun cborMap(vararg entries: Pair<ByteArray, ByteArray>): ByteArray =
        cborMajor(5, entries.size.toLong()) + entries.fold(ByteArray(0)) { acc, (key, value) -> acc + key + value }
    private fun cborMajor(major: Int, length: Long): ByteArray = when {
        length < 24 -> byteArrayOf(((major shl 5) or length.toInt()).toByte())
        length <= 0xff -> byteArrayOf(((major shl 5) or 24).toByte(), length.toByte())
        length <= 0xffff -> byteArrayOf(((major shl 5) or 25).toByte(), (length ushr 8).toByte(), length.toByte())
        else -> byteArrayOf(((major shl 5) or 26).toByte(), (length ushr 24).toByte(), (length ushr 16).toByte(), (length ushr 8).toByte(), length.toByte())
    }

}
