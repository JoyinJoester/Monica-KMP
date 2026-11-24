package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.SteamMaFileParser
import kotlinx.serialization.json.*
import kotlin.test.*

class MdbxSteamPayloadTest {
    private val raw = """{"steamid":"76561198000000001","account_name":"synthetic","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","identity_secret":"synthetic-identity","future":9007199254740993,"vendor":{"x":[1,1,2]}}"""
    private val item = MdbxItem("entry", "folder", "steam-mafile", "Remark", 1u, false)
    @Test fun androidWrapperKeepsVendorMaFileAndIdentity() {
        val payload = SteamMaFileParser.parse(raw.encodeToByteArray(), "synthetic.maFile")
        val wrapped = MdbxSteamPayload.encode(payload, "folder")
        val json = Json.parseToJsonElement(wrapped).jsonObject
        assertEquals("steam_mafile", json["kind"]!!.jsonPrimitive.content)
        assertEquals(raw, json["mafile_json"]!!.jsonPrimitive.content)
        val decoded = MdbxSteamPayload.decode(MdbxDetail(item, wrapped))
        assertEquals(payload.steamId, decoded.steamId); assertEquals(raw, decoded.rawJson)
        assertEquals("Remark", decoded.displayName)
    }
    @Test fun conflictingWrapperDeletedAndUnknownSchemaAreRejected() {
        val payload = SteamMaFileParser.parse(raw.encodeToByteArray(), "synthetic.maFile")
        val json = Json.parseToJsonElement(MdbxSteamPayload.encode(payload, "folder")).jsonObject
        val conflicting = JsonObject(json + ("steamid" to JsonPrimitive("76561198000000002")))
        assertFails { MdbxSteamPayload.decode(MdbxDetail(item, conflicting.toString())) }
        assertFails { MdbxSteamPayload.decode(MdbxDetail(item.copy(deleted = true), json.toString())) }
        assertFails { MdbxSteamPayload.decode(MdbxDetail(item.copy(schema = 7u), json.toString())) }
    }

    @Test fun androidWrapperAliasesRetainOuterIdentityAndRejectAmbiguity() {
        val withoutId = JsonObject(Json.parseToJsonElement(raw).jsonObject - "steamid").toString()
        listOf("mafile_json", "maFileJson", "mafile", "maFile", "content", "raw_json", "rawJson").forEach { alias ->
            val wrapper = buildJsonObject { put("SteamID", "76561198000000001"); put(alias, withoutId) }
            val parsed = MdbxSteamPayload.decode(MdbxDetail(item, wrapper.toString()))
            assertEquals("76561198000000001", parsed.steamId)
            assertEquals(withoutId, parsed.rawJson)
        }
        val aliases = buildJsonObject { put("mafile_json", raw); put("content", withoutId) }
        assertFails { MdbxSteamPayload.decode(MdbxDetail(item, aliases.toString())) }
        val identities = buildJsonObject { put("mafile_json", raw); put("steamid", "76561198000000001"); put("SteamID", "76561198000000002") }
        assertFails { MdbxSteamPayload.decode(MdbxDetail(item, identities.toString())) }
    }
}
