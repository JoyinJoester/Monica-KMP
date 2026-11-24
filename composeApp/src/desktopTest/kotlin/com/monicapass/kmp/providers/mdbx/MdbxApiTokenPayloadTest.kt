package com.monicapass.kmp.providers.mdbx

import kotlinx.serialization.json.*
import kotlin.test.*

class MdbxApiTokenPayloadTest {
    @Test fun supportedGatewayAndGeneralSchemasKeepExtensionsAndOversizeDrafts() {
        val raw = MdbxApiTokenPayload.empty().toMutableMap().apply {
            this["token"] = JsonPrimitive("synthetic-token-123456")
            this["vendor"] = Json.parseToJsonElement("{\"integer\":9007199254740993,\"properties\":[false,null]}")
        }.let { JsonObject(it).toString() }
        assertTrue(MdbxApiTokenPayload.isValid(raw))
        val oversized = MdbxApiTokenPayload.update(raw, "token", "x".repeat(MdbxApiTokenPayload.MAX_BYTES))
        assertNull(MdbxApiTokenPayload.decode(oversized))
        val corrected = MdbxApiTokenPayload.update(oversized, "token", "new-synthetic-token-123456")
        assertEquals(Json.parseToJsonElement(raw).jsonObject["vendor"], Json.parseToJsonElement(corrected).jsonObject["vendor"])
        val generic = MdbxApiTokenPayload.update(corrected, "provider", "custom-service")
        assertEquals(MdbxApiTokenPayload.APP_SCHEMA, MdbxApiTokenPayload.text(MdbxApiTokenPayload.decode(MdbxApiTokenPayload.forStorage(generic, "work token")), "schema"))
        assertNull(MdbxApiTokenPayload.decode(raw.replace(MdbxApiTokenPayload.SCHEMA, "unknown.v2")))
    }

    @Test fun endpointsAndTitlesCannotCarryTheTokenAsCredentials() {
        val secret = "synthetic-token-123456"
        val raw = MdbxApiTokenPayload.update(MdbxApiTokenPayload.empty().toString(), "token", secret)
        assertFalse(MdbxApiTokenPayload.isValidForStorage(MdbxApiTokenPayload.update(raw, "api_base", "https://user:password@example.com/")))
        assertFalse(MdbxApiTokenPayload.isValidForStorage(MdbxApiTokenPayload.update(raw, "api_base", "https://example.com/$secret")))
        assertFalse(MdbxApiTokenPayload.isValidForStorage(MdbxApiTokenPayload.update(raw, "api_base", "javascript:alert(1)")))
    }

    @Test fun editingOneMetadataRowRetainsDuplicateNamesAndUnknownProperties() {
        val raw = """{"schema":"monica.api-token.fields.v1","notes":"note","vendor":{"id":9007199254740993},"custom_fields":[{"id":11,"title":"same","value":"first","protected":true,"plugin":{"a":1}},{"id":12,"title":"same","value":"second","protected":false}]}"""
        assertTrue(MdbxApiTokenMetadata.valid(raw))
        val changed = MdbxApiTokenMetadata.editField(raw, 1, "value", JsonPrimitive("updated"))
        assertEquals(MdbxApiTokenMetadata.fields(raw)[0], MdbxApiTokenMetadata.fields(changed)[0])
        assertEquals(MdbxApiTokenMetadata.decode(raw)!!["vendor"], MdbxApiTokenMetadata.decode(changed)!!["vendor"])
        assertEquals(3, MdbxApiTokenMetadata.fields(MdbxApiTokenMetadata.addField(changed)).size)
        assertFalse(MdbxApiTokenMetadata.valid(raw.replace("\"id\":12", "\"id\":11")))
        assertFalse(MdbxApiTokenMetadata.valid(raw.replace("\"value\":\"first\"", "\"value\":{}")))
    }
}
