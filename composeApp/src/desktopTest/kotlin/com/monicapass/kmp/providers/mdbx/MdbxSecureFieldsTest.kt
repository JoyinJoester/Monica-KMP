package com.monicapass.kmp.providers.mdbx

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class MdbxSecureFieldsTest {
    private fun detail(type: String, body: String, schema: UInt = 1u) = MdbxDetail(
        MdbxItem("1", "folder", type, "Native", schema, false), body)
    @Test fun sixTypedProjectionsRetainExtensionsBindingsAndExactNumbers() {
        val samples = mapOf("note" to """{"content":"old"}""", "totp" to """{"secret":"OTP"}""",
            "card" to """{"cardNumber":"4111","cardholderName":"A","expiryMonth":"01","expiryYear":"30"}""",
            "document-ref" to """{"documentType":"PASSPORT","documentNumber":"1","fullName":"A"}""",
            "payment-account" to """{"provider":"Bank"}""", "billing-address" to """{"fullName":"A"}""")
        for ((type, sample) in samples) {
            val nested = JsonObject(Json.parseToJsonElement(sample).jsonObject + ("opaque" to JsonPrimitive(9007199254740993L)))
            val root = buildJsonObject { put("item_data", nested.toString()); put("bound_password_entry_id", "same"); put("future", 99) }
            val draft = assertNotNull(MdbxSecureFields.read(detail(type, root.toString())))
            val key = draft.fields.first().key
            val changed = Json.parseToJsonElement(draft.encode(draft.values + (key to "new"))).jsonObject
            assertEquals(root - "item_data", changed - "item_data")
            val next = Json.parseToJsonElement(changed.getValue("item_data").jsonPrimitive.content).jsonObject
            assertEquals(nested - key, next - key)
            assertEquals(JsonPrimitive("new"), next[key])
        }
    }
    @Test fun passkeyOnlyEditsDisplayMetadataAndPreservesOpaqueFields() {
        val original = Json.parseToJsonElement("""{"kind":"passkey","rp_id":"example.test","credential_id":"synthetic","user_name":"a","vendor":{"counter":9007199254740993,"items":[false,null]}}""").jsonObject
        val draft = assertNotNull(MdbxSecureFields.read(detail("passkey", original.toString())))
        assertEquals(setOf("rp_name", "user_name", "user_display_name", "notes"), draft.values.keys)
        val edited = Json.parseToJsonElement(draft.encode(draft.values + ("user_name" to "b"))).jsonObject
        assertEquals(original + ("user_name" to JsonPrimitive("b")), edited)
        assertFails { draft.encode(draft.values + ("rp_id" to "changed.test")) }
        assertNull(MdbxSecureFields.read(detail("steam-mafile", original.toString())))
    }

    @Test fun futureAndAmbiguousPayloadsNeverAcquireAnEditableProjection() {
        assertNull(MdbxSecureFields.read(detail("unknown", "{}")))
        assertFalse(detail("note", """{"item_data":"{}"}""", 2u).editablePayload())
        assertFalse(detail("card", """{"item_data":"{}"}""").editablePayload())
        assertFalse(detail("login", """{"username":"a","user\u006eame":"b"}""").editablePayload())
        assertFalse(detail("login", """{"schema":9,"username":"a"}""").editablePayload())
        assertFalse(detail("login", """{"passwordPlain":"unsafe","password_plain":"different"}""").editablePayload())
        assertFalse(detail("login", """{"username":"a","data":{"entry":{"username":"b"}}}""").editablePayload())
    }
    @Test fun editingWrappedLoginUpdatesOnlyTheSelectedOriginalMember() {
        val raw = """{"kind":"password","data":{"entry":{"id":12,"username":"a","passwordPlain":"old","future":9007199254740993},"customFields":[{"label":"unknown","value":"same"}]},"extension":true}"""
        val detail = detail("login", raw)
        val draft = MdbxLoginPayload.decode(detail)
        val patched = Json.parseToJsonElement(MdbxLoginPayload.encode(detail, draft.copy(username = "b"))).jsonObject
        val before = Json.parseToJsonElement(raw).jsonObject
        assertEquals(before - "data", patched - "data")
        val data = patched.getValue("data").jsonObject
        assertEquals(before.getValue("data").jsonObject - "entry", data - "entry")
        assertEquals(before.getValue("data").jsonObject.getValue("entry").jsonObject + ("username" to JsonPrimitive("b")),
            data.getValue("entry").jsonObject)
    }
}
