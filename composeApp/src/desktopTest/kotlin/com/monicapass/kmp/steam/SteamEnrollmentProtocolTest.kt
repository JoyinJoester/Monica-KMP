package com.monicapass.kmp.steam

import com.monicapass.kmp.exchange.SteamMaFileParser
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class SteamEnrollmentProtocolTest {
    private val draft = SteamEnrollment("new", SteamAuthenticatedSession("76561198000000000", "alice", "access", "refresh"),
        "android:12345678-1234-1234-1234-123456789abc", 100)
    private fun response() = SteamProtoWriter().apply {
        writeBytes(1, ByteArray(20) { (it + 1).toByte() }); writeFixed64(2, -1L)
        writeString(3, "R12345"); writeBytes(8, ByteArray(20) { (it + 2).toByte() })
        writeVarint(10, 1); writeVarint(12, 3)
    }.toByteArray()

    @Test fun activationPreservesFullUnsignedSerialAndExactSecretsAndUsesEmailFlag() {
        val result = assertIs<SteamEnrollmentStart.Activation>(SteamEnrollmentProtocol.parseBegin(draft, response()))
        val payload = SteamMaFileParser.parse(result.payload.encodeToByteArray(), "activation.maFile")
        assertEquals("18446744073709551615", payload.serialNumber)
        assertEquals(draft.session.steamId, payload.steamId)
        assertEquals("R12345", payload.revocationCode)
        assertEquals(draft.deviceId, payload.deviceId)
        val pending = draft.copy(stage = SteamEnrollmentStage.FINALIZING, payload = result.payload, confirmationType = 3)
        val fields = SteamProtoReader(SteamEnrollmentProtocol.finishRequest(pending, "AB1234", 1_700_000_000).toByteArray()).parse()
        assertEquals(0L, fields[6]!!.asLong)
        assertEquals("AB1234", fields[4]!!.asString)
        assertEquals(5, fields[2]!!.asString.length)
        assertEquals(1, SteamProtoReader(SteamEnrollmentProtocol.beginRequest(draft, 1_700_000_000).toByteArray()).parse()[4]!!.asInt)
        assertFalse(draft.toString().contains("access"))
    }

    @Test fun missingDuplicateTruncatedAndUnacknowledgedActivationResponsesAreRejected() {
        for (bytes in listOf(byteArrayOf(), response() + SteamProtoWriter().apply { writeVarint(10, 1) }.toByteArray(),
            response().dropLast(1).toByteArray(), SteamProtoWriter().apply { writeVarint(10, 1); writeVarint(12, 3) }.toByteArray())) {
            assertFails { SteamEnrollmentProtocol.parseBegin(draft, bytes) }
        }
        assertIs<SteamEnrollmentStart.Rejected>(SteamEnrollmentProtocol.parseBegin(draft, SteamProtoWriter().apply { writeVarint(10, 29) }.toByteArray()))
        assertFails { SteamEnrollmentProtocol.parseFinish(byteArrayOf()) }
        assertEquals(SteamEnrollmentFinish.Confirmed, SteamEnrollmentProtocol.parseFinish(SteamProtoWriter().apply { writeBool(1, true) }.toByteArray()))
        assertEquals(SteamEnrollmentFinish.CodeRequired(89), SteamEnrollmentProtocol.parseFinish(SteamProtoWriter().apply { writeBool(1, false); writeVarint(4, 89) }.toByteArray()))
    }

    @Test fun nativeTransportWritesOnceAndRequiresExplicitServerAcknowledgement() = runTest {
        var requests = 0
        val service = JvmSteamAuthenticationService(object : SteamHttpTransport {
            override suspend fun execute(request: SteamHttpRequest): SteamHttpResponse {
                requests++; assertTrue(request.url.contains("/ITwoFactorService/AddAuthenticator/"))
                return SteamHttpResponse(200, emptyMap(), response())
            }
        })
        assertFails { service.beginAuthenticator(draft) }
        assertEquals(1, requests)
        val acknowledged = JvmSteamAuthenticationService(object : SteamHttpTransport {
            override suspend fun execute(request: SteamHttpRequest) = SteamHttpResponse(200, mapOf("x-eresult" to listOf("1")), response())
        })
        assertIs<SteamEnrollmentStart.Activation>(acknowledged.beginAuthenticator(draft))
    }
}
