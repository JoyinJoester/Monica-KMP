package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.*
import com.monicapass.kmp.providers.providerIdentity
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.spec.MGF1ParameterSpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*

/** Synthetic keys and injected HTTP only; no real account, filesystem vault or foreground UI. */
class JvmBitwardenVaultServiceTest {
    @Test fun approvalRechecksTheDisplayedRequestAndDoesNotReplayAnUncertainDenial() = runTest {
        val account = verifiedAccount(key())
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        var now = 1700000000000L
        var device = "phone"
        var writes = 0
        val transport = Transport { request ->
            if (request.method == "PUT") {
                writes++
                val body = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                if (body.getValue("requestApproved").jsonPrimitive.boolean) {
                    val envelope = body.getValue("key").jsonPrimitive.content
                    assertTrue(envelope.startsWith("4."))
                    val decrypt = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding")
                    decrypt.init(Cipher.DECRYPT_MODE, pair.private)
                    assertContentEquals(Base64.getDecoder().decode(account.vaultKeyBase64),
                        decrypt.doFinal(Base64.getDecoder().decode(envelope.drop(2))))
                    response(buildJsonObject {})
                } else {
                    assertEquals("", body.getValue("key").jsonPrimitive.content)
                    response(buildJsonObject {}, 401)
                }
            } else {
                assertTrue(request.url.endsWith("/auth-requests/pending"))
                response(buildJsonObject {
                    putJsonArray("data") { addJsonObject {
                        put("id", "request-1")
                        put("creationDate", "2023-11-14T22:13:20Z")
                        put("requestDeviceIdentifier", device)
                        put("publicKey", Base64.getEncoder().encodeToString(pair.public.encoded))
                    } }
                })
            }
        }
        val service = JvmBitwardenVaultService(transport) { now }
        service.restoreCached(account, snapshot(account, sync()))
        val shown = service.loginRequests(account).requests.single()
        assertTrue(shown.phrase.isNotBlank())
        device = "other"
        error(BitwardenVaultError.CONFLICT) { service.answerLogin(account, shown, true, "bitwarden-fixture") }
        assertEquals(0, writes)
        device = "phone"
        service.answerLogin(account, shown, true, "bitwarden-fixture")
        assertFailsWith<BitwardenVaultException> { service.answerLogin(account, shown, false, "") }
        assertEquals(2, writes)
        now += 900000
        error(BitwardenVaultError.CONFLICT) { service.answerLogin(account, shown, true, "bitwarden-fixture") }
        assertEquals(2, writes)
    }

    @Test fun queuedCreateRecoversExactCiphertextAfterLostReplyWithoutASecondPost() = runTest {
        val key = key(); val account = account(key)
        var remote: JsonObject? = null
        val transport = Transport { request ->
            if (request.method == "POST") {
                remote = JsonObject(Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject +
                    mapOf("id" to JsonPrimitive("delivered-once"), "revisionDate" to JsonPrimitive(nextRevision)))
                throw IOException("synthetic lost response")
            }
            response(sync(remote))
        }
        val service = JvmBitwardenVaultService(transport)
        val draft = BitwardenVaultCipherDraft(name = "Synthetic queued", values = mapOf("password" to "private synthetic value"))
        val intent = BitwardenQueuedCipher("operation", account.providerIdentity(), account.outboxKeyFingerprint(), draft, null, true)
        val cached = snapshot(account, sync())
        service.restoreCached(account, cached)
        var wire: String? = null
        val fail = error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) {
            service.submitQueuedCipher(account, intent) { patch ->
                assertFalse(patch.contains("private synthetic value"))
                assertTrue(transport.requests.none { it.method == "POST" }); wire = patch
            }
        }
        val receipt = intent.copy(wirePatch = assertNotNull(wire))
        service.lock()
        val restarted = JvmBitwardenVaultService(transport)
        val frozen = assertNotNull(fail.account)
        restarted.restoreCached(frozen, cached)
        val real = assertNotNull(remote)
        remote = JsonObject(real + ("name" to JsonPrimitive(JvmBitwardenCrypto.encryptString(draft.name, key))))
        error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { restarted.reconcileQueuedCipher(frozen, receipt) }
        error(BitwardenVaultError.IDENTITY_MISMATCH) { restarted.reconcileQueuedCipher(frozen, receipt.copy(accountIdentity = "other")) }
        remote = real
        val verified = restarted.reconcileQueuedCipher(frozen, receipt)
        assertFalse(verified.account.requiresReconciliation)
        assertEquals("private synthetic value", verified.ciphers.single().values["password"])
        assertEquals(1, transport.requests.count { it.method == "POST" })
        assertTrue(transport.requests.none { it.method == "PUT" || it.method == "DELETE" })
        key.clear()
    }

    @Test fun queuedEditChecksFreshRevisionAndRejectsProtectedOrMissingTargetsBeforeCheckpoint() = runTest {
        val key = key(); val account = account(key)
        val baseline = cipher(key)
        var remote = JsonObject(baseline + ("revisionDate" to JsonPrimitive(nextRevision)))
        val transport = Transport { request -> assertEquals("GET", request.method); response(sync(remote)) }
        val service = JvmBitwardenVaultService(transport)
        val original = service.restoreCached(account, snapshot(account, sync(baseline))).ciphers.single()
        val intent = BitwardenQueuedCipher("edit", account.providerIdentity(), account.outboxKeyFingerprint(),
            original.draft().copy(notes = "offline change"), revision, false)
        error(BitwardenVaultError.CONFLICT) { service.submitQueuedCipher(account, intent) { fail("Unexpected dispatch") } }
        remote = JsonObject(baseline + ("reprompt" to JsonPrimitive(1)))
        error(BitwardenVaultError.READ_ONLY) { service.submitQueuedCipher(account, intent) { fail("Unexpected dispatch") } }
        remote = baseline
        error(BitwardenVaultError.CONFLICT) { service.submitQueuedCipher(account,
            intent.copy(draft = intent.draft.copy(folderId = "missing-folder"))) { fail("Unexpected dispatch") } }
        key.clear()
    }

    @Test fun searchInspectionDecodesRealCiphertextWithoutInstallingAnActiveSnapshot() = runTest {
        val key = key(); val account = account(key)
        val transport = Transport { error("Inspection must remain offline") }
        val service = JvmBitwardenVaultService(transport)
        val cached = snapshot(account, sync(cipher(key)))
        assertEquals("alice", service.inspectCached(account, cached).ciphers.single().values["username"])
        error(BitwardenVaultError.LOCKED) { service.revealProtectedCipher(account, "cipher-1", revision, "unused") }
        assertTrue(transport.requests.isEmpty())
        service.restoreCached(account, cached)
        val changed = snapshot(account, sync(cipher(key, mapOf("name" to JsonPrimitive(JvmBitwardenCrypto.encryptString("Search only", key)), "revisionDate" to JsonPrimitive(nextRevision)))))
        assertEquals("Search only", service.inspectCached(account, changed).ciphers.single().name)
        // An old expected revision still finds the original active cipher after inspection.
        error(BitwardenVaultError.READ_ONLY) { service.revealProtectedCipher(account, "cipher-1", revision, "unused") }
        assertTrue(transport.requests.isEmpty())
        service.lock(); key.clear()
    }

    private val revision = "2026-11-17T00:00:00Z"
    private val nextRevision = "2026-11-17T00:00:01Z"
    private fun key(offset: Int = 0) = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { (it + offset).toByte() }, ByteArray(32) { (it + offset + 32).toByte() })
    private fun account(key: JvmBitwardenCrypto.SymmetricKey) = BitwardenVaultAccount("account-1", "https://vault.example.test", "https://vault.example.test/identity", "https://vault.example.test/api", "alice@example.test", "device-1", "token-1", "refresh-1", Long.MAX_VALUE, JvmBitwardenCrypto.encodeKey(key))
    private fun cipher(key: JvmBitwardenCrypto.SymmetricKey, extra: Map<String, JsonElement> = emptyMap()) = buildJsonObject {
        put("id", "cipher-1"); put("type", 1); put("name", JvmBitwardenCrypto.encryptString("Synthetic login", key)); put("notes", JvmBitwardenCrypto.encryptString("notes", key))
        put("favorite", false); put("reprompt", 0); put("revisionDate", revision)
        put("login", buildJsonObject { put("username", JvmBitwardenCrypto.encryptString("alice", key)); put("password", JvmBitwardenCrypto.encryptString("old-password", key)); put("uris", JsonArray(emptyList())) })
        extra.forEach { (name, value) -> put(name, value) }
    }
    private fun sync(cipher: JsonObject? = null, profileExtra: Map<String, JsonElement> = emptyMap(), folders: JsonArray = JsonArray(emptyList())) = buildJsonObject {
        put("profile", buildJsonObject { put("id", "account-1"); put("email", "alice@example.test"); profileExtra.forEach { (name, value) -> put(name, value) } })
        put("ciphers", JsonArray(listOfNotNull(cipher))); put("folders", folders)
    }
    private fun snapshot(account: BitwardenVaultAccount, root: JsonObject) = BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, root.toString(), 1_000)
    private fun response(root: JsonObject, status: Int = 200) = BitwardenHttpResponse(status, body = root.toString().encodeToByteArray())
    private class Transport(val block: suspend (BitwardenHttpRequest) -> BitwardenHttpResponse) : BitwardenHttpTransport {
        val requests = mutableListOf<BitwardenHttpRequest>()
        override suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
            synchronized(requests) { requests += request.copy(body = request.body?.copyOf()) }
            return block(request)
        }
    }
    private suspend fun error(expected: BitwardenVaultError, block: suspend () -> Any?): BitwardenVaultException {
        val failure = assertFailsWith<BitwardenVaultException> { block() }
        assertEquals(expected, failure.error)
        assertFalse(failure.message.orEmpty().contains("alice"))
        return failure
    }

    @Test
    fun offlineRestoreChecksIdentityAndRetainsCiphertext() = runTest {
        val key = key(); val account = account(key); val original = cipher(key)
        val transport = Transport { error("No HTTP during offline restore") }
        val service = JvmBitwardenVaultService(transport, nowEpochMillis = { 1_000 })
        val view = service.restoreCached(account, snapshot(account, sync(original)))
        assertEquals("old-password", view.ciphers.single().values["password"])
        assertEquals(original, Json.parseToJsonElement(view.snapshot.encryptedSyncJson).jsonObject["ciphers"]!!.jsonArray.single())
        assertTrue(transport.requests.isEmpty())
        error(BitwardenVaultError.IDENTITY_MISMATCH) { service.restoreCached(account.copy(accountId = "another"), view.snapshot) }
        error(BitwardenVaultError.IDENTITY_MISMATCH) { service.restoreCached(account.copy(apiUrl = "https://attacker.test/api"), view.snapshot) }
        assertEquals("BitwardenVaultAccount(<redacted>)", account.toString())
        key.clear()
    }

    @Test
    fun duplicateKeysCaseAliasesAndIncompleteArraysAreRejected() = runTest {
        val key = key(); val account = account(key); val original = sync(cipher(key))
        val service = JvmBitwardenVaultService(Transport { error("No network") })
        val cached = snapshot(account, original)
        val duplicates = cached.encryptedSyncJson.replace("\"id\":\"account-1\"", "\"id\":\"account-1\",\"id\":\"account-2\"")
        error(BitwardenVaultError.INVALID_RESPONSE) { service.restoreCached(account, cached.copy(encryptedSyncJson = duplicates)) }
        val aliases = cached.encryptedSyncJson.replace("\"id\":\"account-1\"", "\"id\":\"account-1\",\"Id\":\"account-1\"")
        error(BitwardenVaultError.INVALID_RESPONSE) { service.restoreCached(account, cached.copy(encryptedSyncJson = aliases)) }
        val malformed = cipher(key, mapOf("fields" to JsonPrimitive("unrecognized-array")))
        val view = service.restoreCached(account, snapshot(account, sync(malformed)))
        assertEquals(BitwardenVaultReadOnlyReason.UNREADABLE, view.ciphers.single().readOnlyReason)
        key.clear()
    }

    @Test
    fun passwordLoginValidatesSyncProfileBeforePublishingAccount() = runTest {
        val key = key(); val master = JvmBitwardenCrypto.deriveMasterKeyPbkdf2("master-fixture", "alice@example.test", 1)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(master)
        val raw = key.encKey + key.macKey
        val protected = JvmBitwardenCrypto.encrypt(raw, stretched)
        var step = 0
        val transport = Transport { request -> when (step++) {
            0 -> { assertTrue(request.url.endsWith("/accounts/prelogin")); response(buildJsonObject { put("kdf", 0); put("kdfIterations", 1) }) }
            1 -> response(buildJsonObject { put("access_token", "login-token"); put("refresh_token", "refresh-token"); put("expires_in", 3600); put("Key", protected) })
            else -> response(sync(cipher(key)))
        } }
        val service = JvmBitwardenVaultService(transport, nowEpochMillis = { 1_000 })
        val result = assertIs<BitwardenVaultLoginResult.Ready>(service.beginLogin("https://vault.example.test", "alice@example.test", "master-fixture"))
        assertEquals("account-1", result.view.account.accountId)
        assertFalse(transport.requests[1].body!!.decodeToString().contains("master-fixture"))
        assertEquals("old-password", result.view.ciphers.single().values["password"])
        master.fill(0); raw.fill(0); stretched.clear(); key.clear()
    }

    @Test
    fun unauthorizedSyncRefreshesOnceAndUpdatesSavedToken() = runTest {
        val key = key(); val account = account(key); var step = 0
        val transport = Transport { request -> when (step++) {
            0 -> BitwardenHttpResponse(401)
            1 -> { assertTrue(request.url.endsWith("/connect/token")); response(buildJsonObject { put("access_token", "new-token"); put("refresh_token", "new-refresh"); put("expires_in", 3600) }) }
            else -> { assertEquals("Bearer new-token", request.headers["Authorization"]); response(sync(cipher(key))) }
        } }
        val view = JvmBitwardenVaultService(transport, nowEpochMillis = { 1_000 }).sync(account)
        assertEquals("new-token", view.account.accessToken); assertEquals("new-refresh", view.account.refreshToken)
        assertEquals(3, transport.requests.size)
        key.clear()
    }

    @Test
    fun nativeEditPreservesOpaqueFieldsItemKeyHistoryAndUriExtensions() = runTest {
        val userKey = key(); val itemKey = key(31); val account = account(userKey)
        val raw = itemKey.encKey + itemKey.macKey
        val wrapped = JvmBitwardenCrypto.encrypt(raw, userKey); raw.fill(0)
        val originalBase = cipher(itemKey, mapOf("key" to JsonPrimitive(wrapped), "opaqueTop" to buildJsonObject { put("retain", true) }, "fields" to JsonArray(listOf(buildJsonObject { put("name", JvmBitwardenCrypto.encryptString("custom", itemKey)); put("value", JvmBitwardenCrypto.encryptString("old", itemKey)); put("type", 0); put("providerExtension", 7) }))))
        val originalLogin = originalBase["login"]!!.jsonObject
        val original = JsonObject(originalBase + ("login" to JsonObject(originalLogin + ("uris" to JsonArray(listOf(buildJsonObject { put("uri", JvmBitwardenCrypto.encryptString("https://example.test", itemKey)); put("match", 0); put("providerRule", "keep") }))))))
        var remote = original
        val transport = Transport { request -> when (request.method) {
            "PUT" -> { val sent = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject; remote = JsonObject((sent - "lastKnownRevisionDate") + ("id" to JsonPrimitive("cipher-1")) + ("revisionDate" to JsonPrimitive(nextRevision))); response(remote) }
            else -> if (request.url.contains("/sync")) response(sync(remote)) else response(remote)
        } }
        val service = JvmBitwardenVaultService(transport, nowEpochMillis = { 1_000 })
        val before = service.restoreCached(account, snapshot(account, sync(original)))
        val draft = before.ciphers.single().draft().copy(name = "Changed title", values = before.ciphers.single().values + ("password" to "new-password"), customFields = listOf(BitwardenVaultCustomField("custom", "new")), uris = listOf(BitwardenVaultUri("https://example.test", 1)))
        val after = service.saveCipher(account, draft, revision)
        assertEquals("new-password", after.ciphers.single().values["password"])
        assertEquals(original["opaqueTop"], remote["opaqueTop"]); assertEquals(wrapped, remote["key"]!!.jsonPrimitive.content)
        assertEquals(7, remote["fields"]!!.jsonArray.single().jsonObject["providerExtension"]!!.jsonPrimitive.int)
        assertEquals("keep", remote["login"]!!.jsonObject["uris"]!!.jsonArray.single().jsonObject["providerRule"]!!.jsonPrimitive.content)
        val history = remote["passwordHistory"]!!.jsonArray.single().jsonObject
        assertEquals("old-password", JvmBitwardenCrypto.decryptToString(history["password"]!!.jsonPrimitive.content, itemKey))
        assertEquals(revision, Json.parseToJsonElement(transport.requests.first { it.method == "PUT" }.body!!.decodeToString()).jsonObject["lastKnownRevisionDate"]!!.jsonPrimitive.content)
        userKey.clear(); itemKey.clear()
    }

    @Test
    fun staleBaselineCannotBeReplacedByFreshRevision() = runTest {
        val key = key(); val account = account(key); val original = cipher(key)
        val transport = Transport { response(JsonObject(original + ("revisionDate" to JsonPrimitive(nextRevision)))) }
        val service = JvmBitwardenVaultService(transport)
        val view = service.restoreCached(account, snapshot(account, sync(original)))
        error(BitwardenVaultError.CONFLICT) { service.saveCipher(account, view.ciphers.single().draft(), revision) }
        assertEquals(listOf("GET"), transport.requests.map { it.method })
        key.clear()
    }

    @Test
    fun unknownCreateResultFreezesAcrossLockAndNewServiceRestore() = runTest {
        val key = key(); val account = account(key); val cached = snapshot(account, sync())
        val transport = Transport { if (it.method == "POST") throw IOException("Synthetic dropped reply") else response(sync()) }
        val service = JvmBitwardenVaultService(transport, nowEpochMillis = { 1_000 })
        service.restoreCached(account, cached)
        val failure = error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "Uncertain creation")) }
        val frozenAccount = assertNotNull(failure.account); assertTrue(frozenAccount.requiresReconciliation)
        error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "No retry")) }
        assertEquals(1, transport.requests.size)
        service.lock(); service.restoreCached(account, cached)
        error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "Still no retry")) }
        val restarted = JvmBitwardenVaultService(transport)
        restarted.restoreCached(frozenAccount, cached)
        error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { restarted.saveCipher(frozenAccount, BitwardenVaultCipherDraft(name = "Persisted freeze")) }
        // A successful GET does not identify the outcome of the dropped create response.
        assertTrue(service.sync(account).account.requiresReconciliation)
        assertTrue(restarted.sync(frozenAccount).account.requiresReconciliation)
        error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "Refresh is not a write receipt")) }
        key.clear()
    }

    @Test
    fun lockedLateReadCannotPublishOrKeepCachedSession() = runTest {
        val key = key(); val account = account(key)
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val transport = Transport { entered.complete(Unit); release.await(); response(sync(cipher(key))) }
        val service = JvmBitwardenVaultService(transport)
        val job = async { runCatching { service.sync(account) } }
        entered.await(); service.lock(); release.complete(Unit)
        val failure = assertIs<BitwardenVaultException>(job.await().exceptionOrNull())
        assertEquals(BitwardenVaultError.LOCKED, failure.error)
        error(BitwardenVaultError.LOCKED) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "Late cache unavailable")) }
        key.clear()
    }

    @Test
    fun missingItemOrOrganizationKeyNeverFallsBackAndRepromptDoesNotRevealSecrets() = runTest {
        val key = key(); val account = account(key); val wrong = key(31)
        val wrapped = JvmBitwardenCrypto.encrypt(wrong.encKey + wrong.macKey, wrong)
        val service = JvmBitwardenVaultService(Transport { error("No network") })
        fun root(extra: Map<String, JsonElement>) = sync(cipher(key, extra))
        val badItem = service.restoreCached(account, snapshot(account, root(mapOf("key" to JsonPrimitive(wrapped)))))
        assertEquals(BitwardenVaultReadOnlyReason.KEY_UNAVAILABLE, badItem.ciphers.single().readOnlyReason)
        val badOrg = service.restoreCached(account, snapshot(account, root(mapOf("organizationId" to JsonPrimitive("missing-org")))))
        assertEquals(BitwardenVaultReadOnlyReason.KEY_UNAVAILABLE, badOrg.ciphers.single().readOnlyReason)
        val reprompt = service.restoreCached(account, snapshot(account, root(mapOf("reprompt" to JsonPrimitive(1)))))
        assertTrue(reprompt.ciphers.single().values.isEmpty()); assertFalse(reprompt.ciphers.single().editable)
        val partial = service.restoreCached(account, snapshot(account, root(mapOf("partialData" to JsonPrimitive("future")))))
        assertEquals(BitwardenVaultReadOnlyReason.PARTIAL_FORMAT, partial.ciphers.single().readOnlyReason)
        key.clear(); wrong.clear()
    }

    @Test
    fun organizationRsaOaepSha256AndSha1UseExactParentKey() = runTest {
        val user = key(); val org = key(21); val account = account(user)
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val privateBytes = pair.private.encoded
        val protectedPrivate = JvmBitwardenCrypto.encrypt(privateBytes, user); privateBytes.fill(0)
        for ((type, digest) in listOf(3 to "SHA-256", 4 to "SHA-1")) {
            val raw = org.encKey + org.macKey
            val encrypted = try { Cipher.getInstance("RSA/ECB/OAEPPadding").run { init(Cipher.ENCRYPT_MODE, pair.public, OAEPParameterSpec(digest, "MGF1", MGF1ParameterSpec(digest), PSource.PSpecified.DEFAULT)); doFinal(raw) } } finally { raw.fill(0) }
            val envelope = "$type.${Base64.getEncoder().encodeToString(encrypted)}"; encrypted.fill(0)
            val root = sync(cipher(org, mapOf("organizationId" to JsonPrimitive("org-1"))), mapOf("privateKey" to JsonPrimitive(protectedPrivate), "organizations" to JsonArray(listOf(buildJsonObject { put("id", "org-1"); put("key", envelope) }))))
            val service = JvmBitwardenVaultService(Transport { error("No network") })
            val view = service.restoreCached(account, snapshot(account, root))
            assertEquals("old-password", view.ciphers.single().values["password"]); assertTrue(view.ciphers.single().editable)
        }
        user.clear(); org.clear()
    }

    @Test
    fun opaqueCustomFieldCannotBeSilentlyDeleted() = runTest {
        val key = key(); val account = account(key)
        val original = cipher(key, mapOf("fields" to JsonArray(listOf(buildJsonObject { put("name", JvmBitwardenCrypto.encryptString("custom", key)); put("value", JvmBitwardenCrypto.encryptString("secret", key)); put("type", 0); put("unrecognizedProviderData", "retain") }))))
        val transport = Transport { response(original) }; val service = JvmBitwardenVaultService(transport)
        val view = service.restoreCached(account, snapshot(account, sync(original)))
        error(BitwardenVaultError.INVALID_RESPONSE) { service.saveCipher(account, view.ciphers.single().draft().copy(customFields = emptyList()), revision) }
        assertEquals(listOf("GET"), transport.requests.map { it.method })
        val futureHistory = cipher(key, mapOf("passwordHistory" to JsonPrimitive("opaque-future-history")))
        val historyTransport = Transport { response(futureHistory) }
        val historyService = JvmBitwardenVaultService(historyTransport)
        val historyView = historyService.restoreCached(account, snapshot(account, sync(futureHistory)))
        error(BitwardenVaultError.INVALID_RESPONSE) { historyService.saveCipher(account, historyView.ciphers.single().draft().copy(values = mapOf("password" to "new-password")), revision) }
        assertEquals(listOf("GET"), historyTransport.requests.map { it.method })
        key.clear()
    }

    @Test
    fun mirroredLegacyDataSurvivesEditAndConflictingMirrorIsReadOnly() = runTest {
        val key = key(); val account = account(key); val base = cipher(key)
        val data = JsonObject(mapOf("Name" to base.getValue("name"), "Notes" to base.getValue("notes"), "Username" to base["login"]!!.jsonObject.getValue("username"), "Password" to base["login"]!!.jsonObject.getValue("password"), "legacyExtension" to JsonPrimitive("retain")))
        val original = JsonObject(base + ("data" to JsonPrimitive(data.toString())))
        var remote = original
        val transport = Transport { request -> if (request.method == "PUT") {
            val sent = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
            remote = JsonObject((sent - "lastKnownRevisionDate") + ("id" to JsonPrimitive("cipher-1")) + ("revisionDate" to JsonPrimitive(nextRevision))); response(remote)
        } else if (request.url.contains("/sync")) response(sync(remote)) else response(remote) }
        val service = JvmBitwardenVaultService(transport)
        val view = service.restoreCached(account, snapshot(account, sync(original)))
        assertTrue(view.ciphers.single().editable)
        service.saveCipher(account, view.ciphers.single().draft().copy(name = "Changed legacy"), revision)
        val updated = Json.parseToJsonElement(remote["data"]!!.jsonPrimitive.content).jsonObject
        assertEquals("retain", updated["legacyExtension"]!!.jsonPrimitive.content)
        assertEquals(remote["name"], updated["Name"])
        val conflict = JsonObject(base + ("data" to JsonPrimitive(JsonObject(data + ("Password" to JsonPrimitive("bad"))).toString())))
        val readonly = JvmBitwardenVaultService(Transport { error("No network") }).restoreCached(account, snapshot(account, sync(conflict)))
        assertEquals(BitwardenVaultReadOnlyReason.PARTIAL_FORMAT, readonly.ciphers.single().readOnlyReason)
        key.clear()
    }

    @Test
    fun attachmentDownloadAuthenticatesCiphertextAndNeverSendsTokenToExternalStorage() = runTest {
        val cipherKey = key(); val attachmentKey = key(33); val account = account(cipherKey)
        val raw = attachmentKey.encKey + attachmentKey.macKey
        val wrapped = JvmBitwardenCrypto.encrypt(raw, cipherKey); raw.fill(0)
        val bytes = "Synthetic attachment bytes".encodeToByteArray()
        val ciphertext = JvmBitwardenCrypto.encryptFile(bytes, attachmentKey)
        val metadata = buildJsonObject { put("id", "attachment-1"); put("key", wrapped); put("fileName", JvmBitwardenCrypto.encryptString("fixture.txt", cipherKey)); put("size", ciphertext.size.toString()); put("url", "https://storage.example.test/signed?signature=synthetic") }
        val original = cipher(cipherKey, mapOf("attachments" to JsonArray(listOf(metadata))))
        var tamper = false
        val transport = Transport { request -> if (request.url.contains("/attachment/")) response(metadata) else {
            assertFalse("Authorization" in request.headers)
            BitwardenHttpResponse(200, body = ciphertext.copyOf().also { if (tamper) it[20] = (it[20].toInt() xor 1).toByte() })
        } }
        val service = JvmBitwardenVaultService(transport)
        service.restoreCached(account, snapshot(account, sync(original)))
        val downloaded = service.downloadAttachment(account, "cipher-1", "attachment-1")
        assertContentEquals(bytes, downloaded); downloaded.fill(0)
        tamper = true
        error(BitwardenVaultError.INVALID_RESPONSE) { service.downloadAttachment(account, "cipher-1", "attachment-1") }
        bytes.fill(0); ciphertext.fill(0); cipherKey.clear(); attachmentKey.clear()
    }

    @Test
    fun successfulAttachmentReservationThenRejectedUploadStillFreezesAccount() = runTest {
        val key = key(); val account = account(key); val original = cipher(key)
        val transport = Transport { request -> when {
            request.url.endsWith("/attachment/v2") -> {
                val body = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                val metadata = buildJsonObject { put("id", "attachment-new"); put("key", body.getValue("key")); put("fileName", body.getValue("fileName")); put("size", body.getValue("fileSize")) }
                response(buildJsonObject { put("attachmentId", "attachment-new"); put("fileUploadType", 1); put("url", "https://storage.example.test/upload?signature=fixture"); put("cipherResponse", JsonObject(original + ("attachments" to JsonArray(listOf(metadata))))) })
            }
            request.url.contains("storage.example.test") -> { assertFalse("Authorization" in request.headers); BitwardenHttpResponse(403) }
            else -> response(original)
        } }
        val service = JvmBitwardenVaultService(transport); service.restoreCached(account, snapshot(account, sync(original)))
        val bytes = "synthetic file".encodeToByteArray()
        val failure = error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { service.uploadAttachment(account, "cipher-1", revision, "fixture.txt", bytes) }
        assertTrue(assertNotNull(failure.account).requiresReconciliation)
        assertEquals(3, transport.requests.size)
        bytes.fill(0); key.clear()
    }

    @Test
    fun folderCreateRenameDeletePreservesNativeExtensions() = runTest {
        val key = key(); val account = account(key); var folder: JsonObject? = null
        val transport = Transport { request -> when (request.method) {
            "POST" -> {
                val sent = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                folder = JsonObject(sent + ("id" to JsonPrimitive("folder-1")) + ("providerExtension" to JsonPrimitive("retain")))
                response(folder!!)
            }
            "PUT" -> {
                val sent = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                assertEquals("retain", sent["providerExtension"]!!.jsonPrimitive.content)
                folder = JsonObject(sent + ("id" to JsonPrimitive("folder-1"))); response(folder!!)
            }
            "DELETE" -> { folder = null; BitwardenHttpResponse(204) }
            else -> response(sync(folders = JsonArray(listOfNotNull(folder))))
        } }
        val service = JvmBitwardenVaultService(transport)
        service.restoreCached(account, snapshot(account, sync()))
        assertEquals("Work", service.saveFolder(account, "Work").folders.single().name)
        assertEquals("Renamed", service.saveFolder(account, "Renamed", "folder-1").folders.single().name)
        assertTrue(service.deleteFolder(account, "folder-1").folders.isEmpty())
        assertFalse(transport.requests.first { it.method == "POST" }.body!!.decodeToString().contains("Work"))
        key.clear()
    }

    @Test
    fun directAttachmentUploadUsesIndependentKeyAndEncryptedMultipartData() = runTest {
        val cipherKey = key(); val account = account(cipherKey); var remote = cipher(cipherKey)
        val plaintext = "Synthetic direct-upload content".encodeToByteArray()
        var reservation: JsonObject? = null
        val transport = Transport { request -> when {
            request.url.endsWith("/attachment/v2") -> {
                val sent = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject; reservation = sent
                val metadata = buildJsonObject { put("id", "attachment-direct"); put("key", sent.getValue("key")); put("fileName", sent.getValue("fileName")); put("size", sent.getValue("fileSize")) }
                remote = JsonObject(remote + ("attachments" to JsonArray(listOf(metadata))))
                response(buildJsonObject { put("attachmentId", "attachment-direct"); put("fileUploadType", 0); put("cipherResponse", remote) })
            }
            request.method == "POST" -> {
                assertEquals("Bearer token-1", request.headers["Authorization"])
                assertTrue(request.headers["Content-Type"]!!.startsWith("multipart/form-data; boundary="))
                val body = request.body!!
                val marker = "Content-Type: application/octet-stream\r\n\r\n"
                val start = body.decodeToString().indexOf(marker) + marker.length
                assertTrue(start >= marker.length)
                val size = reservation!!.getValue("fileSize").jsonPrimitive.content.toInt()
                val binary = body.copyOfRange(start, start + size)
                val attachmentKey = JvmBitwardenCrypto.decryptSymmetricKey(reservation!!.getValue("key").jsonPrimitive.content, cipherKey)
                try {
                    assertFalse(attachmentKey.encKey.contentEquals(cipherKey.encKey))
                    val mac = javax.crypto.Mac.getInstance("HmacSHA256").run { init(javax.crypto.spec.SecretKeySpec(attachmentKey.macKey, "HmacSHA256")); update(binary, 1, 16); update(binary, 49, binary.size - 49); doFinal() }
                    assertContentEquals(binary.copyOfRange(17, 49), mac); mac.fill(0)
                    val decoded = Cipher.getInstance("AES/CBC/PKCS5Padding").run { init(Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(attachmentKey.encKey, "AES"), javax.crypto.spec.IvParameterSpec(binary, 1, 16)); doFinal(binary, 49, binary.size - 49) }
                    assertContentEquals(plaintext, decoded); decoded.fill(0)
                    assertFalse(body.decodeToString().contains("Synthetic direct-upload content"))
                } finally { attachmentKey.clear(); binary.fill(0) }
                BitwardenHttpResponse(204)
            }
            request.url.contains("/sync") -> response(sync(remote))
            else -> response(remote)
        } }
        val service = JvmBitwardenVaultService(transport); service.restoreCached(account, snapshot(account, sync(remote)))
        val view = service.uploadAttachment(account, "cipher-1", revision, "fixture.txt", plaintext)
        assertEquals("fixture.txt", view.ciphers.single().attachments.single().fileName)
        assertEquals(listOf("GET", "POST", "POST", "GET"), transport.requests.map { it.method })
        plaintext.fill(0); cipherKey.clear()
    }

    private fun verifiedAccount(key: JvmBitwardenCrypto.SymmetricKey, password: String = "bitwarden-fixture", kdf: Int = 0): BitwardenVaultAccount {
        val master = if (kdf == 0) JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, "alice@example.test", 2)
            else JvmBitwardenCrypto.deriveMasterKeyArgon2(password, "alice@example.test", 1, 8, 1)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(master)
        val bytes = key.encKey + key.macKey
        return try { account(key).copy(passwordVerification = BitwardenPasswordVerification(kdf, if (kdf == 0) 2 else 1, 8, 1, JvmBitwardenCrypto.encrypt(bytes, stretched))) }
        finally { master.fill(0); stretched.clear(); bytes.fill(0) }
    }
    private fun loginTransport(key: JvmBitwardenCrypto.SymmetricKey, root: JsonObject, mfa: Boolean = false): Transport {
        val verification = verifiedAccount(key).passwordVerification!!
        var tokenCalls = 0
        return Transport { request -> when {
            request.url.endsWith("/accounts/prelogin") -> response(buildJsonObject { put("kdf", 0); put("kdfIterations", 2) })
            request.url.endsWith("/connect/token") && mfa && tokenCalls++ == 0 -> response(buildJsonObject { put("twoFactorProviders", JsonArray(listOf(JsonPrimitive(0)))) }, 400)
            request.url.endsWith("/connect/token") -> response(buildJsonObject { put("access_token", "authenticated-token"); put("refresh_token", "rotated-refresh"); put("Key", verification.keyEnvelope) })
            else -> response(root)
        } }
    }

    @Test fun protectedConfirmationUsesAccountPasswordForOneReadOnlyCipherAndKeepsEncryptedList() = runTest {
        for (kdf in 0..1) {
            val key = key(); val account = verifiedAccount(key, kdf = kdf)
            val root = sync(cipher(key, mapOf("reprompt" to JsonPrimitive(1))))
            val transport = Transport { error("Protected offline confirmation must not issue HTTP") }
            val service = JvmBitwardenVaultService(transport)
            val view = service.restoreCached(account, snapshot(account, root))
            assertEquals(BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED, view.ciphers.single().readOnlyReason)
            error(BitwardenVaultError.AUTHENTICATION) { service.revealProtectedCipher(account, "cipher-1", revision, "monica-local-password") }
            val revealed = service.revealProtectedCipher(account, "cipher-1", revision, "bitwarden-fixture")
            assertEquals("old-password", revealed.values["password"])
            assertEquals(BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED, revealed.readOnlyReason); assertFalse(revealed.editable)
            assertTrue(view.ciphers.single().values.isEmpty())
            assertEquals(root, Json.parseToJsonElement(view.snapshot.encryptedSyncJson))
            val again = service.restoreCached(account, view.snapshot)
            assertTrue(again.ciphers.single().values.isEmpty())
            error(BitwardenVaultError.READ_ONLY) { service.saveCipher(account, revealed.draft(), revision) }
            assertTrue(transport.requests.isEmpty())
            service.lock()
            error(BitwardenVaultError.LOCKED) { service.revealProtectedCipher(account, "cipher-1", revision, "bitwarden-fixture") }
            key.clear()
        }
    }

    @Test fun protectedConfirmationRejectsMissingWrongKeyPermissionsAndStaleRevision() = runTest {
        val key = key(); val other = key(7); val account = verifiedAccount(key)
        val transport = Transport { error("No network") }; val service = JvmBitwardenVaultService(transport)
        fun root(extra: Map<String, JsonElement> = emptyMap()) = sync(cipher(key, mapOf("reprompt" to JsonPrimitive(1)) + extra))
        service.restoreCached(account, snapshot(account, root()))
        error(BitwardenVaultError.CONFLICT) { service.revealProtectedCipher(account, "cipher-1", nextRevision, "bitwarden-fixture") }
        service.restoreCached(account.copy(passwordVerification = null), snapshot(account, root()))
        error(BitwardenVaultError.AUTHENTICATION) { service.revealProtectedCipher(account, "cipher-1", revision, "bitwarden-fixture") }
        val wrongVerifier = account.copy(passwordVerification = verifiedAccount(other).passwordVerification)
        service.restoreCached(wrongVerifier, snapshot(account, root()))
        error(BitwardenVaultError.AUTHENTICATION) { service.revealProtectedCipher(account, "cipher-1", revision, "bitwarden-fixture") }
        service.restoreCached(account, snapshot(account, root(mapOf("viewPassword" to JsonPrimitive(false)))))
        error(BitwardenVaultError.READ_ONLY) { service.revealProtectedCipher(account, "cipher-1", revision, "bitwarden-fixture") }
        service.restoreCached(account, snapshot(account, root(mapOf("reprompt" to JsonPrimitive(2)))))
        error(BitwardenVaultError.READ_ONLY) { service.revealProtectedCipher(account, "cipher-1", revision, "bitwarden-fixture") }
        assertTrue(transport.requests.isEmpty()); key.clear(); other.clear()
    }

    @Test fun reauthenticationKeepsOriginalKeyAndUncertainWriteThroughMfaAndNewStamp() = runTest {
        for (mfa in listOf(false, true)) {
            val key = key(); val account = account(key).copy(requiresReconciliation = true)
            val root = sync(cipher(key), mapOf("securityStamp" to JsonPrimitive("new-stamp")))
            val service = JvmBitwardenVaultService(loginTransport(key, root, mfa))
            service.restoreCached(account, snapshot(account, sync(cipher(key), mapOf("securityStamp" to JsonPrimitive("old-stamp")))))
            var result = service.reauthenticate(account, "bitwarden-fixture")
            if (mfa) {
                val pending = assertIs<BitwardenVaultLoginResult.ChallengeRequired>(result).challenge
                result = service.submitTwoFactor(pending.pendingSessionId, "000000", 0)
            }
            val view = assertIs<BitwardenVaultLoginResult.Ready>(result).view
            assertEquals(account.vaultKeyBase64, view.account.vaultKeyBase64)
            assertEquals(account.accountId, view.account.accountId); assertTrue(view.account.requiresReconciliation)
            assertNotNull(view.account.passwordVerification)
            assertEquals("authenticated-token", view.account.accessToken)
            error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { service.saveCipher(view.account, BitwardenVaultCipherDraft(name = "No thaw")) }
            service.restoreCached(account.copy(requiresReconciliation = false), view.snapshot)
            error(BitwardenVaultError.UNKNOWN_WRITE_RESULT) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "Old credentials cannot thaw")) }
            key.clear()
        }
    }

    @Test fun reauthenticationRejectsDifferentAccountOrUserKeyBeforeReplacingSnapshot() = runTest {
        for (mfa in listOf(false, true)) for (changedKey in listOf(false, true)) {
            val key = key(); val other = key(11); val account = account(key)
            val original = snapshot(account, sync(cipher(key)))
            val root = if (changedKey) sync(cipher(other)) else sync(cipher(key)).let { JsonObject(it + ("profile" to buildJsonObject { put("id", "different-account"); put("email", account.email) })) }
            val service = JvmBitwardenVaultService(loginTransport(if (changedKey) other else key, root, mfa))
            service.restoreCached(account, original)
            var result = service.reauthenticate(account, "bitwarden-fixture")
            if (mfa) {
                val pending = assertIs<BitwardenVaultLoginResult.ChallengeRequired>(result).challenge
                result = service.submitTwoFactor(pending.pendingSessionId, "000000", 0)
            }
            assertEquals(BitwardenVaultError.IDENTITY_MISMATCH, assertIs<BitwardenVaultLoginResult.Failure>(result).error)
            val retained = service.restoreCached(account, original)
            assertEquals("old-password", retained.ciphers.single().values["password"])
            assertEquals(original.encryptedSyncJson, retained.snapshot.encryptedSyncJson)
            key.clear(); other.clear()
        }
    }

    @Test fun changedOrMissingSecurityStampRequiresReauthenticationWithoutReplacingCache() = runTest {
        for (stamp in listOf<String?>("changed", null)) {
            val key = key(); val account = account(key)
            val original = snapshot(account, sync(cipher(key), mapOf("securityStamp" to JsonPrimitive("original"))))
            val remote = sync(cipher(key), stamp?.let { mapOf("securityStamp" to JsonPrimitive(it)) }.orEmpty())
            val service = JvmBitwardenVaultService(Transport { response(remote) })
            service.restoreCached(account, original)
            error(BitwardenVaultError.AUTHENTICATION) { service.sync(account) }
            error(BitwardenVaultError.AUTHENTICATION) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "Revoked online session")) }
            service.lock(); service.restoreCached(account, original)
            error(BitwardenVaultError.AUTHENTICATION) { service.saveCipher(account, BitwardenVaultCipherDraft(name = "Lock cannot clear auth revocation")) }
            assertEquals(original.encryptedSyncJson, service.restoreCached(account, original).snapshot.encryptedSyncJson)
            key.clear()
        }
    }

    @Test fun lockedLateReauthenticationCannotPublishAndCancelledMfaCannotBeReused() = runTest {
        val key = key(); val account = account(key); val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val delegated = loginTransport(key, sync(cipher(key)))
        val service = JvmBitwardenVaultService(Transport { request ->
            if (request.url.endsWith("/connect/token")) { entered.complete(Unit); release.await() }
            delegated.execute(request)
        })
        service.restoreCached(account, snapshot(account, sync(cipher(key))))
        val waiting = async { runCatching { service.reauthenticate(account, "bitwarden-fixture") } }
        entered.await(); service.lock(); release.complete(Unit)
        assertEquals(BitwardenVaultError.LOCKED, assertIs<BitwardenVaultException>(waiting.await().exceptionOrNull()).error)
        val withMfa = JvmBitwardenVaultService(loginTransport(key, sync(cipher(key)), true))
        withMfa.restoreCached(account, snapshot(account, sync(cipher(key))))
        val challenge = assertIs<BitwardenVaultLoginResult.ChallengeRequired>(withMfa.reauthenticate(account, "bitwarden-fixture")).challenge
        withMfa.cancelLogin(challenge.pendingSessionId)
        assertEquals(BitwardenVaultError.LOCKED, assertIs<BitwardenVaultLoginResult.Failure>(withMfa.submitTwoFactor(challenge.pendingSessionId, "000000", 0)).error)
        key.clear()
    }
}
