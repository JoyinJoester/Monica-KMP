package com.monicapass.kmp.steam

import java.net.URLDecoder
import java.util.Base64
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class JvmSteamAccountSecurityServiceTest {
    private val session = SteamSession("76561198000000000", "android:synthetic", "", "synthetic-token",
        sharedSecret = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", revocationCode = "R12345")
    private val login = SteamPendingLogin("18446744073709551615", 1, "192.0.2.1", "Test city", "XX", "Synthetic PC")

    @Test fun signatureMatchesIndependentLittleEndianVectorAndQrIsStrict() {
        assertEquals("89ec756eb680717d183612b17a5c92f14117c46f14188da98f417fc6e1f6e9bc",
            JvmSteamAccountSecurityService.loginSignature(session.sharedSecret, 1, -1, session.steamId.toLong()).joinToString("") { "%02x".format(it) })
        assertEquals(1 to login.clientId, JvmSteamAccountSecurityService.parseQr("https://s.team/q/1/${login.clientId}"))
        for (url in listOf("https://s.team.evil.example/q/1/1", "https://user@s.team/q/1/1", "http://s.team/q/1/1",
            "https://s.team:444/q/1/1", "https://s.team/q/1/0", "https://s.team/q/1/18446744073709551616",
            "https://s.team/q/1/1?redirect=x", "https://s.team/path/q/1/1", "https://s.team/q/65536/1")) {
            assertFails { JvmSteamAccountSecurityService.parseQr(url) }
        }
        assertFalse(session.toString().contains("synthetic-token"))
        assertFalse(session.toString().contains("R12345"))
    }

    @Test fun inspectIsReadOnlyAndApprovalRechecksDetailsThenSendsSignedRequestOnce() = runTest {
        val transport = Queue(info(), info(), ok())
        val service = JvmSteamAccountSecurityService(transport)
        val preview = service.inspectQr(session, "https://s.team/q/1/${login.clientId}")
        assertEquals(login, preview)
        assertEquals(1, transport.requests.size)
        assertTrue(transport.requests.single().url.contains("GetAuthSessionInfo"))
        service.respondLogin(session, preview, true)
        assertEquals(3, transport.requests.size)
        val request = transport.requests.last()
        assertTrue(request.url.contains("UpdateAuthSessionWithMobileConfirmation"))
        val fields = SteamProtoReader(Base64.getDecoder().decode(URLDecoder.decode(request.body!!.decodeToString().substringAfter('='), "UTF-8"))).parse()
        assertEquals(-1L, fields[2]?.varint)
        assertEquals(1L, fields[5]?.varint)
        assertContentEquals(JvmSteamAccountSecurityService.loginSignature(session.sharedSecret, 1, -1, session.steamId.toLong()), fields[4]?.bytes)
    }

    @Test fun changedPreviewOrMissingSuccessHeaderNeverAuthorizesOrReportsSuccess() = runTest {
        val changed = Queue(info("Different device"))
        assertFails { JvmSteamAccountSecurityService(changed).respondLogin(session, login, true) }
        assertEquals(1, changed.requests.size)
        for (response in listOf(SteamHttpResponse(200), SteamHttpResponse(302, mapOf("x-eresult" to listOf("1"))),
            SteamHttpResponse(200, mapOf("x-eresult" to listOf("5"))))) {
            assertFails { JvmSteamAccountSecurityService(Queue(response)).pendingLogins(session) }
        }
        assertFails { JvmSteamAccountSecurityService(Queue(info())).inspectQr(session, "https://s.team/q/2/${login.clientId}") }
    }

    @Test fun deviceFixed64IdsAndTimesRemainExactAndRemovalRequiresExplicitResult() = runTest {
        val bytes = SteamProtoWriter().apply {
            writeFixed64(2, -1)
            writeMessage(1, SteamProtoWriter().apply { writeFixed64(1, -1); writeString(2, "Synthetic PC");
                writeVarint(4, 2); writeBool(5, true)
                writeMessage(10, SteamProtoWriter().apply { writeVarint(1, 1800000000); writeString(4, "XX"); writeString(6, "Test") }) })
        }.toByteArray()
        val devices = JvmSteamAccountSecurityService(Queue(ok(bytes))).authorizedDevices(session)
        assertEquals(login.clientId, devices.single().tokenId); assertTrue(devices.single().isCurrent)
        assertEquals(1800000000L, devices.single().lastSeen?.timeSeconds)
        assertFails { JvmSteamAccountSecurityService(Queue(ok())).removeAuthenticator(session) }
        val transport = Queue(ok(SteamProtoWriter().apply { writeBool(1, true) }.toByteArray()))
        JvmSteamAccountSecurityService(transport).removeAuthenticator(session)
        assertEquals(1, transport.requests.size)
    }

    @Test fun truncatedAndOverflowingProtobufMustFailInsteadOfProducingEmptyReview() {
        for (bytes in listOf(byteArrayOf(8, -128), byteArrayOf(0), byteArrayOf(10, 127),
            byteArrayOf(8) + ByteArray(10) { -1 })) assertFails { SteamProtoReader(bytes).parseAll() }
        assertFails { SteamProtoReader.decodePackedVarints(byteArrayOf(-128)) }
    }

    private fun info(name: String = login.deviceName) = ok(SteamProtoWriter().apply {
        writeString(1, login.ip); writeString(3, login.city); writeString(5, login.country)
        writeString(7, name); writeVarint(8, login.version.toLong())
    }.toByteArray())
    private fun ok(bytes: ByteArray = byteArrayOf()) = SteamHttpResponse(200, mapOf("x-eresult" to listOf("1")), bytes)
    private class Queue(vararg responses: SteamHttpResponse) : SteamHttpTransport {
        val requests = mutableListOf<SteamHttpRequest>()
        val queue = responses.toMutableList()
        override suspend fun execute(request: SteamHttpRequest): SteamHttpResponse {
            requests += request.copy(body = request.body?.copyOf())
            return queue.removeAt(0)
        }
    }
}
