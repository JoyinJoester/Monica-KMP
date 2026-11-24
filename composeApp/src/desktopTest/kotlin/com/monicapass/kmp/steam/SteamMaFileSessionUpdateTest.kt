package com.monicapass.kmp.steam

import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.providers.mdbx.*
import kotlinx.serialization.json.*
import kotlin.test.*

class SteamMaFileSessionUpdateTest {
    private val raw = """{"SteamID":"76561198000000001","account_name":"synthetic","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","identity_secret":"identity","device_id":"android:device","sessionid":"cookie","revocation_code":"R123","accessToken":"old","refreshToken":"original-refresh","steam_login_secure":"old-cookie","vendor":{"large":9007199254740993,"array":[null,true,"\\\"{}"]},"session":{"SteamID":"76561198000000001","AccountName":"synthetic","OAuthToken":"old","SteamLoginSecure":"old-cookie","future":42}}"""
    private fun payload() = SteamMaFileParser.parse(raw.encodeToByteArray(), "native.maFile")
    private val authenticated = SteamAuthenticatedSession("76561198000000001", "Other case is not renamed", "new-token")
    @Test fun refreshPatchesAllAliasesAndRetainsNativeDataAndBlankRefreshToken() {
        val before = Json.parseToJsonElement(raw).jsonObject
        val bytes = SteamMaFileSessionUpdate.encode(payload(), authenticated, 1024 * 1024)
        val after = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        val parsed = SteamMaFileParser.parse(bytes, "native.maFile")
        assertEquals(before["vendor"], after["vendor"])
        assertEquals(before["session"]!!.jsonObject["future"], after["Session"]!!.jsonObject["future"])
        assertEquals(after["Session"], after["session"])
        assertEquals("new-token", parsed.accessToken); assertEquals("original-refresh", parsed.refreshToken)
        assertEquals("cookie", parsed.sessionId); assertEquals(payload().sharedSecretBase64, parsed.sharedSecretBase64)
        assertEquals(payload().accountName, parsed.accountName); assertEquals(payload().deviceId, parsed.deviceId)
        assertEquals("R123", parsed.revocationCode); bytes.fill(0)
    }
    @Test fun mismatchedIdentityInvalidSessionConflictingAliasesAndDuplicatePropertiesCannotBeSaved() {
        assertFails { SteamMaFileSessionUpdate.encode(payload(), authenticated.copy(steamId = "76561198000000002"), 1024 * 1024) }
        assertFails { SteamMaFileSessionUpdate.encode(payload(), authenticated.copy(accessToken = ""), 1024 * 1024) }
        for (broken in listOf(raw.replace("\"accessToken\":\"old\"", "\"accessToken\":\"other\""),
            raw.replace("\"large\":9007199254740993", "\"large\":1,\"large\":9007199254740993"),
            raw.replace("\"accessToken\":\"old\"", "\"accessToken\":\"old\",\"access\\u0054oken\":\"old\""))) {
            assertFails { SteamMaFileSessionUpdate.encode(payload().copy(rawJson = broken), authenticated, 1024 * 1024) }
        }
        assertFails { SteamMaFileSessionUpdate.encode(payload(), authenticated, 10) }
    }
    @Test fun equivalentMdbxWrappersArePatchedTogetherWithoutChangingFolderTypeUnknownDataOrAttachments() {
        val wrapper = buildJsonObject { put("kind", "steam_mafile"); put("maFileJson", raw); put("mafile", Json.parseToJsonElement(raw)); put("future", JsonPrimitive(9007199254740993L)) }
        val detail = MdbxDetail(MdbxItem("id", "folder", "steam-mafile", "Original title", 1u, false), wrapper.toString(),
            listOf(MdbxAttachment("attachment", "id", "folder", "plugin.bin", null, 2, "hash")))
        val change = MdbxSteamPayload.sessionChange(detail, authenticated)
        assertEquals(detail.item.id, change.id); assertEquals(detail.item.folderId, change.folder)
        assertEquals(detail.item.type, change.type); assertEquals(detail.item.title, change.title)
        assertTrue(change.uploads.isEmpty()); assertTrue(change.removed.isEmpty())
        val next = Json.parseToJsonElement(change.payload).jsonObject
        assertEquals(wrapper["future"], next["future"])
        assertEquals(Json.parseToJsonElement(next["maFileJson"]!!.jsonPrimitive.content), next["mafile"])
        assertEquals("new-token", MdbxSteamPayload.decode(MdbxDetail(detail.item, change.payload)).accessToken)
    }
}
