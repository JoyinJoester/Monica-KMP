package com.monicapass.kmp.passkey

import kotlinx.serialization.json.*
import kotlin.test.*

class BrowserCredentialRequestTest {
    private val challenge = PasskeyWebAuthn.base64Url(ByteArray(32) { it.toByte() })
    private fun document(tab: Int = 7, frame: Int = 0, id: String = "synthetic-document", url: String = "https://login.example.com/form", origin: String = "https://login.example.com", local: Boolean = false) =
        BrowserDocumentIdentity.fromAuthenticatedSender(tab, frame, id, url, origin, local)
    private fun wire(operation: String = "passkey_get", options: String = """{"rpId":"example.com","challenge":"$challenge"}""") =
        buildJsonObject { put("version", 2); put("id", "synthetic-request-0001"); put("operation", operation); put("options", Json.parseToJsonElement(options)) }.toString().encodeToByteArray()

    @Test fun requestUsesAuthenticatedDocumentRatherThanPageSuppliedOrigin() {
        val decoded = BrowserCredentialRequestDecoder.decode(wire(), document())
        assertEquals("https://login.example.com", decoded.site.origin)
        assertEquals("example.com", decoded.site.rpId)
        assertEquals(PasskeyOperationKind.ASSERT, decoded.kind)
        val injected = Json.parseToJsonElement(wire().decodeToString()).jsonObject.toMutableMap()
        injected["origin"] = JsonPrimitive("https://attacker.example")
        assertFails { BrowserCredentialRequestDecoder.decode(JsonObject(injected).toString().encodeToByteArray(), document()) }
        assertFails { BrowserCredentialRequestDecoder.decode(wire(options = """{"rpId":"attacker.example","challenge":"$challenge"}"""), document()) }
    }

    @Test fun createPreservesBinaryRequestAndNegotiatesActualEs256() {
        val options = """{"rp":{"id":"example.com","name":"Synthetic"},"user":{"id":"AQID","name":"synthetic-user"},"challenge":"$challenge","pubKeyCredParams":[{"type":"public-key","alg":-7}]}"""
        val decoded = BrowserCredentialRequestDecoder.decode(wire("passkey_create", options), document())
        assertEquals(PasskeyOperationKind.CREATE, decoded.kind)
        assertContentEquals(byteArrayOf(1, 2, 3), PasskeyWebAuthn.parseRegistration(decoded.requestJson).userId)
        assertContentEquals(ByteArray(32) { it.toByte() }, PasskeyWebAuthn.parseRegistration(decoded.requestJson).challenge)
        assertFails { BrowserCredentialRequestDecoder.decode(wire("passkey_create", options.replace("-7", "-257")), document()) }
    }

    @Test fun URLOriginTopLevelAndIdentityMustAllAgree() {
        for (url in listOf("https://user@login.example.com/form", "https://login.example.com:444/form", "https://attacker.example/form", "http://login.example.com/form", "https://login.example.com\\form"))
            assertFails { document(url = url) }
        assertFails { document(frame = 1) }
        assertFails { document(tab = -1) }
        assertFails { document(id = "document\nspoof") }
        assertFails { document(id = "synthetic-document-中文") }
        assertFails { document(origin = "https://login.example.com/other") }
        assertEquals("https://login.example.com", document(origin = "https://LOGIN.EXAMPLE.COM:443/").origin)
    }

    @Test fun versionsUnsupportedBulkOperationsUnknownFieldsAndWrongTypesAreRejected() {
        val base = Json.parseToJsonElement(wire().decodeToString()).jsonObject
        for ((key, value) in listOf("version" to JsonPrimitive(1), "version" to JsonPrimitive("2"), "operation" to JsonPrimitive("credentials"),
            "id" to JsonPrimitive("short"), "id" to JsonPrimitive("synthetic-request-中文"), "options" to JsonPrimitive("invalid"), "password" to JsonPrimitive("never accepted"))) {
            val altered = base.toMutableMap().apply { put(key, value) }
            assertFails("$key=$value") { BrowserCredentialRequestDecoder.decode(JsonObject(altered).toString().encodeToByteArray(), document()) }
        }
    }

    @Test fun malformedUTF8AndOversizedFramesCannotReachPasskeyParser() {
        assertFails { BrowserCredentialRequestDecoder.decode(byteArrayOf(0xc3.toByte(), 0x28), document()) }
        assertFails { BrowserCredentialRequestDecoder.decode(ByteArray(BrowserCredentialRequestDecoder.MAX_REQUEST_BYTES + 1), document()) }
        assertFails { BrowserCredentialRequestDecoder.decode(byteArrayOf(), document()) }
    }

    @Test fun documentNavigationTabReplacementAndExplicitDisconnectCannotReviveLease() {
        val original = document()
        for (changed in listOf(document(url = "https://login.example.com/next"), document(tab = 8), document(id = "replacement-document"))) {
            val lease = BrowserDocumentLease(original, 120_000)
            assertTrue(lease.observe(original)); assertFalse(lease.observe(changed)); assertFalse(lease.observe(original))
            assertFalse(lease.verifiedCaller().isCurrent())
        }
        val cancelled = BrowserDocumentLease(original, 120_000)
        cancelled.cancel(); assertFalse(cancelled.observe(original))
    }

    @Test fun heartbeatCannotExtendOriginalDeadlineOrReviveAfterClockReversal() {
        var now = 100L
        val original = document(); val lease = BrowserDocumentLease(original, 1000) { now }
        now += 999_000_000L; assertTrue(lease.observe(original))
        now += 1_000_000L; assertFalse(lease.isCurrent())
        now = 100L; assertFalse(lease.observe(original))
        assertFails { BrowserDocumentLease(original, 120_001) }
    }

    @Test fun localhostDevelopmentIsExplicitAtBothSenderAndRequestBoundaries() {
        assertFails { document(url = "http://localhost:5186/form", origin = "http://localhost:5186") }
        val local = document(url = "http://localhost:5186/form", origin = "http://localhost:5186", local = true)
        val request = wire(options = """{"rpId":"localhost","challenge":"$challenge"}""")
        assertFails { BrowserCredentialRequestDecoder.decode(request, local) }
        assertEquals("localhost", BrowserCredentialRequestDecoder.decode(request, local, true).site.rpId)
    }
}
