package com.monicapass.kmp.passkey

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PasskeyWebAuthnTest {
    private val challenge = PasskeyWebAuthn.base64Url(ByteArray(32) { it.toByte() })
    private val userId = PasskeyWebAuthn.base64Url("user-id".encodeToByteArray())

    @Test
    fun registrationAndAssertionRequestsAreStrictlyParsed() {
        val registration = PasskeyWebAuthn.parseRegistration(
            """{"rp":{"id":"login.Example.com","name":"Example"},"user":{"id":"$userId","name":"alice","displayName":"Alice"},"challenge":"$challenge","pubKeyCredParams":[{"type":"public-key","alg":-7}]}""",
        )
        assertEquals("login.example.com", registration.rpId)
        assertEquals("alice", registration.userName)
        assertTrue(!registration.discoverable)

        val assertion = PasskeyWebAuthn.parseAssertion(
            """{"rpId":"login.example.com","challenge":"$challenge","allowCredentials":[{"type":"public-key","id":"$userId"}]}""",
        )
        assertEquals(setOf(userId), assertion.allowedCredentialIds)
    }

    @Test
    fun webAuthnBinaryStructuresHaveExpectedFlagsAndLengths() {
        val credentialId = ByteArray(32) { 7 }
        val cose = PasskeyWebAuthn.createCoseEs256PublicKey(ByteArray(32) { 1 }, ByteArray(32) { 2 })
        val registration = PasskeyWebAuthn.createAttestedAuthenticatorData(
            "example.com",
            credentialId,
            cose,
            userVerified = true,
        )
        assertEquals(0x45, registration[32].toInt() and 0xff)
        assertEquals(32 + 1 + 4 + 16 + 2 + credentialId.size + cose.size, registration.size)
        val assertion = PasskeyWebAuthn.createAssertionAuthenticatorData("example.com")
        assertEquals(37, assertion.size)
        assertEquals(0x01, assertion[32].toInt() and 0xff)
    }

    @Test
    fun clientDataHashIsStableForWebAuthnSigning() {
        val clientData = PasskeyWebAuthn.buildClientDataJson(
            "webauthn.get",
            challenge,
            "https://login.example.com",
        )
        assertEquals(32, PasskeyWebAuthn.sha256(clientData).size)
        assertTrue(clientData.decodeToString().contains("\"crossOrigin\":false"))
    }

    @Test
    fun invalidRpAndChallengeAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            PasskeyWebAuthn.parseAssertion("""{"rpId":"https://example.com","challenge":"$challenge"}""")
        }
        assertFailsWith<IllegalArgumentException> {
            PasskeyWebAuthn.parseAssertion("""{"rpId":"example.com","challenge":"AQ"}""")
        }
    }
}
