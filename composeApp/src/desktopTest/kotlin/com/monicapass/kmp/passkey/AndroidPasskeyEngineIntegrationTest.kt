package com.monicapass.kmp.passkey

import com.monicapass.kmp.vault.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.test.*

class AndroidPasskeyEngineIntegrationTest {
    private val password = "synthetic-only-password"
    private val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
    private val create = """{"rp":{"id":"example.com","name":"Synthetic"},"user":{"id":"AQID","name":"user","displayName":"User"},"challenge":"$challenge","pubKeyCredParams":[{"type":"public-key","alg":-7}],"authenticatorSelection":{"residentKey":"required"}}"""
    private val get = """{"rpId":"example.com","challenge":"$challenge"}"""
    private val identity = AndroidCallerIdentity.checked("com.example.app", listOf(byteArrayOf(1, 2)), listOf(byteArrayOf(1, 2)))
    private fun association(browser: Boolean): AndroidPasskeyAssociation {
        if (browser) return AndroidPasskeyAssociation.browser(identity, "https://login.example.com", "example.com",
            """{"apps":[{"type":"android","info":{"package_name":"${identity.packageName}","signatures":[{"build":"release","cert_fingerprint_sha256":"${identity.certificateSha256}"}]}}]}""")
        return AndroidPasskeyAssociation.nativeApp(identity, "example.com",
            """[{"relation":["delegate_permission/common.get_login_creds"],"target":{"namespace":"android_app","package_name":"${identity.packageName}","sha256_cert_fingerprints":["${identity.certificateSha256}"]}}]""".toByteArray())
    }
    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) { bytes = data.copyOf() }
    }
    private suspend fun register(engine: PortablePasskeyEngine, caller: VerifiedPasskeyCaller): PasskeyOperationResponse {
        val operation = engine.beginRegistration(create, caller); engine.confirmCreation(operation.token)
        var response: PasskeyOperationResponse? = null
        engine.executeWithPassword(operation.token, password) { response = it }
        return assertNotNull(response)
    }
    private suspend fun assertCredential(engine: PortablePasskeyEngine, caller: VerifiedPasskeyCaller): JsonObject {
        val operation = engine.beginAssertion(get, caller); engine.confirmAccount(operation.token, operation.candidates.single().id)
        var response: PasskeyOperationResponse? = null
        engine.executeWithPassword(operation.token, password) { response = it }
        return Json.parseToJsonElement(assertNotNull(response).json).jsonObject["response"]!!.jsonObject
    }
    private fun decode(value: JsonElement) = Base64.getUrlDecoder().decode(value.jsonPrimitive.content)
    private fun verify(publicKey: String, response: JsonObject, hash: ByteArray) {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getUrlDecoder().decode(publicKey)))
        assertTrue(Signature.getInstance("SHA256withECDSA").run {
            initVerify(key); update(decode(response["authenticatorData"]!!) + hash); verify(decode(response["signature"]!!))
        })
    }

    @Test fun associatedNativeAppUsesCertificateOriginAndColdEncryptedSoftwareKey() = runTest {
        val storage = Storage(); val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.create(password)
        val caller = VerifiedPasskeyCaller.android(association(false), null) { true }
        val created = register(PortablePasskeyEngine(vault), caller)
        assertFalse(storage.bytes!!.toString(Charsets.UTF_8).contains(vault.getPasskeys().single().privateKeyPkcs8!!))
        vault.lock()
        val cold = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000)); assertIs<VaultOpenResult.Success>(cold.unlock(password))
        val response = assertCredential(PortablePasskeyEngine(cold), caller)
        val data = decode(response["clientDataJSON"]!!)
        val json = Json.parseToJsonElement(data.toString(Charsets.UTF_8)).jsonObject
        assertEquals(identity.nativeOrigin, json["origin"]!!.jsonPrimitive.content)
        assertEquals(identity.packageName, json["androidPackageName"]!!.jsonPrimitive.content)
        assertEquals(challenge, json["challenge"]!!.jsonPrimitive.content)
        assertEquals("webauthn.get", json["type"]!!.jsonPrimitive.content)
        assertFalse(json["crossOrigin"]!!.jsonPrimitive.boolean)
        verify(cold.getPasskeys().single().publicKey, response, MessageDigest.getInstance("SHA-256").digest(data))
        assertEquals(created.recordId, cold.getPasskeys().single().id)
    }

    @Test fun privilegedBrowserSignsExactCopiedSystemHashAndReturnsJsonPlaceholder() = runTest {
        val storage = Storage(); val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.create(password)
        val engine = PortablePasskeyEngine(vault)
        val externalData = """{"type":"webauthn.get","origin":"https://login.example.com","challenge":"$challenge","crossOrigin":false,"extra":"browser-owned"}""".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(externalData); val original = hash.copyOf()
        val caller = VerifiedPasskeyCaller.android(association(true), hash) { true }; hash.fill(0)
        val createHash = MessageDigest.getInstance("SHA-256").digest(externalData.toString(Charsets.UTF_8).replace("webauthn.get", "webauthn.create").toByteArray())
        val created = Json.parseToJsonElement(register(engine, VerifiedPasskeyCaller.android(association(true), createHash) { true }).json).jsonObject
        assertEquals("{}", decode(created["response"]!!.jsonObject["clientDataJSON"]!!).toString(Charsets.UTF_8))
        val response = assertCredential(engine, caller)
        assertEquals("{}", decode(response["clientDataJSON"]!!).toString(Charsets.UTF_8))
        verify(vault.getPasskeys().single().publicKey, response, original)
        assertFalse(original.contentEquals(MessageDigest.getInstance("SHA-256").digest("{}".toByteArray())))
    }

    @Test fun unprovenNativeOriginWrongRpAndMissingBrowserHashAreRejected() = runTest {
        val vault = SecureVaultService(Storage(), JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.create(password)
        val engine = PortablePasskeyEngine(vault)
        assertFails { VerifiedPasskeyCaller.android(association(true), null) { true } }
        assertFails { VerifiedPasskeyCaller.android(association(true), ByteArray(31)) { true } }
        assertFails { engine.beginRegistration(create, VerifiedPasskeyCaller("forged", identity.nativeOrigin) { true }) }
        assertFails { engine.beginAssertion(get.replace("example.com", "other.org"), VerifiedPasskeyCaller.android(association(false), null) { true }) }
        assertTrue(vault.getPasskeys().isEmpty())
    }

    @Test fun controllerLifetimeCopyRetainsVerifiedAssociationAndExactHash() {
        val hash = ByteArray(32) { 7 }
        val caller = VerifiedPasskeyCaller.android(association(true), hash) { true }
        val owned = caller.withLifetime { false }
        hash.fill(3)
        assertEquals(association(true).site, owned.siteFor("example.com"))
        assertFalse(owned.isCurrent())
        assertContentEquals(ByteArray(32) { 7 }, owned.signingHash("{}".toByteArray()))
    }
}
