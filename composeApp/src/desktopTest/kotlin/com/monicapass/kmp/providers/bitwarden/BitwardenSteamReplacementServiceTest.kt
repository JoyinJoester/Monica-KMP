package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.presentation.nativeSteamRaw
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

/** Actual native/file MACs and encrypted local vault; no real network account. */
class BitwardenSteamReplacementServiceTest {
    @Test fun completeDirectAndSignedReplacementRetainsOriginalAndAllOtherNativeContent() = runBlocking {
        for (type in 0..1) fixture { f ->
            f.server.uploadType = type
            val original = f.server.remote
            val result = f.replace()
            assertEquals(BitwardenSteamReplacementPhase.VERIFIED, result.record.phase)
            assertEquals(BitwardenSteamRemovalProof.ACKNOWLEDGED, result.record.removalProof)
            assertFalse(result.view.account.requiresReconciliation)
            assertEquals(listOf("notes", "new"), result.view.ciphers.single().attachments.map { it.id })
            assertEquals(original.toString(), result.record.originalCipherJson)
            assertEquals(original["vendor"], f.server.remote["vendor"])
            assertEquals(original["fields"], f.server.remote["fields"])
            assertContentEquals(f.server.originalEncrypted, f.journal.originalPayload(result.record.id))
            assertEquals(nativeSteamRaw, f.server.decrypt(f.journal.originalPayload(result.record.id), old = true))
            val current = f.server.decrypt(f.server.newEncrypted!!, old = false)
            assertTrue(current.contains("replacement-access")); assertTrue(current.contains("9007199254740993"))
            assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
            assertFalse("fixture" in f.vault.getProviderConnections().pendingWrites)
            assertEquals(result.record, f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"]!!.single())
            assertFalse(File(f.root, "vault.mkv").readBytes().decodeToString().contains("replacement-access"))
        }
    }

    @Test fun uploadResponseLossColdReconciliationOnlyProvesReadyThenSeparateContinuationDeletes() = runBlocking {
        fixture { f ->
            f.server.loseUpload = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(BitwardenVaultError.UNKNOWN_WRITE_RESULT, failure.error)
            assertEquals(BitwardenAttachmentPhase.UPLOADING, f.journal.record().upload.phase)
            f.cold(failure.account!!)
            val reconciled = f.recover()
            assertEquals(BitwardenSteamReplacementPhase.READY_TO_REMOVE, reconciled.record.phase)
            assertTrue(reconciled.view.account.requiresReconciliation)
            assertEquals(0, f.server.deletes)
            val complete = f.recover(remove = true)
            assertEquals(BitwardenSteamReplacementPhase.VERIFIED, complete.record.phase)
            assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
        }
    }

    @Test fun deletionResponseLossProvesExactFinalStateWithoutRepeatingDelete() = runBlocking {
        fixture { f ->
            f.server.loseDelete = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(BitwardenVaultError.UNKNOWN_WRITE_RESULT, failure.error)
            assertEquals(BitwardenSteamReplacementPhase.REMOVING, f.journal.record().phase)
            f.cold(failure.account!!)
            val result = f.recover(remove = true)
            assertEquals(BitwardenSteamRemovalProof.VERIFIED_ABSENT, result.record.removalProof)
            assertEquals(BitwardenSteamReplacementPhase.VERIFIED, result.record.phase)
            assertFalse(result.view.account.requiresReconciliation)
            assertEquals(1, f.server.deletes)
        }
    }

    @Test fun unknownDeletionWithOriginalStillPresentNeverReplaysEvenAfterExplicitContinuation() = runBlocking {
        fixture { f ->
            f.server.rejectDelete = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replace() }
            f.cold(failure.account!!)
            repeat(2) { assertFailsWith<BitwardenVaultException> { f.recover(remove = true) } }
            assertEquals(1, f.server.deletes)
            assertEquals(BitwardenSteamReplacementPhase.REMOVING, f.journal.record().phase)
            assertTrue("fixture" in f.vault.getProviderConnections().pendingWrites)
            assertFailsWith<BitwardenVaultException> { f.service.saveFolder(f.account, "blocked") }
        }
    }

    @Test fun completePublicationFailureRetainsFinalReceiptGateAndBothPayloadsForColdRetry() = runBlocking {
        fixture { f ->
            f.journal.rejectComplete = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(BitwardenSteamReplacementPhase.VERIFIED, f.journal.record().phase)
            assertTrue("fixture" in f.vault.getProviderConnections().pendingWrites)
            f.cold(failure.account!!)
            val result = f.recover()
            assertFalse(result.view.account.requiresReconciliation)
            assertEquals(1, f.server.deletes)
            assertEquals(1, f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"]!!.size)
        }
    }

    @Test fun allocationLossAndAllocatedBeforeTransferInterruptionNeverAutomaticallyUpload() = runBlocking {
        for (allocated in listOf(false, true)) fixture { f ->
            if (allocated) f.journal.rejectUploading = true else f.server.loseAllocation = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(if (allocated) BitwardenAttachmentPhase.ALLOCATED else BitwardenAttachmentPhase.ALLOCATING, f.journal.record().upload.phase)
            f.cold(failure.account!!)
            assertFailsWith<BitwardenVaultException> { f.recover(remove = true) }
            assertEquals(1, f.server.allocations); assertEquals(0, f.server.uploads); assertEquals(0, f.server.deletes)
        }
    }

    @Test fun corruptOriginalMacCheckpointFailureWrongOriginalAndForeignSteamIdentityMakeNoWrite() = runBlocking {
        for (mode in 0..4) fixture { f ->
            when (mode) {
                0 -> f.server.corruptOld = true
                1 -> f.journal.rejectPrepare = true
                2 -> f.expected = nativeSteamRaw.replace("original-token", "unreviewed-token")
                3 -> f.authenticated = f.authenticated.copy(steamId = "76561198000000002")
                4 -> f.server.changeAfterOldRead = true
            }
            assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(0, f.server.allocations); assertEquals(0, f.server.uploads); assertEquals(0, f.server.deletes)
        }
    }

    @Test fun otherAttachmentsVendorOrDownloadedCiphertextChangesPreventRemoval() = runBlocking {
        for (mode in 0..2) fixture { f ->
            f.server.afterUpload = {
                when (mode) {
                    0 -> f.server.remote = JsonObject(f.server.remote + ("vendor" to JsonPrimitive("concurrent-change")))
                    1 -> f.server.remote = JsonObject(f.server.remote + ("attachments" to JsonArray(f.server.attachments().map {
                        if (it["id"]!!.jsonPrimitive.content == "notes") JsonObject(it + ("key" to JsonPrimitive("2.changed"))) else it
                    })))
                    2 -> f.server.newEncrypted!![20] = (f.server.newEncrypted!![20].toInt() xor 1).toByte()
                }
            }
            assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(0, f.server.deletes)
            assertTrue("fixture" in f.vault.getProviderConnections().pendingWrites)
        }
    }

    @Test fun oldRecoveryPayloadAndDeviceBindingAreVerifiedBeforeAnyColdNetworkRequest() = runBlocking {
        fixture { f ->
            f.server.loseUpload = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replace() }
            f.cold(failure.account!!)
            val count = f.server.requests.size
            f.journal.corruptOriginal = true
            assertFailsWith<BitwardenVaultException> { f.recover() }
            assertEquals(count, f.server.requests.size)
            f.journal.corruptOriginal = false
            val foreign = f.account.copy(deviceIdentifier = "foreign-device")
            assertFailsWith<BitwardenVaultException> { f.service.recoverSteamReplacement(foreign, f.journal.record().id, f.journal) }
            assertEquals(count, f.server.requests.size)
        }
    }

    @Test fun completeDocumentChangeDuringFinalByteVerificationPreventsOriginalDeletion() = runBlocking {
        fixture { f ->
            f.server.afterNewRead = { count ->
                if (count == 2) f.server.remote = JsonObject(f.server.remote + ("vendor" to JsonPrimitive("changed-during-verification")))
            }
            assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(0, f.server.deletes)
            assertTrue(f.server.attachments().any { it["id"]!!.jsonPrimitive.content == "old" })
            assertTrue("fixture" in f.vault.getProviderConnections().pendingWrites)
        }
    }

    @Test fun changedOldServerBytesWithUnchangedMetadataCannotBeRemovedAndRecoveryRemainsOriginal() = runBlocking {
        fixture { f ->
            f.server.afterUpload = { f.server.corruptOld = true }
            assertFailsWith<BitwardenVaultException> { f.replace() }
            assertEquals(0, f.server.deletes)
            assertTrue(f.server.attachments().any { it["id"]!!.jsonPrimitive.content == "old" })
            assertContentEquals(f.server.originalEncrypted, f.journal.originalPayload(f.journal.record().id))
            assertTrue("fixture" in f.vault.getProviderConnections().pendingWrites)
        }
    }

    @Test fun protectedWriteAndColdRecoveryRequireSeparatePasswordProofAndNeverGrantLaterRead() = runBlocking {
        fixture { f ->
            f.server.protect(); f.service.restoreCached(f.account, f.server.snapshot())
            f.service.revealProtectedCipher(f.account, "steam", "r1", f.server.password)
            assertFailsWith<BitwardenVaultException> { f.replace() }
            val before = f.server.requests.size
            assertEquals(BitwardenVaultError.AUTHENTICATION, assertFailsWith<BitwardenVaultException> { f.replaceProtected("wrong") }.error)
            assertEquals(before, f.server.requests.size)
            f.server.loseUpload = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replaceProtected(f.server.password) }
            f.cold(failure.account!!)
            assertFailsWith<BitwardenVaultException> { f.recover() }
            val count = f.server.requests.size
            assertFailsWith<BitwardenVaultException> { f.recoverProtected("wrong") }
            assertEquals(count, f.server.requests.size)
            val ready = f.recoverProtected(f.server.password)
            assertEquals(BitwardenSteamReplacementPhase.READY_TO_REMOVE, ready.record.phase)
            val complete = f.recoverProtected(f.server.password, remove = true)
            assertEquals(BitwardenSteamReplacementPhase.VERIFIED, complete.record.phase)
            assertFailsWith<BitwardenVaultException> { f.service.downloadAttachment(f.account, "steam", "new") }
            assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
        }
    }

    @Test fun lockDuringReplacementReadPreventsUploadAndLatePublication() = runBlocking {
        fixture { f ->
            f.server.beforeOldRead = { f.service.lock() }
            assertEquals(BitwardenVaultError.LOCKED, assertFailsWith<BitwardenVaultException> { f.replace() }.error)
            assertEquals(0, f.server.allocations)
            assertTrue(f.vault.getProviderConnections().pendingBitwardenSteamReplacements.isEmpty())
        }
    }

    private suspend fun fixture(block: suspend (ReplacementFixture) -> Unit) {
        val f = ReplacementFixture()
        try { f.vault.create(ReplacementFixture.MASTER); f.service.restoreCached(f.account, f.server.snapshot()); block(f) }
        finally { f.close() }
    }
}

internal class ReplacementFixture(originalMaFile: String = nativeSteamRaw) : AutoCloseable {
    val root = Files.createTempDirectory("monica-bw-steam-replacement-").toFile()
    val server = ReplacementServer(originalMaFile)
    var vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(defaultKdfIterations = 10_000))
    var journal = ReplacementDiskJournal(vault, root)
    var service = JvmBitwardenVaultService(server)
    val account get() = server.account
    var expected = originalMaFile
    var authenticated = SteamAuthenticatedSession("76561198000000001", "synthetic", "replacement-access", "replacement-refresh")
    suspend fun replace() = service.replaceSteamSession(account, "steam", "r1", "old", expected, authenticated, journal)
    suspend fun recover(remove: Boolean = false) = service.recoverSteamReplacement(account, journal.record().id, journal, remove)
    suspend fun replaceProtected(password: String) = (service.performProtectedCipherOperation(account, "steam", "r1", password,
        BitwardenProtectedAction.ReplaceSteamSession("old", expected, authenticated, journal)) as BitwardenProtectedResult.SteamReplacement).outcome
    suspend fun recoverProtected(password: String, remove: Boolean = false) = (service.performProtectedCipherOperation(account, "steam",
        server.remote["revisionDate"]!!.jsonPrimitive.content, password,
        BitwardenProtectedAction.RecoverSteamReplacement(journal.record().id, journal, remove)) as BitwardenProtectedResult.SteamReplacement).outcome
    val history get() = ReplacementDiskHistory(vault, root)
    suspend fun restore(id: String) = service.restoreSteamReplacement(account, id, history, journal)
    suspend fun restoreProtected(id: String, password: String) = (service.performProtectedCipherOperation(account, "steam",
        server.remote["revisionDate"]!!.jsonPrimitive.content, password,
        BitwardenProtectedAction.RestoreSteamReplacement(id, history, journal)) as BitwardenProtectedResult.SteamReplacement).outcome
    suspend fun cold(retained: BitwardenVaultAccount) {
        service.lock(); vault.close()
        vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertIs<VaultOpenResult.Success>(vault.unlock(MASTER)); journal = ReplacementDiskJournal(vault, root)
        service = JvmBitwardenVaultService(server); service.restoreCached(retained, server.snapshot())
    }
    override fun close() {
        service.lock(); vault.close(); server.close()
        val resolved = root.canonicalFile
        check(resolved.parentFile == File(System.getProperty("java.io.tmpdir")).canonicalFile && resolved.name.startsWith("monica-bw-steam-replacement-"))
        check(!Files.isSymbolicLink(root.toPath()) && resolved == root.absoluteFile); check(root.deleteRecursively())
    }
    companion object { const val MASTER = "Synthetic-Replacement-Local-Master!" }
}

internal class ReplacementDiskJournal(private val vault: SecureVaultService, root: File) : BitwardenSteamReplacementJournal {
    private val payloads = JvmBackupPayloadStore(File(root, "payloads")).steamReplacement
    override val available = true
    var rejectPrepare = false; var rejectUploading = false; var rejectComplete = false; var corruptOriginal = false
    suspend fun record() = vault.getProviderConnections().pendingBitwardenSteamReplacements["fixture"]
        ?: vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"]!!.last()
    override suspend fun prepare(record: BitwardenSteamReplacementRecord, originalCiphertext: ByteArray, uploadCiphertext: ByteArray) {
        if (rejectPrepare) error("Injected checkpoint failure")
        BitwardenSteamReplacementPolicy.validate(record)
        payloads.create(record.originalPayloadId, originalCiphertext); payloads.create(record.id, uploadCiphertext)
        vault.saveProviderConnections(vault.getProviderConnections().copy(pendingWrites = setOf("fixture"),
            pendingBitwardenSteamReplacements = mapOf("fixture" to record)), vault.sessionGeneration, expected = vault.getProviderConnections())
    }
    override suspend fun save(record: BitwardenSteamReplacementRecord) {
        if (rejectUploading && record.upload.phase == BitwardenAttachmentPhase.UPLOADING) error("Injected before-transfer interruption")
        BitwardenSteamReplacementPolicy.validateAdvance(record(), record)
        vault.saveProviderConnections(vault.getProviderConnections().copy(pendingBitwardenSteamReplacements = mapOf("fixture" to record)), vault.sessionGeneration, expected = vault.getProviderConnections())
    }
    override suspend fun load(id: String) = record().also { check(it.id == id) }
    override suspend fun originalPayload(id: String) = payloads.read(load(id).originalPayloadId).also { if (corruptOriginal) it[20] = (it[20].toInt() xor 1).toByte() }
    override suspend fun uploadPayload(id: String): ByteArray { load(id); return payloads.read(id) }
    override suspend fun complete(record: BitwardenSteamReplacementRecord, view: BitwardenVaultView) {
        if (rejectComplete) error("Injected atomic publication failure")
        val current = vault.getProviderConnections()
        check("fixture" in current.pendingWrites && current.pendingBitwardenSteamReplacements["fixture"] == record &&
            record.phase == BitwardenSteamReplacementPhase.VERIFIED && !view.account.requiresReconciliation)
        vault.saveProviderConnections(vault.getProviderConnections().copy(pendingWrites = emptySet(),
            pendingBitwardenSteamReplacements = emptyMap(), bitwardenSteamReplacementHistory = mapOf("fixture" to (current.bitwardenSteamReplacementHistory["fixture"].orEmpty() + record)),
            bitwarden = listOf(SavedBitwardenConnection(view.account, view.snapshot))), vault.sessionGeneration, expected = vault.getProviderConnections())
    }
}

internal class ReplacementServer(originalMaFile: String = nativeSteamRaw) : BitwardenHttpTransport, AutoCloseable {
    val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { it.toByte() }, ByteArray(32) { (it + 32).toByte() })
    private val oldKey = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { (it + 3).toByte() }, ByteArray(32) { (it + 35).toByte() })
    val password = "synthetic-remote-master"
    var account = BitwardenVaultAccount("account", "https://vault.example.test", "https://vault.example.test/identity",
        "https://vault.example.test/api", "synthetic@example.test", "device", "access", accessTokenExpiresAtEpochMillis = Long.MAX_VALUE,
        vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(key))
    val originalEncrypted = JvmBitwardenCrypto.encryptFile(originalMaFile.encodeToByteArray(), oldKey)
    private val payloads = mutableMapOf("old" to originalEncrypted)
    private var latestAttachmentId: String? = null
    var newEncrypted: ByteArray?
        get() = latestAttachmentId?.let(payloads::get)
        set(value) {
            val id = requireNotNull(latestAttachmentId)
            if (value == null) payloads.remove(id)?.fill(0) else payloads[id] = value
        }
    private val oldMetadata = buildJsonObject {
        put("id", "old"); put("key", JvmBitwardenCrypto.encrypt(oldKey.encKey + oldKey.macKey, key))
        put("fileName", JvmBitwardenCrypto.encryptString("synthetic.maFile", key)); put("size", originalEncrypted.size.toString())
        put("url", "https://storage.example.test/old"); put("vendorAttachment", "original")
    }
    var remote = buildJsonObject {
        put("id", "steam"); put("type", 2); put("reprompt", 0); put("favorite", false); put("revisionDate", "r1")
        put("name", JvmBitwardenCrypto.encryptString("Steam sample", key)); put("notes", JvmBitwardenCrypto.encryptString("keep", key))
        put("secureNote", buildJsonObject { put("type", 0) })
        put("fields", JsonArray(listOf(buildJsonObject {
            put("name", JvmBitwardenCrypto.encryptString("Monica.Type", key)); put("value", JvmBitwardenCrypto.encryptString("steam_mafile_v1", key)); put("type", 0)
        })))
        put("attachments", JsonArray(listOf(oldMetadata, JsonObject(oldMetadata + mapOf("id" to JsonPrimitive("notes"),
            "fileName" to JsonPrimitive(JvmBitwardenCrypto.encryptString("notes.bin", key)))))))
        put("vendor", buildJsonObject { put("untouched", true); put("large", Json.parseToJsonElement("9007199254740993")) })
    }
    private val retainedMetadata = attachments().associateBy { it["id"]!!.jsonPrimitive.content }.toMutableMap()
    var uploadType = 0; var allocations = 0; var uploads = 0; var deletes = 0
    var loseAllocation = false; var loseUpload = false; var loseDelete = false; var rejectDelete = false; var corruptOld = false
    var changeAfterOldRead = false
    var afterUpload: (() -> Unit)? = null; var beforeOldRead: (() -> Unit)? = null
    var afterNewRead: ((Int) -> Unit)? = null; var newReads = 0
    val requests = mutableListOf<String>()
    fun attachments() = remote["attachments"]!!.jsonArray.map { it.jsonObject }
    fun protect() {
        val master = JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, account.email, 2)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(master); val raw = key.encKey + key.macKey
        try { account = account.copy(passwordVerification = BitwardenPasswordVerification(0, 2, keyEnvelope = JvmBitwardenCrypto.encrypt(raw, stretched))) }
        finally { master.fill(0); stretched.clear(); raw.fill(0) }
        remote = JsonObject(remote + ("reprompt" to JsonPrimitive(1)))
    }
    fun sync() = buildJsonObject {
        put("profile", buildJsonObject { put("id", account.accountId); put("email", account.email) })
        put("ciphers", JsonArray(listOf(remote))); put("folders", JsonArray(emptyList()))
    }
    fun snapshot() = BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, sync().toString(), 1)
    fun decrypt(bytes: ByteArray, old: Boolean): String {
        val selected = if (old) oldKey.copy() else JvmBitwardenCrypto.decryptSymmetricKey(retainedMetadata.getValue(requireNotNull(latestAttachmentId))["key"]!!.jsonPrimitive.content, key)
        try {
            val encoder = java.util.Base64.getEncoder()
            val envelope = "2.${encoder.encodeToString(bytes.copyOfRange(1, 17))}|${encoder.encodeToString(bytes.copyOfRange(49, bytes.size))}|${encoder.encodeToString(bytes.copyOfRange(17, 49))}"
            val plain = JvmBitwardenCrypto.decrypt(envelope, selected)
            try { return plain.decodeToString() } finally { plain.fill(0) }
        } finally { selected.clear() }
    }
    private fun response(doc: JsonObject) = BitwardenHttpResponse(200, body = doc.toString().encodeToByteArray())
    override suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
        val path = java.net.URI(request.url).path; requests += "${request.method} $path"
        return when {
            path.endsWith("/attachment/v2") -> {
                allocations++
                val attachmentId = if (allocations == 1) "new" else "new$allocations"
                latestAttachmentId = attachmentId
                val body = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                val metadata = buildJsonObject {
                    put("id", attachmentId); put("key", body["key"]!!); put("fileName", body["fileName"]!!); put("size", body["fileSize"]!!)
                    put("url", "https://storage.example.test/$attachmentId")
                }
                retainedMetadata[attachmentId] = metadata
                remote = JsonObject(remote + mapOf("attachments" to JsonArray(attachments() + metadata), "revisionDate" to JsonPrimitive("r${allocations * 2}")))
                if (loseAllocation) throw java.io.IOException("Injected allocation response loss")
                response(buildJsonObject { put("attachmentId", attachmentId); put("fileUploadType", uploadType); put("cipherResponse", remote); put("url", "https://storage.example.test/upload") })
            }
            request.method == "DELETE" -> {
                deletes++
                val removingId = path.substringAfterLast('/')
                assertTrue(removingId in retainedMetadata && removingId != latestAttachmentId)
                if (rejectDelete) return BitwardenHttpResponse(503)
                remote = JsonObject(remote + mapOf("attachments" to JsonArray(attachments().filterNot { it["id"]!!.jsonPrimitive.content == removingId }), "revisionDate" to JsonPrimitive("r${allocations * 2 + 1}")))
                if (loseDelete) throw java.io.IOException("Injected deletion response loss")
                BitwardenHttpResponse(204)
            }
            request.method in setOf("POST", "PUT") -> {
                uploads++
                val body = request.body!!
                if (uploadType == 1) { assertFalse("Authorization" in request.headers); newEncrypted = body.copyOf() }
                else {
                    val marker = "Content-Type: application/octet-stream\r\n\r\n".encodeToByteArray()
                    val start = (0..body.size - marker.size).first { i -> marker.indices.all { body[i + it] == marker[it] } } + marker.size
                    val size = retainedMetadata.getValue(requireNotNull(latestAttachmentId))["size"]!!.jsonPrimitive.content.toInt()
                    newEncrypted = body.copyOfRange(start, start + size)
                }
                afterUpload?.invoke()
                if (loseUpload) throw java.io.IOException("Injected upload response loss")
                BitwardenHttpResponse(204)
            }
            request.url.startsWith("https://storage") -> {
                assertFalse("Authorization" in request.headers)
                val bytes = if (path == "/old") originalEncrypted else payloads[path.removePrefix("/")]
                if (path == "/old") { beforeOldRead?.invoke(); if (changeAfterOldRead) remote = JsonObject(remote + ("favorite" to JsonPrimitive(true))) }
                if (path.removePrefix("/") == latestAttachmentId) { newReads++; afterNewRead?.invoke(newReads) }
                assertNotNull(request.maxResponseBytes)
                BitwardenHttpResponse(if (bytes == null) 404 else 200, body = bytes?.copyOf()?.also {
                    if (path == "/old" && corruptOld) it[20] = (it[20].toInt() xor 1).toByte()
                } ?: byteArrayOf())
            }
            path.contains("/attachment/") -> response(attachments().single { it["id"]!!.jsonPrimitive.content == path.substringAfterLast('/') })
            path.endsWith("/sync") -> response(sync())
            else -> response(remote)
        }
    }
    fun encrypted(id: String): ByteArray = requireNotNull(payloads[id])
    fun decryptPayload(id: String): String {
        val selected = JvmBitwardenCrypto.decryptSymmetricKey(retainedMetadata.getValue(id)["key"]!!.jsonPrimitive.content, key)
        val bytes = encrypted(id)
        try {
            val encoder = java.util.Base64.getEncoder()
            val envelope = "2.${encoder.encodeToString(bytes.copyOfRange(1, 17))}|${encoder.encodeToString(bytes.copyOfRange(49, bytes.size))}|${encoder.encodeToString(bytes.copyOfRange(17, 49))}"
            val plain = JvmBitwardenCrypto.decrypt(envelope, selected)
            try { return plain.decodeToString() } finally { plain.fill(0) }
        } finally { selected.clear() }
    }
    override fun close() { payloads.values.forEach { it.fill(0) }; originalEncrypted.fill(0); key.clear(); oldKey.clear() }
}
