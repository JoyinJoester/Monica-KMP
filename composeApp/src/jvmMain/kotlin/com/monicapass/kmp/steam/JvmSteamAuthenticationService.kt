package com.monicapass.kmp.steam

import java.math.BigInteger
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Modern Steam Auth API session onboarding shared by Windows and Android JVM targets. */
class JvmSteamAuthenticationService(
    private val transport: SteamHttpTransport = JvmSteamHttpTransport(
        allowedHost = { host -> isAllowedAuthHost(host) },
    ),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SteamAuthenticationService {
    private enum class Flow { CREDENTIALS, QR }

    private data class PendingSession(
        val flow: Flow,
        val accountName: String,
        val clientId: String,
        val requestId: String,
        val steamId: String,
        val challenges: List<SteamLoginChallenge>,
        val challengeUrl: String = "",
    )

    private val pendingSessions = ConcurrentHashMap<String, PendingSession>()

    override suspend fun beginAuthenticator(enrollment: SteamEnrollment): SteamEnrollmentStart {
        val request = SteamEnrollmentProtocol.beginRequest(enrollment, System.currentTimeMillis() / 1000)
        val bytes = try { callProtobuf("ITwoFactorService", "AddAuthenticator", request,
            enrollment.session.accessToken, requireAcknowledgement = true) }
        catch (failure: SteamAuthApiException) {
            if (failure.eResult in setOf(29, 73, 84)) return SteamEnrollmentStart.Rejected(requireNotNull(failure.eResult))
            throw failure
        }
        return try { SteamEnrollmentProtocol.parseBegin(enrollment, bytes) } finally { bytes.fill(0) }
    }

    override suspend fun finalizeAuthenticator(enrollment: SteamEnrollment, activationCode: String): SteamEnrollmentFinish {
        val request = SteamEnrollmentProtocol.finishRequest(enrollment, activationCode, System.currentTimeMillis() / 1000)
        val bytes = callProtobuf("ITwoFactorService", "FinalizeAddAuthenticator", request,
            enrollment.session.accessToken, requireAcknowledgement = true)
        return try { SteamEnrollmentProtocol.parseFinish(bytes) } finally { bytes.fill(0) }
    }

    override suspend fun beginCredentialLogin(accountName: String, password: String): SteamCredentialLoginResult =
        beginCredentialLoginInternal(accountName, password)

    private suspend fun beginCredentialLoginInternal(
        accountName: String, password: String, deferPolling: Boolean = false,
    ): SteamCredentialLoginResult {
        val normalizedAccount = accountName.trim()
        if (normalizedAccount.isBlank() || password.isBlank()) {
            return SteamCredentialLoginResult.Failure("Steam account and password are required", retryable = false)
        }
        return try {
            val rsaResponse = getJson(
                path = "/IAuthenticationService/GetPasswordRSAPublicKey/v1/",
                query = mapOf("account_name" to normalizedAccount),
            )
            val rsa = rsaResponse["response"]?.jsonObject
                ?: return SteamCredentialLoginResult.Failure("Steam password encryption response is incomplete")
            val modulus = rsa.string("publickey_mod")
            val exponent = rsa.string("publickey_exp")
            val timestamp = rsa.string("timestamp")
            if (modulus.isNullOrBlank() || exponent.isNullOrBlank() || timestamp.isNullOrBlank()) {
                return SteamCredentialLoginResult.Failure("Steam password encryption response is incomplete")
            }
            val encryptedPassword = encryptPassword(password, modulus, exponent)
                ?: return SteamCredentialLoginResult.Failure("Could not encrypt the Steam password")
            val request = SteamProtoWriter().apply {
                writeString(1, DEVICE_FRIENDLY_NAME)
                writeString(2, normalizedAccount)
                writeString(3, encryptedPassword)
                writeUint64(4, timestamp.toLongOrNull() ?: return SteamCredentialLoginResult.Failure("Steam RSA timestamp is invalid"))
                writeBool(5, false)
                writeVarint(6, PLATFORM_TYPE_MOBILE_APP)
                writeVarint(7, PERSISTENCE_PERSISTENT)
                writeString(8, WEBSITE_ID)
                writeMessage(9, authDeviceDetails())
                writeString(10, "")
                writeVarint(11, 0L)
                writeVarint(12, QOS_LEVEL)
            }
            val fields = SteamProtoReader(
                callProtobuf("IAuthenticationService", "BeginAuthSessionViaCredentials", request),
            ).parseAll()
            val clientId = fields.firstUnsignedString(1)
            val requestId = fields.firstBytes(2)?.let(Base64.getEncoder()::encodeToString)
            val steamId = fields.firstUnsignedString(5)
            if (clientId.isNullOrBlank() || requestId.isNullOrBlank() || steamId.isNullOrBlank()) {
                return SteamCredentialLoginResult.Failure("Steam login response is incomplete")
            }
            val challenges = fields.allowedConfirmations(4)
            val pendingId = UUID.randomUUID().toString()
            val pending = PendingSession(
                flow = Flow.CREDENTIALS,
                accountName = normalizedAccount,
                clientId = clientId,
                requestId = requestId,
                steamId = steamId,
                challenges = challenges,
            )
            pendingSessions[pendingId] = pending
            if (challenges.isEmpty() && !deferPolling) {
                pollCredentialTokens(pendingId, pending, MAX_INITIAL_POLL_ATTEMPTS)
            } else {
                pending.asCredentialChallenge(pendingId)
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            failure.toCredentialFailure()
        }
    }

    override suspend fun submitCredentialCode(
        pendingSessionId: String,
        code: String,
        confirmationType: Int,
    ): SteamCredentialLoginResult {
        val pending = pendingSessions[pendingSessionId]
            ?: return SteamCredentialLoginResult.Failure("Steam login session expired", retryable = false)
        if (pending.flow != Flow.CREDENTIALS) {
            return SteamCredentialLoginResult.Failure("This is not a credential login session", retryable = false)
        }
        if (code.isBlank()) {
            return SteamCredentialLoginResult.Failure("Steam Guard code is required", retryable = false)
        }
        if (pending.challenges.isNotEmpty() && pending.challenges.none { it.confirmationType == confirmationType }) {
            return SteamCredentialLoginResult.Failure("Unsupported Steam verification method", retryable = false)
        }
        return try {
            val request = SteamProtoWriter().apply {
                writeUint64(1, parseUnsigned64AsSignedLong(pending.clientId) ?: error("Invalid Steam client ID"))
                writeFixed64(2, pending.steamId.toLongOrNull() ?: error("Invalid Steam ID"))
                writeString(3, code.trim())
                writeVarint(4, confirmationType.toLong())
            }
            try {
                callProtobuf("IAuthenticationService", "UpdateAuthSessionWithSteamGuardCode", request)
            } catch (failure: SteamAuthApiException) {
                if (failure.eResult != ERESULT_DUPLICATE_REQUEST) throw failure
            }
            pollCredentialTokens(pendingSessionId, pending, MAX_INITIAL_POLL_ATTEMPTS)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            failure.toCredentialFailure()
        }
    }

    override suspend fun pollCredentialLogin(pendingSessionId: String): SteamCredentialLoginResult {
        val pending = pendingSessions[pendingSessionId]
            ?: return SteamCredentialLoginResult.Failure("Steam login session expired", retryable = false)
        if (pending.flow != Flow.CREDENTIALS) {
            return SteamCredentialLoginResult.Failure("This is not a credential login session", retryable = false)
        }
        return try {
            pollCredentialTokens(pendingSessionId, pending, maxAttempts = 1)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            failure.toCredentialFailure()
        }
    }

    override suspend fun beginQrLogin(): SteamQrLoginResult {
        return try {
            val request = SteamProtoWriter().apply {
                writeString(1, DEVICE_FRIENDLY_NAME)
                writeVarint(2, PLATFORM_TYPE_MOBILE_APP)
                writeMessage(3, authDeviceDetails())
                writeString(4, WEBSITE_ID)
            }
            val fields = SteamProtoReader(
                callProtobuf("IAuthenticationService", "BeginAuthSessionViaQR", request),
            ).parseAll()
            val clientId = fields.firstUnsignedString(1)
            val challengeUrl = fields.firstString(2)
            val requestId = fields.firstBytes(3)?.let(Base64.getEncoder()::encodeToString)
            if (clientId.isNullOrBlank() || challengeUrl.isNullOrBlank() || requestId.isNullOrBlank()) {
                SteamQrLoginResult.Failure("Could not create a Steam QR login session")
            } else {
                val pendingId = UUID.randomUUID().toString()
                pendingSessions[pendingId] = PendingSession(
                    flow = Flow.QR,
                    accountName = "",
                    clientId = clientId,
                    requestId = requestId,
                    steamId = "",
                    challenges = fields.allowedConfirmations(5),
                    challengeUrl = challengeUrl,
                )
                SteamQrLoginResult.ChallengeRequired(pendingId, challengeUrl)
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            failure.toQrFailure()
        }
    }

    override suspend fun pollQrLogin(pendingSessionId: String): SteamQrLoginResult {
        val pending = pendingSessions[pendingSessionId]
            ?: return SteamQrLoginResult.Failure("Steam QR login session expired", retryable = false)
        if (pending.flow != Flow.QR) {
            return SteamQrLoginResult.Failure("This is not a Steam QR login session", retryable = false)
        }
        return try {
            val fields = pollFields(pending)
            val nextClientId = fields.firstUnsignedString(1) ?: pending.clientId
            val nextUrl = fields.firstString(2) ?: pending.challengeUrl
            val accessToken = fields.firstString(4)
            val refreshToken = fields.firstString(3)
            if (!accessToken.isNullOrBlank() || !refreshToken.isNullOrBlank()) {
                val session = resolveAuthenticatedSession(
                    steamId = pending.steamId,
                    accountName = fields.firstString(6).orEmpty(),
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                ) ?: return SteamQrLoginResult.Failure("Steam login succeeded but no usable session token was returned")
                pendingSessions.remove(pendingSessionId)
                SteamQrLoginResult.Ready(session)
            } else {
                val updated = pending.copy(clientId = nextClientId, challengeUrl = nextUrl)
                pendingSessions[pendingSessionId] = updated
                SteamQrLoginResult.ChallengeRequired(pendingSessionId, nextUrl)
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            failure.toQrFailure()
        }
    }

    override suspend fun refreshSession(
        steamId: String,
        refreshToken: String,
    ): SteamAuthenticatedSession? {
        if (steamId.isBlank() || refreshToken.isBlank()) return null
        return try {
            generateAccessToken(steamId, refreshToken, accountName = steamId)?.also { refreshed ->
                // Bind the authoritative HTTPS response to the reviewed account. This is a
                // subject consistency check, not a replacement for server authentication.
                require(steamIdFromJwt(refreshed.accessToken) == steamId) { "Steam refreshed account mismatch" }
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun revokeDevice(session: SteamSession, tokenId: String, accountName: String, password: String) {
        require(session.hasRealSteamId && session.sharedSecret.isNotBlank())
        val target = requireNotNull(tokenId.toULongOrNull()).also { require(it > 0u) }.toLong()
        val result = beginCredentialLoginInternal(accountName, password, deferPolling = true)
        val challenge = result as? SteamCredentialLoginResult.ChallengeRequired ?: error("Steam device authentication failed")
        val pendingId = challenge.pendingSessionId
        try {
            val pending = requireNotNull(pendingSessions[pendingId])
            require(pending.steamId == session.steamId) { "Steam account mismatch" }
            require(pending.challenges.isEmpty() || pending.challenges.any { it.confirmationType == SteamLoginChallenge.DEVICE_CODE })
            val seconds = currentEpochSeconds()
            val remaining = 30 - seconds % 30
            if (remaining <= 2) delay((remaining + 1) * 1000)
            val code = com.monicapass.kmp.domain.evaluateVaultOtp(com.monicapass.kmp.domain.VaultAuthenticatorData(
                secret = "steam://" + session.sharedSecret, otpType = com.monicapass.kmp.domain.VaultOtpType.STEAM,
                steamSharedSecretBase64 = session.sharedSecret), currentEpochSeconds()).code
            require(!code.isNullOrBlank())
            callProtobuf("IAuthenticationService", "UpdateAuthSessionWithSteamGuardCode", SteamProtoWriter().apply {
                writeUint64(1, requireNotNull(parseUnsigned64AsSignedLong(pending.clientId)))
                writeFixed64(2, session.steamId.toLong()); writeString(3, code)
                writeVarint(4, SteamLoginChallenge.DEVICE_CODE.toLong())
            }, requireAcknowledgement = true)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            // This polling request performs the targeted revocation. Send it once; an unknown reply is never replayed.
            val fields = SteamProtoReader(callProtobuf("IAuthenticationService", "PollAuthSessionStatus", SteamProtoWriter().apply {
                writeUint64(1, requireNotNull(parseUnsigned64AsSignedLong(pending.clientId)))
                writeBytes(2, requireNotNull(decodeRequestId(pending.requestId)))
                writeFixed64(3, target)
            }, requireAcknowledgement = true)).parseAll()
            val access = requireNotNull(fields.firstString(4)) { "Unconfirmed Steam device revocation" }
            val refresh = requireNotNull(fields.firstString(3)) { "Unconfirmed Steam device revocation" }
            callProtobuf("IAuthenticationService", "RevokeToken", SteamProtoWriter().apply {
                writeString(1, refresh); writeVarint(2, 1)
            }, accessToken = access, requireAcknowledgement = true)
        } finally { pendingSessions.remove(pendingId) }
    }

    override fun cancel(pendingSessionId: String) {
        pendingSessions.remove(pendingSessionId)
    }

    private suspend fun pollCredentialTokens(
        pendingSessionId: String,
        pending: PendingSession,
        maxAttempts: Int,
    ): SteamCredentialLoginResult {
        var current = pending
        repeat(maxAttempts.coerceAtLeast(1)) { attempt ->
            val fields = pollFields(current)
            fields.firstUnsignedString(1)?.let { clientId ->
                current = current.copy(clientId = clientId)
                pendingSessions[pendingSessionId] = current
            }
            val accessToken = fields.firstString(4)
            val refreshToken = fields.firstString(3)
            if (!accessToken.isNullOrBlank() || !refreshToken.isNullOrBlank()) {
                val session = resolveAuthenticatedSession(
                    steamId = current.steamId,
                    accountName = fields.firstString(6).orEmpty().ifBlank { current.accountName },
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                ) ?: return SteamCredentialLoginResult.Failure("Steam login succeeded but no usable session token was returned")
                pendingSessions.remove(pendingSessionId)
                return SteamCredentialLoginResult.Ready(session)
            }
            if (attempt < maxAttempts - 1) delay(POLL_INTERVAL_MILLIS)
        }
        return current.asCredentialChallenge(pendingSessionId)
    }

    private suspend fun pollFields(pending: PendingSession): List<SteamProtoField> {
        val request = SteamProtoWriter().apply {
            writeUint64(1, parseUnsigned64AsSignedLong(pending.clientId) ?: error("Invalid Steam client ID"))
            writeBytes(2, decodeRequestId(pending.requestId) ?: error("Invalid Steam request ID"))
        }
        return SteamProtoReader(
            callProtobuf("IAuthenticationService", "PollAuthSessionStatus", request),
        ).parseAll()
    }

    private suspend fun resolveAuthenticatedSession(
        steamId: String,
        accountName: String,
        accessToken: String?,
        refreshToken: String?,
    ): SteamAuthenticatedSession? {
        val resolvedSteamId = steamId.takeIf { it.matches(STEAM_ID_PATTERN) }
            ?: steamIdFromJwt(refreshToken)
            ?: steamIdFromJwt(accessToken)
            ?: return null
        if (!accessToken.isNullOrBlank()) {
            return SteamAuthenticatedSession(
                steamId = resolvedSteamId,
                accountName = accountName.ifBlank { resolvedSteamId },
                accessToken = accessToken,
                refreshToken = refreshToken.orEmpty(),
            )
        }
        return refreshToken?.takeIf(String::isNotBlank)?.let {
            generateAccessToken(resolvedSteamId, it, accountName.ifBlank { resolvedSteamId })
        }
    }

    private suspend fun generateAccessToken(
        steamId: String,
        refreshToken: String,
        accountName: String,
    ): SteamAuthenticatedSession? {
        val request = SteamProtoWriter().apply {
            writeString(1, refreshToken)
            writeFixed64(2, steamId.toLongOrNull() ?: return null)
        }
        val fields = SteamProtoReader(
            callProtobuf(
                iface = "IAuthenticationService",
                method = "GenerateAccessTokenForApp",
                request = request,
            ),
        ).parseAll()
        val accessToken = fields.firstString(1)?.takeIf(String::isNotBlank) ?: return null
        return SteamAuthenticatedSession(
            steamId = steamId,
            accountName = accountName,
            accessToken = accessToken,
            refreshToken = fields.firstString(2)?.takeIf(String::isNotBlank) ?: refreshToken,
        )
    }

    private fun authDeviceDetails(): SteamProtoWriter = SteamProtoWriter().apply {
        writeString(1, DEVICE_FRIENDLY_NAME)
        writeVarint(2, PLATFORM_TYPE_MOBILE_APP)
        writeVarint(3, TIME_ZONE_OFFSET_SECONDS)
        writeVarint(4, OS_TYPE_ANDROID)
    }

    private suspend fun getJson(path: String, query: Map<String, String>): JsonObject {
        val url = buildUrl(path, query)
        val response = transport.execute(
            SteamHttpRequest(
                method = "GET",
                url = url,
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept" to "application/json",
                ),
            ),
        )
        if (!response.isSuccessful || response.isRedirect) throw authFailure(response)
        return runCatching { json.parseToJsonElement(response.body.decodeToString()).jsonObject }
            .getOrElse { throw SteamNetworkException("Steam authentication JSON could not be parsed", it) }
    }

    private suspend fun callProtobuf(
        iface: String,
        method: String,
        request: SteamProtoWriter,
        accessToken: String? = null,
        requireAcknowledgement: Boolean = false,
    ): ByteArray {
        require(iface.matches(SAFE_API_COMPONENT) && method.matches(SAFE_API_COMPONENT)) { "Invalid Steam API method" }
        val encoded = Base64.getEncoder().encodeToString(request.toByteArray())
        val body = formEncode(mapOf("input_protobuf_encoded" to encoded)).encodeToByteArray()
        return try {
            val response = transport.execute(
                SteamHttpRequest(
                    method = "POST",
                    url = "https://$AUTH_HOST/$iface/$method/v1/" + (accessToken?.let { "?access_token=" + urlEncode(it) } ?: ""),
                    headers = mapOf(
                        "User-Agent" to PROTO_USER_AGENT,
                        "Accept" to "application/json, text/plain, */*",
                        "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                    ),
                    body = body,
                ),
            )
            val eResult = response.header("x-eresult")?.toIntOrNull() ?: if (requireAcknowledgement) -1 else ERESULT_OK
            if (!response.isSuccessful || response.isRedirect || eResult != ERESULT_OK) {
                throw SteamAuthApiException(
                    response.header("x-error_message")
                        ?: "Steam API request failed: $iface/$method (HTTP ${response.statusCode}, EResult $eResult)",
                    eResult,
                )
            }
            response.body
        } finally {
            body.fill(0)
        }
    }

    private fun encryptPassword(password: String, modulusHex: String, exponentHex: String): String? = runCatching {
        val modulus = BigInteger(modulusHex, 16)
        val exponent = BigInteger(exponentHex, 16)
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val plaintext = password.encodeToByteArray()
        try {
            Base64.getEncoder().encodeToString(cipher.doFinal(plaintext))
        } finally {
            plaintext.fill(0)
        }
    }.getOrNull()

    private fun buildUrl(path: String, query: Map<String, String>): String {
        require(path.startsWith('/') && !path.contains("..")) { "Invalid Steam API path" }
        val suffix = if (query.isEmpty()) "" else query.entries.joinToString("&", prefix = "?") { (key, value) ->
            "${urlEncode(key)}=${urlEncode(value)}"
        }
        return "https://$AUTH_HOST$path$suffix"
    }

    private fun formEncode(values: Map<String, String>): String = values.entries.joinToString("&") { (key, value) ->
        "${urlEncode(key)}=${urlEncode(value)}"
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun authFailure(response: SteamHttpResponse): SteamAuthApiException {
        val eResult = response.header("x-eresult")?.toIntOrNull()
        val message = response.header("x-error_message")
            ?: if (response.isRedirect) "Steam authentication redirect was blocked" else "Steam authentication failed: HTTP ${response.statusCode}"
        return SteamAuthApiException(message, eResult)
    }

    private fun Throwable.toCredentialFailure(): SteamCredentialLoginResult.Failure = SteamCredentialLoginResult.Failure(
        message = mapEresult((this as? SteamAuthApiException)?.eResult) ?: message ?: "Steam login failed",
        retryable = (this as? SteamAuthApiException)?.eResult !in setOf(ERESULT_INVALID_PASSWORD),
    )

    private fun Throwable.toQrFailure(): SteamQrLoginResult.Failure = SteamQrLoginResult.Failure(
        message = mapEresult((this as? SteamAuthApiException)?.eResult) ?: message ?: "Steam QR login failed",
        retryable = true,
    )

    private fun PendingSession.asCredentialChallenge(pendingId: String) = SteamCredentialLoginResult.ChallengeRequired(
        pendingSessionId = pendingId,
        steamId = steamId,
        challenges = challenges,
    )

    private fun List<SteamProtoField>.firstString(number: Int): String? = firstOrNull { it.number == number }
        ?.asString
        ?.takeIf(String::isNotBlank)

    private fun List<SteamProtoField>.firstBytes(number: Int): ByteArray? = firstOrNull { it.number == number }
        ?.bytes
        ?.takeIf { it.isNotEmpty() }

    private fun List<SteamProtoField>.firstUnsignedString(number: Int): String? = firstOrNull { it.number == number }
        ?.asLong
        ?.takeIf { it != 0L }
        ?.let(::unsignedLongToString)

    private fun List<SteamProtoField>.allowedConfirmations(fieldNumber: Int): List<SteamLoginChallenge> =
        filter { it.number == fieldNumber && it.bytes != null }.mapNotNull { field ->
            val nested = runCatching { SteamProtoReader(field.bytes ?: return@mapNotNull null).parse() }.getOrNull()
                ?: return@mapNotNull null
            val type = nested[1]?.asInt ?: return@mapNotNull null
            if (type == 0) return@mapNotNull null
            SteamLoginChallenge(type, nested[2]?.asString.orEmpty())
        }

    private fun decodeRequestId(value: String): ByteArray? {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return null
        return listOf(Base64.getDecoder(), Base64.getUrlDecoder()).firstNotNullOfOrNull { decoder ->
            runCatching { decoder.decode(trimmed.withBase64Padding()) }.getOrNull()?.takeIf { it.isNotEmpty() }
        } ?: decodeHex(trimmed)
    }

    private fun decodeHex(value: String): ByteArray? {
        if (value.length % 2 != 0 || value.any { !it.isDigit() && it.lowercaseChar() !in 'a'..'f' }) return null
        return value.chunked(2).map { it.toInt(16).toByte() }.toByteArray().takeIf { it.isNotEmpty() }
    }

    private fun String.withBase64Padding(): String = this + "=".repeat((4 - length % 4) % 4)

    private fun parseUnsigned64AsSignedLong(value: String): Long? {
        val number = runCatching { BigInteger(value.trim()) }.getOrNull() ?: return null
        if (number < BigInteger.ZERO || number > UNSIGNED_LONG_MAX) return null
        return if (number > SIGNED_LONG_MAX) number.subtract(UNSIGNED_LONG_BASE).longValueExact() else number.longValueExact()
    }

    private fun unsignedLongToString(value: Long): String = if (value >= 0) {
        value.toString()
    } else {
        BigInteger.valueOf(value).add(UNSIGNED_LONG_BASE).toString()
    }

    private fun steamIdFromJwt(token: String?): String? {
        val payload = token?.split('.')?.getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
        return runCatching {
            val decoded = Base64.getUrlDecoder().decode(payload.withBase64Padding()).decodeToString()
            json.parseToJsonElement(decoded).jsonObject["sub"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.matches(STEAM_ID_PATTERN) }
        }.getOrNull()
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)

    private fun mapEresult(eResult: Int?): String? = when (eResult) {
        ERESULT_OK, null -> null
        ERESULT_INVALID_PASSWORD -> "Steam account name or password is incorrect"
        20 -> "Steam login session conflict; try again later"
        63 -> "Steam requires additional verification"
        65, 88, 89 -> "Steam verification code is invalid or expired"
        else -> "Steam login failed (EResult $eResult)"
    }

    private class SteamAuthApiException(message: String, val eResult: Int?) : Exception(message)

    companion object {
        private const val AUTH_HOST = "api.steampowered.com"
        private const val USER_AGENT = "Mozilla/5.0 (Monica KMP)"
        private const val PROTO_USER_AGENT = "okhttp/4.9.2"
        private const val DEVICE_FRIENDLY_NAME = "Monica KMP"
        private const val WEBSITE_ID = "Mobile"
        private const val PLATFORM_TYPE_MOBILE_APP = 3L
        private const val PERSISTENCE_PERSISTENT = 1L
        private const val QOS_LEVEL = 2L
        private const val TIME_ZONE_OFFSET_SECONDS = -500L
        private const val OS_TYPE_ANDROID = 528L
        private const val ERESULT_OK = 1
        private const val ERESULT_INVALID_PASSWORD = 5
        private const val ERESULT_DUPLICATE_REQUEST = 29
        private const val MAX_INITIAL_POLL_ATTEMPTS = 10
        private const val POLL_INTERVAL_MILLIS = 900L
        private val SAFE_API_COMPONENT = Regex("[A-Za-z0-9_]+")
        private val STEAM_ID_PATTERN = Regex("7656119\\d{10}")
        private val UNSIGNED_LONG_MAX: BigInteger = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)
        private val SIGNED_LONG_MAX: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)
        private val UNSIGNED_LONG_BASE: BigInteger = BigInteger.ONE.shiftLeft(64)

        internal fun isAllowedAuthHost(host: String?): Boolean = host.equals(AUTH_HOST, ignoreCase = true)
    }
}
