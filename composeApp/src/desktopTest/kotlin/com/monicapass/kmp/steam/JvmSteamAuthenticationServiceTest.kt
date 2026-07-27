package com.monicapass.kmp.steam

import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class JvmSteamAuthenticationServiceTest {
    @Test
    fun credentialLoginEncryptsPasswordAndCompletesSteamGuardChallenge() = runTest {
        val publicKey = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }
            .generateKeyPair().public as RSAPublicKey
        val beginPayload = SteamProtoWriter().apply {
            writeUint64(1, 1234L)
            writeBytes(2, byteArrayOf(1, 2, 3, 4))
            writeMessage(4, SteamProtoWriter().apply {
                writeVarint(1, SteamLoginChallenge.DEVICE_CODE.toLong())
                writeString(2, "Steam Guard")
            })
            writeUint64(5, STEAM_ID.toLong())
        }.toByteArray()
        val pollPayload = SteamProtoWriter().apply {
            writeString(3, "refresh-token")
            writeString(4, "access-token")
            writeString(6, "alice")
        }.toByteArray()
        val transport = QueueTransport(
            listOf(
                jsonResponse(
                    """{"response":{"publickey_mod":"${publicKey.modulus.toString(16)}","publickey_exp":"${publicKey.publicExponent.toString(16)}","timestamp":"1700000000"}}""",
                ),
                protoResponse(beginPayload),
                protoResponse(ByteArray(0)),
                protoResponse(pollPayload),
            ),
        )
        val service = JvmSteamAuthenticationService(transport)

        val begin = assertIs<SteamCredentialLoginResult.ChallengeRequired>(
            service.beginCredentialLogin("alice", "super-secret"),
        )
        assertEquals(SteamLoginChallenge.DEVICE_CODE, begin.challenges.single().confirmationType)
        val ready = assertIs<SteamCredentialLoginResult.Ready>(
            service.submitCredentialCode(begin.pendingSessionId, "ABCDE", SteamLoginChallenge.DEVICE_CODE),
        )

        assertEquals(STEAM_ID, ready.session.steamId)
        assertEquals("alice", ready.session.accountName)
        assertEquals("access-token", ready.session.accessToken)
        assertEquals("refresh-token", ready.session.refreshToken)
        assertTrue(transport.requests[0].url.contains("GetPasswordRSAPublicKey"))
        assertTrue(transport.requests[1].url.contains("BeginAuthSessionViaCredentials"))
        assertFalse(transport.requests[1].body!!.decodeToString().contains("super-secret"))
        assertTrue(transport.requests[2].url.contains("UpdateAuthSessionWithSteamGuardCode"))
        assertTrue(transport.requests[3].url.contains("PollAuthSessionStatus"))
    }

    @Test
    fun qrLoginRotatesChallengeAndResolvesSteamIdFromJwt() = runTest {
        val beginPayload = SteamProtoWriter().apply {
            writeUint64(1, 42L)
            writeString(2, "https://s.team/q/first")
            writeBytes(3, byteArrayOf(9, 8, 7))
        }.toByteArray()
        val pendingPayload = SteamProtoWriter().apply {
            writeUint64(1, 43L)
            writeString(2, "https://s.team/q/second")
        }.toByteArray()
        val readyPayload = SteamProtoWriter().apply {
            writeString(3, "refresh-token")
            writeString(4, jwt(STEAM_ID))
            writeString(6, "qr-account")
        }.toByteArray()
        val transport = QueueTransport(
            listOf(protoResponse(beginPayload), protoResponse(pendingPayload), protoResponse(readyPayload)),
        )
        val service = JvmSteamAuthenticationService(transport)

        val begin = assertIs<SteamQrLoginResult.ChallengeRequired>(service.beginQrLogin())
        assertEquals("https://s.team/q/first", begin.challengeUrl)
        val pending = assertIs<SteamQrLoginResult.ChallengeRequired>(service.pollQrLogin(begin.pendingSessionId))
        assertEquals("https://s.team/q/second", pending.challengeUrl)
        val ready = assertIs<SteamQrLoginResult.Ready>(service.pollQrLogin(begin.pendingSessionId))

        assertEquals(STEAM_ID, ready.session.steamId)
        assertEquals("qr-account", ready.session.accountName)
        assertTrue(transport.requests.all { it.url.startsWith("https://api.steampowered.com/") })
    }

    @Test
    fun refreshSessionUsesRefreshTokenWithoutExposingItInUrl() = runTest {
        val response = SteamProtoWriter().apply {
            writeString(1, "new-access")
            writeString(2, "new-refresh")
        }.toByteArray()
        val transport = QueueTransport(listOf(protoResponse(response)))
        val service = JvmSteamAuthenticationService(transport)

        val refreshed = service.refreshSession(STEAM_ID, "old-refresh")

        assertEquals("new-access", refreshed?.accessToken)
        assertEquals("new-refresh", refreshed?.refreshToken)
        assertFalse(transport.requests.single().url.contains("old-refresh"))
        assertFalse(transport.requests.single().body!!.decodeToString().contains("old-refresh"))
    }

    @Test
    fun authenticationTransportAllowsOnlyTheOfficialApiHost() {
        assertTrue(JvmSteamAuthenticationService.isAllowedAuthHost("api.steampowered.com"))
        assertFalse(JvmSteamAuthenticationService.isAllowedAuthHost("steamcommunity.com"))
        assertFalse(JvmSteamAuthenticationService.isAllowedAuthHost("api.steampowered.com.evil.example"))
    }

    @Test
    fun coroutineCancellationIsNotConvertedIntoLoginFailure() = runTest {
        val service = JvmSteamAuthenticationService(
            object : SteamHttpTransport {
                override suspend fun execute(request: SteamHttpRequest): SteamHttpResponse {
                    throw CancellationException("vault locked")
                }
            },
        )

        assertFailsWith<CancellationException> {
            service.beginCredentialLogin("alice", "super-secret")
        }
    }

    private fun jsonResponse(body: String) = SteamHttpResponse(
        statusCode = 200,
        body = body.encodeToByteArray(),
    )

    private fun protoResponse(body: ByteArray) = SteamHttpResponse(
        statusCode = 200,
        headers = mapOf("x-eresult" to listOf("1")),
        body = body,
    )

    private fun jwt(steamId: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("{}".encodeToByteArray())
        val payload = encoder.encodeToString("""{"sub":"$steamId"}""".encodeToByteArray())
        return "$header.$payload.signature"
    }

    private class QueueTransport(private val responses: List<SteamHttpResponse>) : SteamHttpTransport {
        val requests = mutableListOf<SteamHttpRequest>()
        private var index = 0

        override suspend fun execute(request: SteamHttpRequest): SteamHttpResponse {
            requests += request
            return responses[index++].copy(requestUrl = request.url)
        }
    }

    private companion object {
        const val STEAM_ID = "76561198000000000"
    }
}
