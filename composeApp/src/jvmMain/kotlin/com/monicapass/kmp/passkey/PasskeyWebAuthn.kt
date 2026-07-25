package com.monicapass.kmp.passkey

import java.net.IDN
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
)

data class PasskeyAssertionRequest(
    val rpId: String,
    val challenge: ByteArray,
    val challengeText: String,
    val allowedCredentialIds: Set<String>,
    val userVerificationRequired: Boolean,
)

object PasskeyWebAuthn {
    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

    fun parseRegistration(requestJson: String): PasskeyRegistrationRequest {
        val root = json.parseToJsonElement(requestJson).jsonObject
        val rp = root["rp"]?.jsonObject
        val user = root["user"]?.jsonObject
        val rpId = normalizeRpId(rp?.string("id") ?: root.string("rpId"))
        val challengeText = root.string("challenge")
        val challenge = decodeBase64Url(challengeText).also {
            require(it.size >= 16) { "WebAuthn challenge must contain at least 16 bytes" }
        }
        val userIdText = user?.string("id").orEmpty()
        val userId = decodeBase64Url(userIdText).also {
            require(it.isNotEmpty() && it.size <= 64) { "WebAuthn user id must contain 1..64 bytes" }
        }
        val userName = user?.string("name").orEmpty().trim()
        require(userName.isNotBlank()) { "WebAuthn user name is required" }
        val requestedAlgorithms = root["pubKeyCredParams"]?.jsonArray.orEmpty()
            .mapNotNull { element -> element.jsonObject["alg"]?.jsonPrimitive?.intOrNull }
        require(requestedAlgorithms.isEmpty() || -7 in requestedAlgorithms) {
            "Only ES256 passkeys are supported"
        }
        val excludeIds = root["excludeCredentials"]?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.content }
            .mapTo(linkedSetOf()) { normalizeCredentialId(it) }
        val residentKey = root["authenticatorSelection"]?.jsonObject
            ?.get("residentKey")?.jsonPrimitive?.content.orEmpty()
        val requireResident = root["authenticatorSelection"]?.jsonObject
            ?.get("requireResidentKey")?.jsonPrimitive?.booleanOrNull == true
        return PasskeyRegistrationRequest(
            rpId = rpId,
            rpName = rp?.string("name")?.trim().orEmpty().ifBlank { rpId },
            challenge = challenge,
            challengeText = challengeText,
            userId = userId,
            userIdText = userIdText,
            userName = userName,
            userDisplayName = user?.string("displayName")?.trim().orEmpty().ifBlank { userName },
            discoverable = requireResident || residentKey.equals("required", ignoreCase = true),
            userVerificationRequired = root["authenticatorSelection"]?.jsonObject
                ?.get("userVerification")?.jsonPrimitive?.content.equals("required", ignoreCase = true),
            excludedCredentialIds = excludeIds,
        )
    }

    fun parseAssertion(requestJson: String): PasskeyAssertionRequest {
        val root = json.parseToJsonElement(requestJson).jsonObject
        val rpId = normalizeRpId(root.string("rpId"))
        val challengeText = root.string("challenge")
        val challenge = decodeBase64Url(challengeText).also {
            require(it.size >= 16) { "WebAuthn challenge must contain at least 16 bytes" }
        }
        val allowedIds = root["allowCredentials"]?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.content }
            .mapTo(linkedSetOf()) { normalizeCredentialId(it) }
        return PasskeyAssertionRequest(
            rpId,
            challenge,
            challengeText,
            allowedIds,
            root["userVerification"]?.jsonPrimitive?.content.equals("required", ignoreCase = true),
        )
    }

    fun normalizeRpId(value: String?): String {
        val raw = value?.trim()?.trimEnd('.').orEmpty()
        require(raw.isNotBlank() && raw.length <= 253) { "RP ID is required" }
        require(!raw.contains('/') && !raw.contains(':') && !raw.contains('@')) { "RP ID must be a host" }
        val ascii = runCatching { IDN.toASCII(raw, IDN.USE_STD3_ASCII_RULES) }.getOrElse {
            throw IllegalArgumentException("Invalid RP ID")
        }.lowercase()
        require(ascii.isNotBlank() && !ascii.startsWith('.') && !ascii.endsWith('.')) { "Invalid RP ID" }
        return ascii
    }

    fun normalizeCredentialId(value: String): String =
        base64Url(decodeBase64Url(value))

    fun decodeBase64Url(value: String): ByteArray {
        require(value.isNotBlank()) { "Base64URL value is required" }
        return runCatching { java.util.Base64.getUrlDecoder().decode(value) }
            .getOrElse { throw IllegalArgumentException("Invalid Base64URL value") }
    }

    fun base64Url(value: ByteArray): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(value)

    fun randomCredentialId(size: Int = 32): ByteArray = ByteArray(size).also(secureRandom::nextBytes)

    fun sha256(value: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(value)

    fun buildClientDataJson(type: String, challenge: String, origin: String): ByteArray =
        "{\"type\":\"${escape(type)}\",\"challenge\":\"${escape(challenge)}\",\"origin\":\"${escape(origin)}\",\"crossOrigin\":false}".toByteArray()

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
    ): ByteArray {
        require(credentialId.size <= 0xffff) { "Credential ID is too long" }
        val result = java.io.ByteArrayOutputStream()
        result.write(sha256(rpId.toByteArray()))
        result.write(if (userVerified) 0x45 else 0x41) // UP + optional UV + AT.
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
    ): ByteArray = sha256(rpId.toByteArray()) +
        byteArrayOf(if (userVerified) 0x05 else 0x01) + intBytes(signCount.toInt())

    fun createNoneAttestationObject(authenticatorData: ByteArray): ByteArray = cborMap(
        cborText("fmt") to cborText("none"),
        cborText("authData") to cborBytes(authenticatorData),
        cborText("attStmt") to cborMap(),
    )

    private fun JsonObject.string(key: String): String = this[key]?.jsonPrimitive?.content.orEmpty()
    private fun escape(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")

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
