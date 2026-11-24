package com.monicapass.kmp.passkey

import kotlinx.serialization.json.*
import kotlin.test.*

class PasskeyRequestContractTest {
    private val challenge = PasskeyWebAuthn.base64Url(ByteArray(32) { it.toByte() })
    private val user = PasskeyWebAuthn.base64Url(byteArrayOf(1))
    private val registration = """{"rp":{"id":"example.com","name":"Example"},"user":{"id":"$user","name":"alice"},"challenge":"$challenge","pubKeyCredParams":[{"type":"public-key","alg":-7}]}"""
    private val assertion = """{"rpId":"example.com","challenge":"$challenge"}"""
    private fun replace(source: String, key: String, value: JsonElement?): String {
        val values = Json.parseToJsonElement(source).jsonObject.toMutableMap()
        if (value == null) values.remove(key) else values[key] = value
        return JsonObject(values).toString()
    }

    @Test fun registrationRequiresActualPublicKeyEs256Negotiation() {
        for (algorithms in listOf(null, JsonArray(emptyList()), JsonPrimitive("ES256"),
            Json.parseToJsonElement("""[{"type":"password","alg":-7}]"""),
            Json.parseToJsonElement("""[{"type":"public-key","alg":"-7"}]"""),
            Json.parseToJsonElement("""[{"type":"public-key","alg":-257}]"""))) {
            assertFails { PasskeyWebAuthn.parseRegistration(replace(registration, "pubKeyCredParams", algorithms)) }
        }
        val supported = Json.parseToJsonElement("""[{"type":"public-key","alg":-257},{"type":"public-key","alg":-7}]""")
        assertEquals("example.com", PasskeyWebAuthn.parseRegistration(replace(registration, "pubKeyCredParams", supported)).rpId)
    }

    @Test fun descriptorTypeIdAndContainerCannotBeSilentlyIgnored() {
        for (list in listOf(JsonPrimitive("invalid"), JsonNull,
            Json.parseToJsonElement("""[{"type":"password","id":"$user"}]"""),
            Json.parseToJsonElement("""[{"type":"public-key"}]"""),
            Json.parseToJsonElement("""[{"type":"public-key","id":12}]"""),
            Json.parseToJsonElement("""[{"type":"public-key","id":"$user","transports":[3]}]"""))) {
            assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "allowCredentials", list)) }
            assertFails { PasskeyWebAuthn.parseRegistration(replace(registration, "excludeCredentials", list)) }
        }
    }

    @Test fun preferredResidentKeyCreatesDiscoverableCredentialAndCredPropsIsRemembered() {
        for (resident in listOf("preferred", "required")) {
            val input = replace(registration, "authenticatorSelection", buildJsonObject { put("residentKey", resident); put("userVerification", "required") })
            val parsed = PasskeyWebAuthn.parseRegistration(replace(input, "extensions", buildJsonObject { put("credProps", true) }))
            assertTrue(parsed.discoverable)
            assertTrue(parsed.userVerificationRequired)
            assertTrue(parsed.credentialPropertiesRequested)
        }
        assertFalse(PasskeyWebAuthn.parseRegistration(registration).discoverable)
    }

    @Test fun malformedBooleanEnumsAndScalarValuesCannotWeakenVerification() {
        for (selection in listOf("""{"requireResidentKey":"true"}""", """{"userVerification":"REQUIRED"}""",
            """{"residentKey":"something"}""", """{"authenticatorAttachment":3}""")) {
            assertFails { PasskeyWebAuthn.parseRegistration(replace(registration, "authenticatorSelection", Json.parseToJsonElement(selection))) }
        }
        for (value in listOf(JsonPrimitive(3), JsonNull, JsonPrimitive("REQUIRED"))) {
            assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "userVerification", value)) }
        }
        assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "rpId", JsonPrimitive(123))) }
        assertFails { PasskeyWebAuthn.parseRegistration(replace(registration, "user", JsonNull)) }
    }

    @Test fun requiredUnsupportedExtensionsDoNotPretendToSucceed() {
        for (input in listOf("""{"appid":"https://example.com"}""", """{"appidExclude":"https://example.com"}""",
            """{"enforceCredentialProtectionPolicy":true}""", """{"largeBlob":{"support":"required"}}""")) {
            assertFails { PasskeyWebAuthn.parseRegistration(replace(registration, "extensions", Json.parseToJsonElement(input))) }
            assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "extensions", Json.parseToJsonElement(input))) }
        }
        assertFails { PasskeyWebAuthn.parseRegistration(replace(registration, "attestation", JsonPrimitive("enterprise"))) }
    }

    @Test fun base64AliasesPaddingAndUnusedBitsHaveAnExplicitCanonicalContract() {
        assertEquals("AQ", PasskeyWebAuthn.normalizeCredentialId("AQ=="))
        for (invalid in listOf("AR", "AQ=", "AQ===", "AQ\n", "A Q", "AQ+", "AQ/", "")) {
            assertFails { PasskeyWebAuthn.decodeBase64Url(invalid) }
        }
        val padded = replace(registration, "user", buildJsonObject { put("id", "AQ=="); put("name", "alice") })
        assertEquals("AQ", PasskeyWebAuthn.parseRegistration(padded).userIdText)
    }

    @Test fun protocolResourceLimitsRejectOverlargeInputsBeforeOperation() {
        val descriptor = buildJsonObject { put("type", "public-key"); put("id", user) }
        assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "allowCredentials", JsonArray(List(129) { descriptor }))) }
        val oversized = JsonPrimitive(PasskeyWebAuthn.base64Url(ByteArray(1025) { 1 }))
        assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "challenge", oversized)) }
        assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "allowCredentials", buildJsonArray { add(buildJsonObject { put("type", "public-key"); put("id", oversized) }) })) }
        assertFails { PasskeyWebAuthn.parseAssertion(assertion.dropLast(1) + ",\"padding\":\"" + "x".repeat(262144) + "\"}") }
        assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "extra", Json.parseToJsonElement("[".repeat(33) + "0" + "]".repeat(33)))) }
    }

    @Test fun duplicatePropertiesIncludingEscapedNamesAreRejected() {
        assertFails { PasskeyWebAuthn.parseAssertion(assertion.dropLast(1) + ",\"rpId\":\"evil.example\"}") }
        assertFails { PasskeyWebAuthn.parseAssertion(assertion.dropLast(1) + ",\"\\u0072pId\":\"evil.example\"}") }
        val duplicate = registration.replace("\"id\":\"example.com\"", "\"id\":\"example.com\",\"id\":\"evil.example\"")
        assertFails { PasskeyWebAuthn.parseRegistration(duplicate) }
        val escapedText = replace(assertion, "extra", JsonPrimitive("{\"rpId\":\"not a property\"}"))
        assertEquals("example.com", PasskeyWebAuthn.parseAssertion(escapedText).rpId)
    }

    @Test fun timeoutIsTypedAndBoundedForOwnedConfirmation() {
        for (invalid in listOf(JsonPrimitive("100"), JsonPrimitive(-1), JsonPrimitive(1.5), JsonNull)) {
            assertFails { PasskeyWebAuthn.parseAssertion(replace(assertion, "timeout", invalid)) }
        }
        assertEquals(5_000, PasskeyWebAuthn.parseAssertion(replace(assertion, "timeout", JsonPrimitive(0))).timeoutMillis)
        assertEquals(120_000, PasskeyWebAuthn.parseRegistration(replace(registration, "timeout", JsonPrimitive(1_000_000))).timeoutMillis)
    }

    @Test fun clientDataIsRealJsonWithCanonicalChallengeAndValidatedOperationType() {
        val bytes = PasskeyWebAuthn.buildClientDataJson("webauthn.get", "AQ==", "https://example.com")
        val parsed = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        assertEquals("AQ", parsed.getValue("challenge").jsonPrimitive.content)
        assertEquals("https://example.com", parsed.getValue("origin").jsonPrimitive.content)
        assertFalse(parsed.getValue("crossOrigin").jsonPrimitive.boolean)
        assertFails { PasskeyWebAuthn.buildClientDataJson("anything", user, "https://example.com") }
        assertFails { PasskeyWebAuthn.buildClientDataJson("webauthn.get", user, "https://example.com\n") }
    }

    @Test fun unsignedAuthenticatorCounterCannotWrapSilently() {
        val data = PasskeyWebAuthn.createAssertionAuthenticatorData("example.com", 0xffff_ffffL)
        assertContentEquals(byteArrayOf(-1, -1, -1, -1), data.copyOfRange(33, 37))
        for (counter in listOf(-1L, 0x1_0000_0000L, Long.MAX_VALUE)) {
            assertFails { PasskeyWebAuthn.createAssertionAuthenticatorData("example.com", counter) }
            assertFails { PasskeyWebAuthn.createAttestedAuthenticatorData("example.com", byteArrayOf(1), byteArrayOf(1), counter) }
        }
    }
}
