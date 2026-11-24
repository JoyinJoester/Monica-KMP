package com.monicapass.kmp.steam

import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.exchange.LocalSteamImportPolicy
import com.monicapass.kmp.exchange.SteamMaFileParser
import java.util.Base64
import kotlinx.serialization.json.*

/** One explicit remote write per invocation. Lost/malformed responses are never retried here. */
internal object SteamEnrollmentProtocol {
    fun beginRequest(value: SteamEnrollment, nowSeconds: Long): SteamProtoWriter {
        require(value.stage == SteamEnrollmentStage.REQUESTED && value.payload.isEmpty())
        require(value.session.steamId.matches(Regex("7656119[0-9]{10}")) && value.session.accessToken.isNotBlank())
        require(value.deviceId.matches(Regex("android:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))
        return SteamProtoWriter().apply {
            writeFixed64(1, value.session.steamId.toLong()); writeUint64(2, nowSeconds)
            writeVarint(4, 1); writeString(5, value.deviceId); writeString(6, "1"); writeVarint(8, 2)
        }
    }

    fun parseBegin(value: SteamEnrollment, bytes: ByteArray): SteamEnrollmentStart {
        val fields = uniqueFields(bytes)
        val status = fields.number(10)
        if (status in setOf(2, 29, 73, 84)) return SteamEnrollmentStart.Rejected(status)
        require(status == 1) { "Unacknowledged Steam enrollment" }
        val shared = fields[1]?.takeIf { it.wireType == 2 }?.bytes
        val identity = fields[8]?.takeIf { it.wireType == 2 }?.bytes
        require(shared?.size == 20 && identity?.size == 20) { "Incomplete Steam recovery material" }
        val serialBytes = requireNotNull(fields[2]?.takeIf { it.wireType == 1 }?.bytes)
        val serial = serialBytes.reversedArray().joinToString("") { "%02x".format(it.toInt() and 255) }
            .let { java.math.BigInteger(it, 16).toString() }
        require(serial != "0")
        val revocation = fields.string(3).also { require(it.matches(Regex("R[A-Za-z0-9]{4,64}"))) }
        val confirmType = fields.number(12).also { require(it in 1..3) { "Unsupported activation method" } }
        val payload = buildJsonObject {
            put("steamid", value.session.steamId); put("account_name", value.session.accountName)
            put("device_id", value.deviceId); put("serial_number", serial)
            put("shared_secret", Base64.getEncoder().encodeToString(shared))
            put("identity_secret", Base64.getEncoder().encodeToString(identity))
            put("revocation_code", revocation); put("fully_enrolled", false)
            put("access_token", value.session.accessToken); put("refresh_token", value.session.refreshToken)
            put("steamLoginSecure", value.session.steamLoginSecure)
            fields[4]?.let { put("uri", fields.string(4)) }
            fields[5]?.let { put("server_time", fields.numberLong(5).toString()) }
            fields[7]?.let { put("token_gid", fields.string(7)) }
            fields[9]?.takeIf { it.wireType == 2 }?.bytes?.let { put("secret_1", Base64.getEncoder().encodeToString(it)) }
        }.toString()
        return SteamEnrollmentStart.Activation(payload, confirmType, fields[11]?.let { fields.string(11) }.orEmpty())
    }

    fun finishRequest(value: SteamEnrollment, code: String, nowSeconds: Long): SteamProtoWriter {
        require(value.stage == SteamEnrollmentStage.FINALIZING && code.trim().matches(Regex("[A-Za-z0-9]{4,16}")))
        val bytes = value.payload.encodeToByteArray()
        val payload = try { SteamMaFileParser.parse(bytes, "enrollment.maFile") } finally { bytes.fill(0) }
        require(payload.steamId == value.session.steamId && payload.deviceId == value.deviceId && value.confirmationType in 1..3)
        val otp = generateVaultOtp(LocalSteamImportPolicy.credentials(payload), nowSeconds)
        require(otp.length == 5)
        return SteamProtoWriter().apply {
            writeFixed64(1, payload.steamId.toLong()); writeString(2, otp); writeUint64(3, nowSeconds)
            writeString(4, code.trim()); writeBool(6, value.confirmationType != 3)
        }
    }

    fun parseFinish(bytes: ByteArray): SteamEnrollmentFinish {
        val fields = uniqueFields(bytes)
        val success = fields.number(1)
        require(success in 0..1)
        val status = fields[4]?.let { fields.number(4) } ?: 0
        if (success == 1) { require(status in 0..1); return SteamEnrollmentFinish.Confirmed }
        val more = fields[2]?.let { fields.number(2) } ?: 0
        require(more in 0..1)
        if (status in setOf(88, 89) || more == 1) return SteamEnrollmentFinish.CodeRequired(status)
        error("Steam activation result is not confirmed")
    }

    private fun uniqueFields(bytes: ByteArray): Map<Int, SteamProtoField> {
        val fields = SteamProtoReader(bytes).parseAll()
        require(fields.map { it.number }.distinct().size == fields.size) { "Duplicate Steam activation field" }
        return fields.associateBy { it.number }
    }
    private fun Map<Int, SteamProtoField>.numberLong(id: Int) = requireNotNull(this[id]?.takeIf { it.wireType == 0 }?.varint)
    private fun Map<Int, SteamProtoField>.number(id: Int) = numberLong(id).also { require(it in 0..Int.MAX_VALUE) }.toInt()
    private fun Map<Int, SteamProtoField>.string(id: Int) = requireNotNull(this[id]?.takeIf { it.wireType == 2 }?.bytes)
        .decodeToString(throwOnInvalidSequence = true).also { require(it.length <= 4096 && '\u0000' !in it) }
}
