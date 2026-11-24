package com.monicapass.kmp.steam

import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.presentation.missingNativeSteamRaw
import com.monicapass.kmp.providers.mdbx.*
import kotlinx.serialization.json.*
import kotlin.test.*

class NativeSteamIdentityCodecTest {
    private val authenticated = SteamAuthenticatedSession("76561198000000001", "synthetic", "new-access")

    @Test fun missingIdentityAndLocalPlaceholderRetainSecretsUnknownFieldsAndOmittedRefresh() {
        for (raw in listOf(missingNativeSteamRaw, missingNativeSteamRaw.replaceFirst("{", "{\"monica_local_steamid\":\"monica-missing-steamid-0123456789abcdef\","))) {
            val original = SteamMaFileParser.parse(raw.toByteArray(), "native.maFile")
            val bytes = SteamMaFileSessionUpdate.completeIdentity(original, authenticated, 1024 * 1024)
            try {
                val next = SteamMaFileParser.parse(bytes, "native.maFile")
                assertEquals(authenticated.steamId, next.steamId)
                assertEquals("new-access", next.accessToken)
                assertEquals(original.refreshToken, next.refreshToken)
                assertEquals(original.sharedSecretBase64, next.sharedSecretBase64)
                assertEquals(original.identitySecret, next.identitySecret)
                assertEquals(original.deviceId, next.deviceId)
                assertEquals(original.sessionId, next.sessionId)
                assertEquals(original.revocationCode, next.revocationCode)
                assertEquals(Json.parseToJsonElement(raw).jsonObject["vendor"], Json.parseToJsonElement(next.rawJson).jsonObject["vendor"])
                assertFalse(next.rawJson.contains("monica-missing-steamid"))
            } finally { bytes.fill(0) }
        }
    }

    @Test fun realIdentityInvalidResultsAmbiguousJsonAndBoundsRejectCompletion() {
        val original = SteamMaFileParser.parse(missingNativeSteamRaw.toByteArray(), "native.maFile")
        assertFails { SteamMaFileSessionUpdate.completeIdentity(original.copy(steamId="76561198000000002"), authenticated, 1024 * 1024) }
        for (result in listOf(authenticated.copy(steamId="bad"), authenticated.copy(accountName=""), authenticated.copy(accessToken=""))) {
            assertFails { SteamMaFileSessionUpdate.completeIdentity(original, result, 1024 * 1024) }
        }
        assertFails { SteamMaFileSessionUpdate.completeIdentity(original, authenticated, 10) }
        assertFails { SteamMaFileSessionUpdate.completeIdentity(original.copy(rawJson=missingNativeSteamRaw.replace("\"large\":9007199254740993", "\"large\":1,\"large\":9007199254740993")), authenticated, 1024 * 1024) }
    }

    @Test fun equivalentMdbxWrappersKeepOuterMetadataAndUpdateDeclaredIdentity() {
        val raw = missingNativeSteamRaw.replaceFirst("{", "{\"monica_local_steamid\":\"monica-missing-steamid-0123456789abcdef\",")
        val wrapper = buildJsonObject {
            put("steamid", "monica-missing-steamid-0123456789abcdef")
            put("mafile_json", raw); put("maFile", Json.parseToJsonElement(raw)); put("future", "retained")
        }
        val item = MdbxItem("id", "folder", "steam-mafile", "Original", 1u, false)
        val change = MdbxSteamPayload.completeIdentity(MdbxDetail(item, wrapper.toString()), authenticated)
        val next = Json.parseToJsonElement(change.payload).jsonObject
        assertEquals(authenticated.steamId, next["steamid"]!!.jsonPrimitive.content)
        assertEquals(wrapper["future"], next["future"])
        assertEquals(Json.parseToJsonElement(next["mafile_json"]!!.jsonPrimitive.content), next["maFile"])
        assertEquals(authenticated.steamId, MdbxSteamPayload.decode(MdbxDetail(item, change.payload)).steamId)
        assertEquals(item.id, change.id); assertEquals(item.folderId, change.folder); assertEquals(item.title, change.title)
        assertTrue(change.uploads.isEmpty()); assertTrue(change.removed.isEmpty())
    }
}
