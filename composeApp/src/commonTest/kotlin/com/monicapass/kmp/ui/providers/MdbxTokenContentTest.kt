package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.password.*
import kotlinx.serialization.json.*
import kotlin.test.*

class MdbxTokenContentTest {
    @Test fun patchRetainsNumericAndFutureIdentitiesAndUnknownJsonProperties() {
        val raw = """{"schema":"monica.api-token.fields.v1","vendor":{"integer":9007199254740993},"custom_fields":[{"id":41,"title":"scope","value":"old","protected":true,"unknown":[1,2]},{"id":{"future":true},"title":"future-id","value":"retain","protected":false}]}"""
        val fields = MdbxTokenContent.fields(raw)
        val patched = MdbxTokenContent.withFields(raw, fields.map { if (it.id == "41") it.copy(value = "new") else it } +
            VaultCustomField("temporary-ui-id", "new", "value", true))
        val json = Json.parseToJsonElement(patched).jsonObject
        assertEquals(Json.parseToJsonElement(raw).jsonObject["vendor"], json["vendor"])
        assertEquals(Json.parseToJsonElement(raw).jsonObject["custom_fields"]!!.jsonArray[1], json["custom_fields"]!!.jsonArray[1])
        assertEquals(41, json["custom_fields"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.int)
        assertEquals(JsonArray(listOf(JsonPrimitive(1),JsonPrimitive(2))), json["custom_fields"]!!.jsonArray[0].jsonObject["unknown"])
        assertTrue(MdbxApiTokenMetadata.valid(patched))
    }
    @Test fun opaqueWalletAndDamagedBlockCanOnlyRemainVerbatim() {
        val old = MdbxTokenContent.withFields(MdbxApiTokenMetadata.empty(), listOf(
            VaultCustomField("a", "monica.content.wallet.note", "{\"version\":99}", true),
            VaultCustomField("b", PasswordContentBlocks.PREFIX + "11111111-1111-4111-8111-111111111111", "broken", true)))
        assertTrue(MdbxTokenContent.validateChange(old, old, emptyList()).isEmpty())
        val fields = MdbxTokenContent.fields(old)
        assertFails { MdbxTokenContent.validateChange(old, MdbxTokenContent.withFields(old, fields.drop(1)), emptyList()) }
        assertFails { MdbxTokenContent.validateChange(old, MdbxTokenContent.withFields(old, fields.map { it.copy(value = "changed") }), emptyList()) }
        assertFails { MdbxTokenContent.validateChange(MdbxApiTokenMetadata.empty(), old, emptyList()) }
    }
    @Test fun knownWalletRequiresUniqueExactOwnerDescriptorAndCompleteInlineReferences() {
        val bytes = byteArrayOf(9,8,7)
        val asset = EmbeddedWalletContent.Asset("wallet-fixture", "image.png", "image/png", EmbeddedWalletContent.AssetRole.INLINE_IMAGE, 3, MdbxTokenContent.digest(bytes))
        val snapshot = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.NOTE, "note", buildJsonObject {
            put("content", "![image](monica-image://wallet-fixture)"); put("isMarkdown", true)
        }).withAssets(listOf(asset))
        val metadata = MdbxTokenContent.withFields(MdbxApiTokenMetadata.empty(), EmbeddedWalletContent.put(emptyList(), snapshot))
        val descriptor = VaultAttachment("native-id", VaultAttachment.SOURCE_LOCAL, asset.name, asset.mimeType, 3, asset.sha256,
            createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
        assertEquals(listOf(descriptor), MdbxTokenContent.validateChange(MdbxApiTokenMetadata.empty(), metadata, listOf(descriptor)))
        assertFails { MdbxTokenContent.validateChange(MdbxApiTokenMetadata.empty(), metadata, emptyList()) }
        assertFails { MdbxTokenContent.validateChange(MdbxApiTokenMetadata.empty(), metadata, listOf(descriptor, descriptor.copy(id="second"))) }
        assertFails { MdbxTokenContent.validateChange(MdbxApiTokenMetadata.empty(), metadata, listOf(descriptor.copy(sha256Hex="0".repeat(64)))) }
        assertFails { MdbxTokenContent.validateChange(MdbxApiTokenMetadata.empty(), metadata, listOf(descriptor.copy(source=VaultAttachment.SOURCE_MDBX))) }
    }
}
