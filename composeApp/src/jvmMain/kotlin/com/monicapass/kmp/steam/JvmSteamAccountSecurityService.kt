package com.monicapass.kmp.steam

import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Steam protobuf account APIs, adapted from the Android implementation with strict response checks. */
class JvmSteamAccountSecurityService(
    private val transport: SteamHttpTransport = JvmSteamHttpTransport(
        maxResponseBytes = 2 * 1024 * 1024, allowedHost = { it == "api.steampowered.com" }),
) : SteamAccountSecurityService {
    override suspend fun pendingLogins(session: SteamSession): List<SteamPendingLogin> {
        val fields = call(session, "IAuthenticationService", "GetAuthSessionsForAccount", SteamProtoWriter(), useGet = true)
        val ids = fields.filter { it.number == 1 }.flatMap { field ->
            when (field.wireType) {
                0 -> listOf(requireNotNull(field.varint).toULong().toString())
                2 -> SteamProtoReader.decodePackedVarints(requireNotNull(field.bytes)).map { it.toULong().toString() }
                else -> error("Invalid Steam login collection")
            }
        }
        require(ids.size <= 100 && ids.distinct().size == ids.size)
        return ids.map { sessionInfo(session, it) }
    }

    override suspend fun inspectQr(session: SteamSession, raw: String): SteamPendingLogin {
        val (version, id) = parseQr(raw)
        return sessionInfo(session, id).also { require(it.version == version) { "Steam login challenge changed" } }
    }

    private suspend fun sessionInfo(session: SteamSession, clientId: String): SteamPendingLogin {
        val fields = call(session, "IAuthenticationService", "GetAuthSessionInfo", SteamProtoWriter().apply {
            writeVarint(1, unsignedId(clientId))
        }).associateBy { it.number }
        val version = requireNotNull(fields[8]?.varint).also { require(it in 0..65535) }.toInt()
        val device = fields[7]?.asString.orEmpty()
        val ip = fields[1]?.asString.orEmpty()
        require(device.isNotBlank() && ip.isNotBlank()) { "Incomplete Steam login details" }
        return SteamPendingLogin(clientId, version, ip, fields[3]?.asString.orEmpty(), fields[5]?.asString.orEmpty(), device)
    }

    override suspend fun respondLogin(session: SteamSession, login: SteamPendingLogin, approve: Boolean) {
        // A changed target must be displayed and reviewed again. This cannot remove cross-client races.
        require(sessionInfo(session, login.clientId) == login) { "Steam login details changed" }
        currentCoroutineContext().ensureActive()
        val signature = loginSignature(session.sharedSecret, login.version, unsignedId(login.clientId), unsignedId(session.steamId))
        try {
            val result = call(session, "IAuthenticationService", "UpdateAuthSessionWithMobileConfirmation", SteamProtoWriter().apply {
                writeVarint(1, login.version.toLong()); writeVarint(2, unsignedId(login.clientId))
                writeFixed64(3, unsignedId(session.steamId)); writeBytes(4, signature)
                writeBool(5, approve); writeVarint(6, 1)
            })
            result.singleOrNull { it.number == 1 }?.let { require(it.varint == 1L) }
        } finally { signature.fill(0) }
    }

    override suspend fun authorizedDevices(session: SteamSession): List<SteamAuthorizedDevice> {
        val fields = call(session, "IAuthenticationService", "EnumerateTokens", SteamProtoWriter().apply { writeBool(1, false) })
        val current = fields.singleOrNull { it.number == 2 }?.fixed64Id()
        val devices = fields.filter { it.number == 1 }.map { row ->
            require(row.wireType == 2)
            val data = SteamProtoReader(requireNotNull(row.bytes)).parse()
            val id = requireNotNull(data[1]).fixed64Id()
            val name = data[2]?.asString.orEmpty()
            require(name.isNotBlank())
            SteamAuthorizedDevice(id, name, data[4]?.asInt ?: 0, data[5]?.asLong == 1L,
                data[9]?.bytes?.let(::usage), data[10]?.bytes?.let(::usage), id == current)
        }
        require(devices.size <= 1000 && devices.map { it.tokenId }.distinct().size == devices.size)
        return devices
    }

    override suspend fun removeAuthenticator(session: SteamSession) {
        require(session.revocationCode.isNotBlank()) { "Steam revocation code is required" }
        val fields = call(session, "ITwoFactorService", "RemoveAuthenticator", SteamProtoWriter().apply {
            writeString(2, session.revocationCode)
        })
        require(fields.singleOrNull { it.number == 1 }?.varint == 1L) { "Steam did not confirm authenticator removal" }
    }

    private fun usage(bytes: ByteArray): SteamAuthorizedDeviceUsage {
        val fields = SteamProtoReader(bytes).parse()
        return SteamAuthorizedDeviceUsage(fields[1]?.asLong ?: 0, fields[4]?.asString.orEmpty(),
            fields[5]?.asString.orEmpty(), fields[6]?.asString.orEmpty())
    }

    private fun SteamProtoField.fixed64Id(): String {
        require(wireType == 1 && bytes?.size == 8)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).long.toULong().toString().also { unsignedId(it) }
    }

    private suspend fun call(session: SteamSession, iface: String, method: String, request: SteamProtoWriter,
        useGet: Boolean = false): List<SteamProtoField> {
        require(session.hasRealSteamId && session.accessToken.isNotBlank())
        currentCoroutineContext().ensureActive()
        val protobuf = request.toByteArray()
        val encoded = try { Base64.getEncoder().encodeToString(protobuf) } finally { protobuf.fill(0) }
        val parameter = "input_protobuf_encoded=" + encode(encoded)
        val url = "https://api.steampowered.com/$iface/$method/v1/?access_token=" + encode(session.accessToken)
        val body = if (useGet) null else parameter.encodeToByteArray()
        try {
            val response = transport.execute(SteamHttpRequest(if (useGet) "GET" else "POST",
                url + if (useGet) "&$parameter" else "", mapOf("Content-Type" to "application/x-www-form-urlencoded",
                    "User-Agent" to "Monica-PC", "Accept" to "application/octet-stream"), body))
            require(response.isSuccessful && !response.isRedirect && response.header("x-eresult") == "1") {
                "Steam account request was not confirmed"
            }
            return try { SteamProtoReader(response.body).parseAll() } finally { response.body.fill(0) }
        } finally { body?.fill(0) }
    }

    companion object {
        internal fun parseQr(raw: String): Pair<Int, String> {
            require(raw.length <= 2048)
            val uri = URI(raw.trim())
            require(uri.scheme == "https" && uri.host in setOf("s.team", "steamcommunity.com", "www.steamcommunity.com") &&
                uri.userInfo == null && uri.port == -1 && uri.query == null && uri.fragment == null)
            val match = Regex("/q/([0-9]{1,5})/([0-9]{1,20})/?").matchEntire(uri.rawPath) ?: error("Invalid Steam QR link")
            val version = match.groupValues[1].toInt().also { require(it in 0..65535) }
            val id = match.groupValues[2].also { unsignedId(it) }
            return version to id
        }

        internal fun loginSignature(secret: String, version: Int, clientId: Long, steamId: Long): ByteArray {
            require(version in 0..65535)
            val key = Base64.getDecoder().decode(secret)
            require(key.size in 16..128)
            val payload = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN).putShort(version.toShort()).putLong(clientId).putLong(steamId).array()
            return try { Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(payload) } }
            finally { key.fill(0); payload.fill(0) }
        }
        private fun unsignedId(value: String): Long = requireNotNull(value.toULongOrNull()).also { require(it > 0u) }.toLong()
        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    }
}
