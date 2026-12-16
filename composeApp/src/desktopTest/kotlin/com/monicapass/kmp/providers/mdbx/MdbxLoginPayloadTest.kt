package com.monicapass.kmp.providers.mdbx

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class MdbxLoginPayloadTest {
    private val item = MdbxItem("id", "folder", "login", "Original", 1u, false)
    @Test fun changedFieldsRetainExactUnknownNumbersRepeatedFieldsAndNativeReferences() {
        val raw = """{"kind":"password","password_plain":"  original  ","username":"alice","unknown":9007199254740993,"custom_fields":[{"title":"repeat","value":"one"},{"title":"repeat","value":"two"}],"bound_note_entry_id":"native-note","passkey_bindings":"keep","monica_password_encoding":"plaintext-v1"}"""
        val original = MdbxDetail(item, raw)
        val draft = MdbxLoginPayload.decode(original)
        val output = Json.parseToJsonElement(MdbxLoginPayload.encode(original, draft.copy(username = "bob"))).jsonObject
        val input = Json.parseToJsonElement(raw).jsonObject
        assertEquals("bob", output["username"]!!.jsonPrimitive.content)
        for (key in input.keys - "username") assertEquals(input[key], output[key], key)
        assertEquals("  original  ", draft.password)
    }
    @Test fun legacyCiphertextAndUnknownSchemasAreNotRewrittenAsPlainPassword() {
        assertFails { MdbxLoginPayload.decode(MdbxDetail(item, """{"kind":"password","password":"ciphertext"}""")) }
        assertFails { MdbxLoginPayload.decode(MdbxDetail(item.copy(schema = 9u), "{}")) }
        assertFails { MdbxLoginPayload.decode(MdbxDetail(item, """{"username":12}""")) }
    }
    @Test fun newLoginIsCompatibleWithAndroidNativePlaintextMarkerInsideEncryptedObject() {
        val encoded = MdbxLoginPayload.encode(null, MdbxLoginDraft("Account", "alice", "  exact  "))
        val json = Json.parseToJsonElement(encoded).jsonObject
        assertEquals("password", json["kind"]!!.jsonPrimitive.content)
        assertEquals("plaintext-v1", json["monica_password_encoding"]!!.jsonPrimitive.content)
        assertEquals("  exact  ", json["password_plain"]!!.jsonPrimitive.content)
    }
    @Test fun mobileHistoryAcceptsBothTimestampFormsAndNeverFlattensUnknownFields() {
        fun read(row: String) = MdbxLoginPayload.history(MdbxDetail(item, """{"username":"a","password_history":[$row]}"""))
        val numeric = read("""{"password":"old","lastUsedAt":1234}""")
        assertEquals(1234L, numeric!!.single().lastUsedAtEpochMillis)
        assertEquals(numeric, read("""{"password":"old","last_used_at":"1970-01-01T01:00:01.234+01:00"}"""))
        assertNull(read("""{"password":"old","lastUsedAt":1234,"extra":"opaque"}"""))
        assertNull(read("""{"password":"old","lastUsedAt":1234,"last_used_at":1235}"""))
    }
}
