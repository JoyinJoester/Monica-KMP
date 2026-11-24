package com.monicapass.kmp.exchange

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SteamMaFileParserTest {
    @Test
    fun parsesStandardSdaMaFileFields() {
        val payload = SteamMaFileParser.parse(
            bytes = """
                {
                  "account_name": "alice",
                  "steamid": "76561198000000000",
                  "device_id": "android:1234",
                  "serial_number": "SERIAL",
                  "shared_secret": "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=",
                  "identity_secret": "identity",
                  "revocation_code": "R12345",
                  "token_gid": "token",
                  "access_token": "access",
                  "refresh_token": "refresh",
                  "steamLoginSecure": "76561198000000000||access",
                  "sessionid": "session"
                }
            """.trimIndent().encodeToByteArray(),
            fileName = "76561198000000000.maFile",
        )

        assertEquals("alice", payload.accountName)
        assertEquals("76561198000000000", payload.steamId)
        assertEquals("android:1234", payload.deviceId)
        assertEquals("SERIAL", payload.serialNumber)
        assertEquals("MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", payload.sharedSecretBase64)
        assertEquals("identity", payload.identitySecret)
        assertEquals("R12345", payload.revocationCode)
        assertEquals("token", payload.tokenGid)
        assertEquals("access", payload.accessToken)
        assertEquals("refresh", payload.refreshToken)
        assertEquals("76561198000000000||access", payload.steamLoginSecure)
        assertEquals("session", payload.sessionId)
    }

    @Test
    fun rejectsEncryptedPayloadWithoutManifestInsteadOfPretendingToImport() {
        assertFailsWith<IllegalArgumentException> {
            SteamMaFileParser.parse("encrypted-data".encodeToByteArray(), "account.maFile")
        }
    }
    @Test
    fun rejectsMalformedTruncatedAndNonCanonicalSharedSecrets() {
        listOf("!", "c2VjcmV0", "MTIzNDU2Nzg5MDEyMzQ1Njc4OTB=", "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA===").forEach { secret ->
            assertFailsWith<IllegalArgumentException> {
                SteamMaFileParser.parse("{\"shared_secret\":\"$secret\"}".encodeToByteArray(), "test.maFile")
            }
        }
    }

    @Test
    fun acceptsUnpaddedTwentyByteSharedSecret() {
        val payload = SteamMaFileParser.parse(
            "{\"shared_secret\":\"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA\"}".encodeToByteArray(), "test.maFile",
        )
        assertEquals("MTIzNDU2Nzg5MDEyMzQ1Njc4OTA", payload.sharedSecretBase64)
    }
}
