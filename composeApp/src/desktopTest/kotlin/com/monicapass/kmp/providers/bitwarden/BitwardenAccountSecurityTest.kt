package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class BitwardenAccountSecurityTest {
    private val server = AttachmentFixtureServer().apply { protect() }
    private val account get() = server.account
    private val oldPassword = "remote-fixture-master"
    private val newPassword = "New synthetic Horse! Zebra? 7289"
    private fun profile() = buildJsonObject {
        put("id", account.accountId); put("email", account.email); put("key", account.passwordVerification!!.keyEnvelope)
        put("securityStamp", "original-stamp"); put("organizations", JsonArray(emptyList())); put("masterPasswordHint", JsonNull)
    }
    @Test fun reviewedPasswordRequestRewrapsOriginalKeyAndRecordContainsNoReusableProof() {
        val prepared = BitwardenAccountSecurityProtocol().prepare(account, profile(), "binding", oldPassword, BitwardenAccountSecurityAction.Password(newPassword, newPassword))
        val body = prepared.consume()
        assertEquals("/accounts/password", prepared.path); assertEquals("POST", prepared.method)
        assertEquals(account.passwordVerification, prepared.record.oldVerification)
        val next = prepared.record.nextVerification
        val master = JvmBitwardenCrypto.deriveMasterKeyPbkdf2(newPassword, account.email, next.iterations)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(master)
        val unwrapped = JvmBitwardenCrypto.decryptSymmetricKey(next.keyEnvelope, stretched)
        val expected = JvmBitwardenCrypto.decodeKey(account.vaultKeyBase64)
        try {
            assertContentEquals(expected.encKey, unwrapped.encKey); assertContentEquals(expected.macKey, unwrapped.macKey)
            assertEquals(next.keyEnvelope, body["key"]!!.jsonPrimitive.content)
            assertEquals(next.keyEnvelope, body["unlockData"]!!.jsonObject["masterKeyWrappedUserKey"]!!.jsonPrimitive.content)
            assertEquals(JsonNull, body["masterPasswordHint"])
            val stored = Json.encodeToString(prepared.record)
            assertFalse(stored.contains(oldPassword)); assertFalse(stored.contains(newPassword))
            assertFalse(stored.contains(body["masterPasswordHash"]!!.jsonPrimitive.content))
            assertFalse(stored.contains(body["newMasterPasswordHash"]!!.jsonPrimitive.content))
            assertFailsWith<IllegalStateException> { prepared.consume() }
        } finally { master.fill(0); stretched.clear(); unwrapped.clear(); expected.clear(); prepared.discard() }
    }
    @Test fun malformedModernUnlockUnsupportedKeysAndWrongPasswordAreRejectedBeforePreparation() {
        val protocol = BitwardenAccountSecurityProtocol()
        val action = BitwardenAccountSecurityAction.Password(newPassword, newPassword)
        assertEquals(BitwardenVaultError.AUTHENTICATION, assertFailsWith<BitwardenVaultException> { protocol.prepare(account, profile(), "binding", "wrong", action) }.error)
        val malformed = JsonObject(profile() + ("userDecryptionOptions" to buildJsonObject { put("hasMasterPassword", true); put("masterPasswordUnlock", JsonPrimitive("unknown")) }))
        assertFalse(protocol.supports(account, malformed))
        val modern = buildJsonObject {
            put("hasMasterPassword", true); put("masterPasswordUnlock", buildJsonObject {
                put("salt", account.email); put("masterKeyWrappedUserKey", account.passwordVerification!!.keyEnvelope)
                put("containedKeyId", JsonNull); put("kdf", buildJsonObject { put("kdfType", 0); put("iterations", "2"); put("memory", JsonNull); put("parallelism", JsonNull) })
            })
        }
        assertFalse(protocol.supports(account, JsonObject(profile() + ("userDecryptionOptions" to modern))))
        assertFalse(protocol.supports(account, JsonObject(profile() + ("accountKeys" to buildJsonObject { put("unknown", true) }))))
        assertFalse(protocol.supports(account, JsonObject(profile() + ("organizations" to JsonArray(listOf(JsonPrimitive("org")))))))
    }
    @Test fun failedRecoveryCheckpointNeverSendsOrFreezesAnUnpreparedAccount() = runBlocking {
        var requests = 0; var freezes = 0
        val executor = BitwardenAccountSecurityExecutor(BitwardenHttpTransport { requests++; error("Must not send") }, {}, { freezes++ })
        val journal = Journal().apply { rejectStage = true }
        assertFailsWith<IllegalStateException> { executor.execute(account, profile(), "binding", oldPassword, BitwardenAccountSecurityAction.Delete(account.email), journal) }
        assertEquals(0, requests); assertEquals(0, freezes); assertNull(journal.record)
    }
    @Test fun lostResponseUsesOneDispatchAndRetainsOriginalKeyAndUncertainRecord() = runBlocking {
        var requests = 0; var frozen: BitwardenVaultAccount? = null
        val executor = BitwardenAccountSecurityExecutor(BitwardenHttpTransport { requests++; throw java.io.IOException("Synthetic lost response") }, {}, { frozen = it })
        val journal = Journal()
        val failure = assertFailsWith<BitwardenVaultException> { executor.execute(account, profile(), "binding", oldPassword, BitwardenAccountSecurityAction.Delete(account.email), journal) }
        assertEquals(BitwardenVaultError.UNKNOWN_WRITE_RESULT, failure.error); assertEquals(1, requests)
        assertEquals(BitwardenAccountSecurityPhase.UNCERTAIN, journal.record!!.phase)
        assertEquals(journal.record!!.id, frozen!!.securityOperationId); assertFalse(frozen!!.serverDeleted)
        assertEquals(account.vaultKeyBase64, frozen!!.vaultKeyBase64)
    }
    @Test fun authenticationFailureCannotProveDeletionAndSuccessfulDeletionKeepsTheLocalKey() = runBlocking {
        for (status in listOf(401, 200)) {
            var count = 0
            val executor = BitwardenAccountSecurityExecutor(BitwardenHttpTransport { request ->
                count++; assertEquals("DELETE", request.method); assertTrue(request.url.endsWith("/accounts"))
                BitwardenHttpResponse(status)
            }, {}, {})
            val outcome = executor.execute(account, profile(), "binding", oldPassword, BitwardenAccountSecurityAction.Delete(account.email), Journal())
            assertEquals(1, count); assertEquals(status == 200, outcome.account.serverDeleted)
            assertEquals(account.vaultKeyBase64, outcome.account.vaultKeyBase64)
            assertEquals(account.passwordVerification, outcome.account.passwordVerification)
            assertEquals(if (status == 200) BitwardenAccountSecurityPhase.CONFIRMED else BitwardenAccountSecurityPhase.UNCERTAIN, outcome.record.phase)
        }
    }
    private class Journal : BitwardenAccountSecurityJournal {
        override val available = true
        var rejectStage = false
        var record: BitwardenAccountSecurityRecord? = null
        override suspend fun stage(record: BitwardenAccountSecurityRecord): BitwardenAccountSecurityRecord {
            check(!rejectStage)
            return record.copy(recoverySha256 = "a".repeat(64)).also { this.record = it }
        }
        override suspend fun save(record: BitwardenAccountSecurityRecord) { check(this.record!!.id == record.id); this.record = record }
        override suspend fun load(id: String) = checkNotNull(record).also { check(it.id == id) }
    }
}
