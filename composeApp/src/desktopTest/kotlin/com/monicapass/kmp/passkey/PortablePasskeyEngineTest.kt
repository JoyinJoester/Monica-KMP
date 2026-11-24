package com.monicapass.kmp.passkey

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultOpenResult
import com.monicapass.kmp.vault.VaultStorage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.test.*

class PortablePasskeyEngineTest {
    private val password = "synthetic-password"
    private val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { (it + 1).toByte() })
    private val create = """{"rp":{"id":"example.com","name":"Synthetic"},"user":{"id":"AQID","name":"user","displayName":"User"},"challenge":"$challenge","pubKeyCredParams":[{"type":"public-key","alg":-7}],"authenticatorSelection":{"residentKey":"preferred"},"extensions":{"credProps":true}}"""
    private fun get(id: String? = null) = """{"rpId":"example.com","challenge":"$challenge"${if (id == null) "" else ",\"allowCredentials\":[{\"type\":\"public-key\",\"id\":\"$id\"}]"}}"""
    private fun caller(isCurrent: () -> Boolean = { true }) = VerifiedPasskeyCaller("synthetic-browser-tab", "https://login.example.com", isCurrent)
    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        var beforeWrite: () -> Unit = {}
        var afterWrite: () -> Unit = {}
        var unreadable = false
        override suspend fun exists() = bytes != null
        override suspend fun read(): ByteArray? { check(!unreadable); return bytes?.copyOf() }
        override suspend fun write(data: ByteArray) { beforeWrite(); bytes = data.copyOf(); afterWrite() }
    }
    private class Fixture(val storage: Storage, val vault: SecureVaultService, val engine: PortablePasskeyEngine)
    private suspend fun fixture(crypto: PortablePasskeyCryptography = PortablePasskeyCrypto, time: () -> Long = System::nanoTime): Fixture {
        val storage = Storage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create(password)
        return Fixture(storage, vault, PortablePasskeyEngine(vault, crypto, time))
    }
    private suspend fun create(f: Fixture): PasskeyOperationResponse {
        val pending = f.engine.beginRegistration(create, caller())
        f.engine.confirmCreation(pending.token)
        var result: PasskeyOperationResponse? = null
        f.engine.executeWithPassword(pending.token, password) { result = it }
        return assertNotNull(result)
    }
    private suspend fun assertion(f: Fixture): PendingPasskeyOperation = f.engine.beginAssertion(get(), caller()).also {
        f.engine.confirmAccount(it.token, it.candidates.single().id)
    }

    @Test fun registrationHasIndependentCborCoseAndOriginalClientData() = runTest {
        val f = fixture(); val result = create(f)
        val output = Json.parseToJsonElement(result.json).jsonObject
        val response = output["response"]!!.jsonObject
        val client = Json.parseToJsonElement(String(decode(response["clientDataJSON"]!!))).jsonObject
        assertEquals("webauthn.create", client["type"]!!.jsonPrimitive.content)
        assertEquals(challenge, client["challenge"]!!.jsonPrimitive.content)
        assertEquals("https://login.example.com", client["origin"]!!.jsonPrimitive.content)
        assertEquals(false, client["crossOrigin"]!!.jsonPrimitive.boolean)
        val attestation = Cbor(decode(response["attestationObject"]!!)).read() as Map<*, *>
        assertEquals("none", attestation["fmt"]); assertEquals(emptyMap<Any, Any>(), attestation["attStmt"])
        val auth = attestation["authData"] as ByteArray
        assertContentEquals(auth, decode(response["authenticatorData"]!!))
        assertEquals(-7, response["publicKeyAlgorithm"]!!.jsonPrimitive.int)
        assertEquals(listOf("internal"), response["transports"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertContentEquals(java.security.MessageDigest.getInstance("SHA-256").digest("example.com".toByteArray()), auth.copyOfRange(0, 32))
        assertEquals(0x4d, auth[32].toInt()); assertEquals(0, ByteBuffer.wrap(auth, 33, 4).int)
        assertContentEquals(ByteArray(16), auth.copyOfRange(37, 53))
        val length = ByteBuffer.wrap(auth, 53, 2).short.toInt() and 0xffff
        assertContentEquals(decode(output["rawId"]!!), auth.copyOfRange(55, 55 + length))
        val cose = Cbor(auth.copyOfRange(55 + length, auth.size)).read() as Map<*, *>
        assertEquals(2L, cose[1L]); assertEquals(-7L, cose[3L]); assertEquals(1L, cose[-1L])
        assertEquals(32, (cose[-2L] as ByteArray).size); assertEquals(32, (cose[-3L] as ByteArray).size)
        val stored = f.vault.getPasskeys().single()
        assertEquals(stored.publicKey, response["publicKey"]!!.jsonPrimitive.content)
        val bcKey = KeyFactory.getInstance("EC", BouncyCastleProvider()).generatePublic(X509EncodedKeySpec(Base64.getUrlDecoder().decode(stored.publicKey))) as java.security.interfaces.ECPublicKey
        assertEquals(bcKey.w.affineX, java.math.BigInteger(1, cose[-2L] as ByteArray))
        assertEquals(bcKey.w.affineY, java.math.BigInteger(1, cose[-3L] as ByteArray))
        assertTrue(output["clientExtensionResults"]!!.jsonObject["credProps"]!!.jsonObject["rk"]!!.jsonPrimitive.boolean)
        assertFalse(stored.isBackedUp); assertTrue(stored.isBackupEligible)
        assertFalse(String(f.storage.bytes!!).contains(stored.privateKeyPkcs8!!))
        assertFalse(stored.toString().contains(stored.privateKeyPkcs8!!))
    }

    @Test fun coldReadAssertionSignatureIsVerifiedByIndependentProvider() = runTest {
        val f = fixture(); val created = create(f); f.vault.lock()
        val cold = SecureVaultService(f.storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertIs<VaultOpenResult.Success>(cold.unlock(password))
        val engine = PortablePasskeyEngine(cold)
        val pending = engine.beginAssertion(get(), caller()); engine.confirmAccount(pending.token, created.recordId)
        var output: PasskeyOperationResponse? = null
        engine.executeWithPassword(pending.token, password) { output = it }
        val response = Json.parseToJsonElement(assertNotNull(output).json).jsonObject["response"]!!.jsonObject
        val authData = decode(response["authenticatorData"]!!)
        assertEquals(0x0d, authData[32].toInt()); assertEquals(0, ByteBuffer.wrap(authData, 33, 4).int)
        val client = decode(response["clientDataJSON"]!!)
        val clientJson = Json.parseToJsonElement(String(client)).jsonObject
        assertEquals("webauthn.get", clientJson["type"]!!.jsonPrimitive.content)
        assertEquals(challenge, clientJson["challenge"]!!.jsonPrimitive.content)
        assertContentEquals(byteArrayOf(1, 2, 3), decode(response["userHandle"]!!))
        val record = cold.getPasskeys().single()
        val provider = BouncyCastleProvider()
        val publicKey = KeyFactory.getInstance("EC", provider).generatePublic(X509EncodedKeySpec(Base64.getUrlDecoder().decode(record.publicKey)))
        val verifier = Signature.getInstance("SHA256withECDSA", provider)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(client)
        verifier.initVerify(publicKey); verifier.update(authData + digest)
        assertTrue(verifier.verify(decode(response["signature"]!!)))
        verifier.initVerify(publicKey); verifier.update(authData + digest.also { it[0] = (it[0].toInt() xor 1).toByte() })
        assertFalse(verifier.verify(decode(response["signature"]!!)))
        assertEquals(1, record.useCount)
    }

    @Test fun unconfirmedAndWrongPasswordNeverWriteOrDeliver() = runTest {
        val f = fixture(); val before = f.storage.bytes!!.copyOf()
        val p = f.engine.beginRegistration(create, caller())
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("unconfirmed") } }
        f.engine.confirmCreation(p.token)
        assertFails { f.engine.executeWithPassword(p.token, "wrong-password") { fail("wrong password") } }
        assertContentEquals(before, f.storage.bytes); assertTrue(f.vault.getPasskeys().isEmpty())
    }

    @Test fun excludedIdsAreRecheckedAtCommit() = runTest {
        val f = fixture(); create(f)
        val id = f.vault.getPasskeys().single().credentialId
        val p = f.engine.beginRegistration(create.dropLast(1) + ",\"excludeCredentials\":[{\"type\":\"public-key\",\"id\":\"$id\"}]}", caller())
        f.engine.confirmCreation(p.token)
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("excluded") } }
        assertEquals(1, f.vault.getPasskeys().size)
    }

    @Test fun selectedEditAndDeleteNeverSubstituteAnotherCredential() = runTest {
        val f = fixture(); create(f); val p = assertion(f)
        val record = f.vault.getPasskeys().single(); f.vault.savePasskey(record.copy(notes = "edited"), 2)
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("changed record") } }
        val q = assertion(f); f.vault.permanentlyDeletePasskey(record.id)
        create(f)
        assertFails { f.engine.executeWithPassword(q.token, password) { fail("substitute") } }
        assertEquals(0, f.vault.getPasskeys().single().useCount)
    }

    @Test fun twoConfirmedRequestsSerializeStatisticsWithoutLosingEitherUse() = runTest {
        val f = fixture(); create(f); val p = assertion(f); val q = assertion(f)
        listOf(p, q).map { async { f.engine.executeWithPassword(it.token, password) { } } }.awaitAll()
        assertEquals(2, f.vault.getPasskeys().single().useCount); assertEquals(0L, f.vault.getPasskeys().single().signCount)
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("replayed token") } }
    }

    @Test fun cancelAndLockDuringGenerationNeverCommitOrPublish() = runTest {
        for (lock in listOf(false, true)) {
            lateinit var f: Fixture; lateinit var p: PendingPasskeyOperation
            val crypto = object : PortablePasskeyCryptography by PortablePasskeyCrypto {
                override fun generate(): PortableKeyMaterial = PortablePasskeyCrypto.generate().also {
                    if (lock) f.vault.invalidateSessionAccess() else f.engine.cancel(p.token)
                }
            }
            f = fixture(crypto); val before = f.storage.bytes!!.copyOf()
            p = f.engine.beginRegistration(create, caller()); f.engine.confirmCreation(p.token)
            assertFails { f.engine.executeWithPassword(p.token, password) { fail("late generation") } }
            assertContentEquals(before, f.storage.bytes)
        }
    }

    @Test fun cancelDuringSigningNeverPersistsUsageOrPublishes() = runTest {
        lateinit var f: Fixture; lateinit var p: PendingPasskeyOperation
        val crypto = object : PortablePasskeyCryptography by PortablePasskeyCrypto {
            override fun sign(record: VaultPasskey, data: ByteArray): ByteArray = PortablePasskeyCrypto.sign(record, data).also { f.engine.cancel(p.token) }
        }
        f = fixture(crypto); create(f); p = assertion(f)
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("late signing") } }
        assertEquals(0, f.vault.getPasskeys().single().useCount)
    }

    @Test fun coroutineCancellationDuringSigningCannotDeliverOrWriteUsage() = runTest {
        lateinit var task: kotlinx.coroutines.Deferred<Unit>
        var delivered = false
        val crypto = object : PortablePasskeyCryptography by PortablePasskeyCrypto {
            override fun sign(record: VaultPasskey, data: ByteArray): ByteArray = PortablePasskeyCrypto.sign(record, data).also { task.cancel() }
        }
        val f = fixture(crypto); create(f); val p = assertion(f)
        task = async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            f.engine.executeWithPassword(p.token, password) { delivered = true }
        }
        task.start(); assertFails { task.await() }
        assertFalse(delivered)
        assertEquals(0, f.vault.getPasskeys().single().useCount)
    }

    @Test fun precommitPostcommitAndUnknownFailuresPreserveObservedData() = runTest {
        for (phase in listOf("before", "after", "unknown")) {
            val f = fixture(); val p = f.engine.beginRegistration(create, caller()); f.engine.confirmCreation(p.token)
            if (phase == "before") f.storage.beforeWrite = { error("synthetic precommit") }
            else f.storage.afterWrite = { if (phase == "unknown") f.storage.unreadable = true; error("synthetic postcommit") }
            assertFails { f.engine.executeWithPassword(p.token, password) { fail("failed write delivered") } }
            assertEquals(phase != "unknown", f.vault.isUnlocked)
            f.storage.beforeWrite = {}; f.storage.afterWrite = {}; f.storage.unreadable = false
            f.vault.lock(); assertIs<VaultOpenResult.Success>(f.vault.unlock(password))
            assertEquals(if (phase == "before") 0 else 1, f.vault.getPasskeys().size)
            if (phase != "before") { val q = assertion(f); f.engine.executeWithPassword(q.token, password) { } }
        }
    }

    @Test fun lockOrCancelAfterReplacementPreservesCreatedKeyAndBlocksDelivery() = runTest {
        for (lock in listOf(false, true)) {
            val f = fixture(); val p = f.engine.beginRegistration(create, caller()); f.engine.confirmCreation(p.token)
            f.storage.afterWrite = { if (lock) f.vault.invalidateSessionAccess() else f.engine.cancel(p.token) }
            assertFails { f.engine.executeWithPassword(p.token, password) { fail("late commit") } }
            f.storage.afterWrite = {}; f.vault.lock(); assertIs<VaultOpenResult.Success>(f.vault.unlock(password))
            assertEquals(1, f.vault.getPasskeys().size)
            val q = assertion(f); f.engine.executeWithPassword(q.token, password) { }
        }
    }

    @Test fun navigationExpiryAndNewSessionInvalidateOriginalConfirmation() = runTest {
        var time = 100L; var current = true
        val f = fixture(time = { time }); create(f)
        val p = f.engine.beginAssertion(get(), caller { current }); f.engine.confirmAccount(p.token, p.candidates.single().id)
        current = false
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("navigation") } }
        current = true; val q = assertion(f); time += 120_000_000_000L
        assertFails { f.engine.executeWithPassword(q.token, password) { fail("timeout") } }
        val r = assertion(f); f.vault.lock(); f.vault.unlock(password)
        assertFails { f.engine.executeWithPassword(r.token, password) { fail("new session") } }
        assertEquals(0, f.vault.getPasskeys().single().useCount)
    }

    @Test fun nondiscoverableAndForeignAliasesAreNotAutomaticallyOffered() = runTest {
        val f = fixture(); create(f); val record = f.vault.getPasskeys().single()
        f.vault.savePasskey(record.copy(isDiscoverable = false), 2)
        assertTrue(f.engine.beginAssertion(get(), caller()).candidates.isEmpty())
        assertEquals(1, f.engine.beginAssertion(get(record.credentialId), caller()).candidates.size)
        f.vault.savePasskey(record.copy(passkeyMode = VaultPasskey.MODE_ANDROID_KEYSTORE, privateKeyReference = "foreign-alias", privateKeyPkcs8 = null), 3)
        assertTrue(f.engine.beginAssertion(get(record.credentialId), caller()).candidates.isEmpty())
    }

    @Test fun mismatchedAndWrongCurveMaterialsCannotSign() = runTest {
        val f = fixture(); create(f); val record = f.vault.getPasskeys().single()
        val other = PortablePasskeyCrypto.generate()
        assertFails { PortablePasskeyCrypto.validate(record.copy(publicKey = other.publicSpki)) }
        val wrong = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        assertFails { PortablePasskeyCrypto.validate(record.copy(privateKeyPkcs8 = Base64.getUrlEncoder().withoutPadding().encodeToString(wrong.private.encoded),
            publicKey = Base64.getUrlEncoder().withoutPadding().encodeToString(wrong.public.encoded))) }
        assertFails { PortablePasskeyCrypto.sign(record.copy(privateKeyPkcs8 = "not-a-key"), byteArrayOf(1)) }
    }

    @Test fun importsAndOrdinarySavesRejectMismatchedPrivateMaterialBeforeWriting() = runTest {
        val source = fixture(); create(source)
        val data = source.vault.exportPortableData(1)
        val invalid = data.copy(passkeys = data.passkeys.map { it.copy(publicKey = PortablePasskeyCrypto.generate().publicSpki) })
        val destination = fixture(); val before = destination.storage.bytes!!.copyOf()
        assertFails { destination.vault.importPortableData(invalid, com.monicapass.kmp.exchange.PortableImportMode.MERGE, 2) }
        assertFails { destination.vault.savePasskey(invalid.passkeys.single(), 2) }
        assertContentEquals(before, destination.storage.bytes)
        assertTrue(destination.vault.getPasskeys().isEmpty())
        destination.vault.importPortableData(data, com.monicapass.kmp.exchange.PortableImportMode.MERGE, 2)
        assertEquals(data.passkeys.single().privateKeyPkcs8, destination.vault.getPasskeys().single().privateKeyPkcs8)
        val p = assertion(destination); destination.engine.executeWithPassword(p.token, password) { }
        assertEquals(1, destination.vault.getPasskeys().single().useCount)
    }

    @Test fun replacedVaultFileCannotAuthenticateOldSession() = runTest {
        val f = fixture(); create(f); val p = assertion(f)
        val replacement = fixture(); f.storage.bytes = replacement.storage.bytes!!.copyOf()
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("other MDK") } }
        assertFalse(f.vault.isUnlocked)
    }

    @Test fun externalReplacementDuringSigningIsDetectedBeforeWrite() = runTest {
        lateinit var f: Fixture
        val replacement = fixture().storage.bytes!!.copyOf()
        val crypto = object : PortablePasskeyCryptography by PortablePasskeyCrypto {
            override fun sign(record: VaultPasskey, data: ByteArray): ByteArray = PortablePasskeyCrypto.sign(record, data).also { f.storage.bytes = replacement.copyOf() }
        }
        f = fixture(crypto); create(f); val p = assertion(f)
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("external file changed during signing") } }
        assertContentEquals(replacement, f.storage.bytes)
        assertFalse(f.vault.isUnlocked)
    }

    @Test fun realDiskVaultColdReadRetainsEncryptedPortableKeyAndSigns() = runTest {
        val directory = java.nio.file.Files.createTempDirectory("monica-kmp-synthetic-passkey-").toFile()
        val file = java.io.File(directory, "vault.bin")
        try {
            val storage = com.monicapass.kmp.vault.JvmFileVaultStorage(file)
            val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
            vault.create(password)
            val first = PortablePasskeyEngine(vault)
            val p = first.beginRegistration(create, caller()); first.confirmCreation(p.token)
            first.executeWithPassword(p.token, password) { }
            val record = vault.getPasskeys().single()
            assertFalse(String(file.readBytes()).contains(record.privateKeyPkcs8!!))
            vault.lock()
            val cold = SecureVaultService(com.monicapass.kmp.vault.JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000))
            assertIs<VaultOpenResult.Success>(cold.unlock(password))
            assertEquals(record, cold.getPasskeys().single())
            val second = PortablePasskeyEngine(cold)
            val q = second.beginAssertion(get(), caller()); second.confirmAccount(q.token, q.candidates.single().id)
            var delivered = false
            second.executeWithPassword(q.token, password) { delivered = true }
            assertTrue(delivered); assertEquals(1, cold.getPasskeys().single().useCount)
            cold.lock()
        } finally { assertTrue(file.delete() || !file.exists()); assertTrue(directory.delete()) }
    }

    @Test fun explicitResidentKeyOverridesLegacyFlagAndBackupFlagsAreConsistent() {
        val request = create.replace("\"residentKey\":\"preferred\"", "\"residentKey\":\"discouraged\",\"requireResidentKey\":true")
        assertFalse(PasskeyWebAuthn.parseRegistration(request).discoverable)
        assertFails { PasskeyWebAuthn.createAssertionAuthenticatorData("example.com", backedUp = true) }
        assertEquals(0x1d, PasskeyWebAuthn.createAssertionAuthenticatorData("example.com", userVerified = true, backupEligible = true, backedUp = true)[32].toInt())
    }

    @Test fun requiredRoamingAuthenticatorIsNotSilentlyReplacedByPlatformCredential() = runTest {
        val f = fixture()
        assertFails { f.engine.beginRegistration(create.replace("\"residentKey\":\"preferred\"", "\"authenticatorAttachment\":\"cross-platform\""), caller()) }
        assertTrue(f.vault.getPasskeys().isEmpty())
    }

    @Test fun callerNavigationAfterCommitBlocksDeliveryAndRetainsCredential() = runTest {
        var current = true
        val f = fixture(); val p = f.engine.beginRegistration(create, caller { current }); f.engine.confirmCreation(p.token)
        f.storage.afterWrite = { current = false }
        assertFails { f.engine.executeWithPassword(p.token, password) { fail("caller navigation after commit") } }
        assertEquals(1, f.vault.getPasskeys().size)
    }

    @Test fun immutableInputAndExplicitSelectionCannotBeSubstituted() = runTest {
        val f = fixture(); create(f)
        val p = f.engine.beginAssertion(get(), caller())
        assertFails { f.engine.confirmAccount(p.token, "another-account") }
        f.engine.confirmAccount(p.token, p.candidates.single().id)
        assertFails { f.engine.confirmAccount(p.token, p.candidates.single().id) }
        f.engine.executeWithPassword(p.token, password) { }
        assertEquals(1, f.vault.getPasskeys().single().useCount)
    }

    @Test fun observingRevokedCallerCannotReviveTheOriginalToken() = runTest {
        val f = fixture(); var current = true
        val p = f.engine.beginRegistration(create, caller { current })
        current = false
        assertFails { f.engine.confirmCreation(p.token) }
        current = true
        assertFalse(f.engine.isPending(p.token))
        assertFails { f.engine.confirmCreation(p.token) }
    }

    private fun decode(element: JsonElement): ByteArray = Base64.getUrlDecoder().decode(element.jsonPrimitive.content)

    /** Test-only independent CBOR decoder; never calls production encoder helpers. */
    private class Cbor(private val bytes: ByteArray) {
        private var pos = 0
        private fun byte() = bytes[pos++].toInt() and 255
        fun read(): Any {
            val header = byte(); val major = header ushr 5; val add = header and 31
            val length = when (add) { in 0..23 -> add.toLong(); 24 -> byte().toLong(); 25 -> (byte() * 256 + byte()).toLong(); 26 -> (0..3).fold(0L) { n, _ -> n * 256 + byte() }; else -> error("Unsupported CBOR") }
            return when (major) {
                0 -> length; 1 -> -1L - length
                2, 3 -> bytes.copyOfRange(pos, pos + length.toInt()).also { pos += length.toInt() }.let { if (major == 3) String(it) else it }
                5 -> linkedMapOf<Any, Any>().apply {
                    var previous: ByteArray? = null
                    repeat(length.toInt()) {
                        val start = pos
                        val key = read()
                        val encoded = bytes.copyOfRange(start, pos)
                        previous?.let { prior ->
                            val order = if (prior.size != encoded.size) prior.size.compareTo(encoded.size)
                                else prior.indices.firstOrNull { prior[it] != encoded[it] }?.let {
                                    (prior[it].toInt() and 255).compareTo(encoded[it].toInt() and 255)
                                } ?: 0
                            require(order < 0) { "Noncanonical or duplicate CBOR map key" }
                        }
                        previous = encoded
                        put(key, read())
                    }
                }
                else -> error("Unsupported CBOR major")
            }
        }
    }
}
