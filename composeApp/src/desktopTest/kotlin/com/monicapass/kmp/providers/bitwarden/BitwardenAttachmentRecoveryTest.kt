package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.providers.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.*
import org.junit.Test
import java.io.File
import java.net.JarURLConnection
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.*

class BitwardenAttachmentRecoveryTest {
    @Test fun remoteObjectOrderingDoesNotChangeExactCipherContentProof() = runBlocking {
        fixture { server, journal, service ->
            server.loseUploadResponse = true
            assertFailsWith<BitwardenVaultException> { service.uploadAttachmentDurably(server.account, "cipher-1", REVISION, "fixture.txt", CONTENT, journal) }
            server.remote = JsonObject(server.remote.entries.reversed().associate { (name, value) -> name to
                if (value is JsonObject) JsonObject(value.entries.reversed().associate { it.toPair() }) else value })
            val view = service.recoverAttachment(server.account, journal.intent().id, journal)
            assertFalse(view.account.requiresReconciliation)
            assertEquals(1, server.allocations); assertEquals(1, server.uploads)
        }
    }
    @Test fun responseLossRetainsExactIntentAndColdServiceProvesBytesWithoutReupload() = runBlocking {
        fixture { server, journal, service ->
            server.loseUploadResponse = true
            val failure = assertFailsWith<BitwardenVaultException> { service.uploadAttachmentDurably(server.account, "cipher-1", REVISION, "中文附件.txt", CONTENT, journal) }
            assertEquals(BitwardenVaultError.UNKNOWN_WRITE_RESULT, failure.error)
            val before = journal.intent()
            assertEquals(BitwardenAttachmentPhase.UPLOADING, before.phase)
            assertEquals(1, server.allocations); assertEquals(1, server.uploads)
            service.lock()
            val cold = JvmBitwardenVaultService(server)
            cold.restoreCached(failure.account!!, server.snapshot())
            val view = cold.recoverAttachment(failure.account!!, before.id, journal)
            assertFalse(view.account.requiresReconciliation)
            assertEquals(BitwardenAttachmentPhase.VERIFIED, journal.intent().phase)
            assertEquals(before.encryptedSha256, journal.intent().encryptedSha256)
            assertEquals(1, server.allocations); assertEquals(1, server.uploads)
            assertEquals("中文附件.txt", view.ciphers.single().attachments.single().fileName)
            assertFalse(journal.encryptedBytes().decodeToString().contains("中文附件"))
        }
    }

    @Test fun allocationResponseLossCannotRepeatAllocationOrInferSuccessFromMetadata() = runBlocking {
        fixture { server, journal, service ->
            server.loseAllocationResponse = true
            assertFailsWith<BitwardenVaultException> { service.uploadAttachmentDurably(server.account, "cipher-1", REVISION, "fixture.txt", CONTENT, journal) }
            assertEquals(BitwardenAttachmentPhase.ALLOCATING, journal.intent().phase)
            assertFailsWith<BitwardenVaultException> { service.recoverAttachment(server.account, journal.intent().id, journal) }
            assertEquals(1, server.allocations); assertEquals(0, server.uploads)
            assertEquals(BitwardenAttachmentPhase.ALLOCATING, journal.intent().phase)
        }
    }

    @Test fun changedPayloadTargetIdentityKeyAndRemoteBytesAllRetainTheGate() = runBlocking {
        fixture { server, journal, service ->
            server.loseUploadResponse = true
            assertFailsWith<BitwardenVaultException> { service.uploadAttachmentDurably(server.account, "cipher-1", REVISION, "fixture.txt", CONTENT, journal) }
            val original = journal.intent()
            val requests = server.requests.size
            val wrongKey = server.account.copy(vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { 99 }, ByteArray(32) { 98 })))
            assertFailsWith<BitwardenVaultException> { service.recoverAttachment(wrongKey, original.id, journal) }
            assertEquals(requests, server.requests.size)
            journal.payloadOverride = journal.payload(original.id).also { it[20] = (it[20].toInt() xor 1).toByte() }
            assertFailsWith<BitwardenVaultException> { service.recoverAttachment(server.account, original.id, journal) }
            assertEquals(requests, server.requests.size)
            journal.payloadOverride = null
            server.remote = JsonObject(server.remote + ("favorite" to JsonPrimitive(true)))
            assertFailsWith<BitwardenVaultException> { service.recoverAttachment(server.account, original.id, journal) }
            server.remote = JsonObject(server.remote + ("favorite" to JsonPrimitive(false)))
            server.bytes!![20] = (server.bytes!![20].toInt() xor 1).toByte()
            assertFailsWith<BitwardenVaultException> { service.recoverAttachment(server.account, original.id, journal) }
            assertEquals(original, journal.intent()); assertEquals(1, server.allocations); assertEquals(1, server.uploads)
        }
    }

    @Test fun checkpointFailureNeverStartsAllocation() = runBlocking {
        fixture { server, journal, service ->
            journal.rejectPrepare = true
            assertFailsWith<BitwardenVaultException> { service.uploadAttachmentDurably(server.account, "cipher-1", REVISION, "fixture.txt", CONTENT, journal) }
            assertEquals(0, server.allocations); assertEquals(0, server.uploads)
        }
    }

    @Test fun successfulDirectAndSignedUploadsRequireDownloadedExactBytes() = runBlocking {
        for (type in 0..1) fixture { server, journal, service ->
            server.uploadType = type
            val view = service.uploadAttachmentDurably(server.account, "cipher-1", REVISION, "fixture.txt", CONTENT, journal)
            assertEquals(BitwardenAttachmentPhase.VERIFIED, journal.intent().phase)
            assertEquals(1, server.allocations); assertEquals(1, server.uploads); assertEquals(1, server.downloads)
            assertFalse(view.account.requiresReconciliation)
        }
    }

    @Test fun protectedViewingDoesNotGrantSaveAndEveryActionVerifiesItsOwnPassword() = runBlocking {
        fixture { server, journal, service ->
            server.protect()
            service.restoreCached(server.account, server.snapshot())
            val shown = service.revealProtectedCipher(server.account, "cipher-1", REVISION, "remote-fixture-master")
            assertFalse(shown.editable); assertTrue(shown.protectedEditable)
            assertEquals(BitwardenVaultError.READ_ONLY, assertFailsWith<BitwardenVaultException> { service.saveCipher(server.account, shown.draft(), REVISION) }.error)
            val draft = shown.draft().copy(name = "Changed protected title")
            val count = server.requests.size
            assertEquals(BitwardenVaultError.AUTHENTICATION, assertFailsWith<BitwardenVaultException> {
                service.performProtectedCipherOperation(server.account, "cipher-1", REVISION, "wrong-password", BitwardenProtectedAction.Save(draft))
            }.error)
            assertEquals(count, server.requests.size)
            val changed = assertIs<BitwardenProtectedResult.View>(service.performProtectedCipherOperation(server.account, "cipher-1", REVISION, "remote-fixture-master", BitwardenProtectedAction.Save(draft)))
            assertEquals(BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED, changed.view.ciphers.single().readOnlyReason)
            assertEquals(1, server.remote.getValue("reprompt").jsonPrimitive.int)
            assertEquals(buildJsonObject { put("retain", true) }, server.remote["unknownExtension"])
            assertEquals(BitwardenVaultError.READ_ONLY, assertFailsWith<BitwardenVaultException> { service.saveCipher(server.account, draft, REVISION) }.error)
        }
    }

    @Test fun correctProtectedPasswordStillCannotOverrideServerEditPermission() = runBlocking {
        fixture { server, _, service ->
            server.protect(); server.remote = JsonObject(server.remote + ("edit" to JsonPrimitive(false)))
            service.restoreCached(server.account, server.snapshot())
            val shown = service.revealProtectedCipher(server.account, "cipher-1", REVISION, "remote-fixture-master")
            assertFalse(shown.protectedEditable)
            assertEquals(BitwardenVaultError.READ_ONLY, assertFailsWith<BitwardenVaultException> {
                service.performProtectedCipherOperation(server.account, "cipher-1", REVISION, "remote-fixture-master", BitwardenProtectedAction.Save(shown.draft()))
            }.error)
            assertTrue(server.requests.none { it.startsWith("PUT") })
        }
    }

    @Test fun protectedUploadAndRecoveryRequireNewProofWhileOriginalPayloadIsPreserved() = runBlocking {
        fixture { server, journal, service ->
            server.protect(); service.restoreCached(server.account, server.snapshot()); server.loseUploadResponse = true
            assertEquals(BitwardenVaultError.UNKNOWN_WRITE_RESULT, assertFailsWith<BitwardenVaultException> {
                service.performProtectedCipherOperation(server.account, "cipher-1", REVISION, "remote-fixture-master", BitwardenProtectedAction.Upload("fixture.txt", CONTENT, journal))
            }.error)
            val before = journal.intent()
            assertFailsWith<BitwardenVaultException> { service.recoverAttachment(server.account, before.id, journal) }
            val result = assertIs<BitwardenProtectedResult.View>(service.performProtectedCipherOperation(server.account, "cipher-1", REVISION,
                "remote-fixture-master", BitwardenProtectedAction.RecoverAttachment(before.id, journal)))
            assertFalse(result.view.account.requiresReconciliation)
            assertEquals(before.encryptedSha256, journal.intent().encryptedSha256)
            assertEquals(1, server.allocations); assertEquals(1, server.uploads)
            val downloaded = assertIs<BitwardenProtectedResult.Bytes>(service.performProtectedCipherOperation(server.account, "cipher-1", REVISION,
                "remote-fixture-master", BitwardenProtectedAction.Download("attachment-1")))
            assertContentEquals(CONTENT, downloaded.bytes); downloaded.bytes.fill(0)
            assertEquals(BitwardenVaultError.READ_ONLY, assertFailsWith<BitwardenVaultException> { service.downloadAttachment(server.account, "cipher-1", "attachment-1") }.error)
        }
    }

    @Test fun independentJvmAfterAbruptExitVerifiesOriginalCiphertext() {
        val root = Files.createTempDirectory("monica-bw-attachment-process-").toFile()
        val paths = mutableListOf<String>()
        var loader: ClassLoader? = javaClass.classLoader
        while (loader != null) {
            if (loader is URLClassLoader) paths += loader.urLs.map { File(it.toURI()).absolutePath }
            loader = loader.parent
        }
        val manifests = javaClass.classLoader.getResources("META-INF/MANIFEST.MF")
        while (manifests.hasMoreElements()) {
            val c = manifests.nextElement().openConnection()
            if (c is JarURLConnection) paths += File(c.jarFileURL.toURI()).absolutePath
        }
        paths += listOf(BitwardenAttachmentRestartProbe::class.java, SecureVaultService::class.java, Unit::class.java).map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }
        val owned = mutableListOf<Process>()
        try {
            for (mode in listOf("crash", "recover")) {
                val executable = File(System.getProperty("java.home"), "bin/${if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"}")
                val process = ProcessBuilder(executable.absolutePath, "-cp", paths.distinct().joinToString(File.pathSeparator),
                    BitwardenAttachmentRestartProbe::class.java.name, mode, root.absolutePath).redirectErrorStream(true).start()
                owned += process
                assertTrue(process.waitFor(45, TimeUnit.SECONDS), "Owned attachment probe timed out")
                val output = process.inputStream.bufferedReader().readText()
                assertEquals(0, process.exitValue(), output)
                assertTrue(output.contains(if (mode == "crash") "UPLOADING" else "VERIFIED"), output)
            }
        } finally { owned.filter { it.isAlive }.forEach { it.destroyForcibly().waitFor() }; removeOwnedAttachmentTestRoot(root) }
    }

    private suspend fun fixture(block: suspend (AttachmentFixtureServer, AttachmentDiskJournal, JvmBitwardenVaultService) -> Unit) {
        val root = Files.createTempDirectory("monica-bw-attachment-").toFile()
        val server = AttachmentFixtureServer()
        val vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto())
        try {
            vault.create(MASTER)
            val journal = AttachmentDiskJournal(vault, root)
            val service = JvmBitwardenVaultService(server)
            service.restoreCached(server.account, server.snapshot())
            block(server, journal, service)
            service.lock()
        } finally { vault.close(); removeOwnedAttachmentTestRoot(root) }
    }

    companion object {
        const val MASTER = "Synthetic-Attachment-Local-Master!"
        const val REVISION = "2026-11-19T00:00:00Z"
        val CONTENT = "Synthetic 中文 attachment\n\t😀".encodeToByteArray()
    }
}

internal fun removeOwnedAttachmentTestRoot(root: File) {
    val resolved = root.canonicalFile
    val temporary = File(System.getProperty("java.io.tmpdir")).canonicalFile
    check(resolved.parentFile == temporary && (resolved.name.startsWith("monica-bw-attachment-") || resolved.name.startsWith("monica-provider-attachment-state-")))
    check(resolved == root.absoluteFile && !Files.isSymbolicLink(root.toPath()))
    check(root.deleteRecursively())
}

internal class AttachmentDiskJournal(val vault: SecureVaultService, private val root: File) : BitwardenAttachmentJournal {
    private val payloads = JvmBackupPayloadStore(File(root, "payloads"))
    override val available = true
    var rejectPrepare = false
    var payloadOverride: ByteArray? = null
    fun encryptedBytes() = File(root, "vault.mkv").readBytes()
    suspend fun intent() = vault.getProviderConnections().pendingBitwardenAttachments.getValue("fixture")
    override suspend fun prepare(intent: BitwardenAttachmentIntent, ciphertext: ByteArray) {
        if (rejectPrepare) error("Injected checkpoint failure")
        payloads.create(intent.id, ciphertext)
        vault.saveProviderConnections(vault.getProviderConnections().copy(pendingWrites = setOf("fixture"), pendingBitwardenAttachments = mapOf("fixture" to intent)), vault.sessionGeneration, expected = vault.getProviderConnections())
    }
    override suspend fun save(intent: BitwardenAttachmentIntent) {
        val before = intent()
        check(before.id == intent.id)
        vault.saveProviderConnections(vault.getProviderConnections().copy(pendingBitwardenAttachments = mapOf("fixture" to intent)), vault.sessionGeneration, expected = vault.getProviderConnections())
    }
    override suspend fun load(id: String) = intent().also { check(it.id == id) }
    override suspend fun payload(id: String) = payloadOverride?.copyOf() ?: payloads.read(id)
}

internal class AttachmentFixtureServer : BitwardenHttpTransport {
    private val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { (it + 1).toByte() }, ByteArray(32) { (it + 33).toByte() })
    var account = BitwardenVaultAccount("account-1", "https://vault.example.test", "https://vault.example.test/identity", "https://vault.example.test/api", "alice@example.test", "device-1", "token-1", vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(key))
    var remote = buildJsonObject {
        put("id", "cipher-1"); put("type", 1); put("reprompt", 0); put("revisionDate", BitwardenAttachmentRecoveryTest.REVISION); put("favorite", false)
        put("name", JvmBitwardenCrypto.encryptString("Fixture", key)); put("notes", JvmBitwardenCrypto.encryptString("Retained notes", key))
        put("login", buildJsonObject { put("username", JvmBitwardenCrypto.encryptString("fixture", key)); put("password", JvmBitwardenCrypto.encryptString("retained-secret", key)); put("uris", JsonArray(emptyList())) })
        put("unknownExtension", buildJsonObject { put("retain", true) })
    }
    var bytes: ByteArray? = null
    var allocations = 0; var uploads = 0; var downloads = 0
    var uploadType = 0
    var loseUploadResponse = false; var loseAllocationResponse = false
    var beforeAllocation: (suspend () -> Unit)? = null
    var afterUpload: (() -> Unit)? = null
    val requests = mutableListOf<String>()
    fun protect() {
        val master = JvmBitwardenCrypto.deriveMasterKeyPbkdf2("remote-fixture-master", account.email, 2)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(master)
        val raw = key.encKey + key.macKey
        try { account = account.copy(passwordVerification = BitwardenPasswordVerification(0, 2, keyEnvelope = JvmBitwardenCrypto.encrypt(raw, stretched))) }
        finally { master.fill(0); raw.fill(0); stretched.clear() }
        remote = JsonObject(remote + ("reprompt" to JsonPrimitive(1)))
    }
    fun snapshot() = BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, sync().toString(), 1)
    fun sync() = buildJsonObject {
        put("profile", buildJsonObject { put("id", account.accountId); put("email", account.email) })
        put("ciphers", JsonArray(listOf(remote))); put("folders", JsonArray(emptyList()))
    }
    private fun response(json: JsonObject) = BitwardenHttpResponse(200, body = json.toString().encodeToByteArray())
    override suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
        requests += "${request.method} ${java.net.URI(request.url).path}"
        return when {
            request.method == "PUT" && request.url.endsWith("/ciphers/cipher-1") -> {
                val sent = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                remote = JsonObject(sent + mapOf("id" to JsonPrimitive("cipher-1"), "revisionDate" to JsonPrimitive(BitwardenAttachmentRecoveryTest.REVISION)))
                response(remote)
            }
            request.url.endsWith("/attachment/v2") -> {
                beforeAllocation?.invoke()
                allocations++
                val sent = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                val metadata = buildJsonObject { put("id", "attachment-1"); put("key", sent.getValue("key")); put("fileName", sent.getValue("fileName")); put("size", sent.getValue("fileSize")); put("url", "https://storage.example.test/download") }
                remote = JsonObject(remote + ("attachments" to JsonArray(listOf(metadata))))
                if (loseAllocationResponse) throw java.io.IOException("Injected lost allocation response")
                response(buildJsonObject { put("attachmentId", "attachment-1"); put("fileUploadType", uploadType); put("cipherResponse", remote); if (uploadType == 1) put("url", "https://storage.example.test/upload") })
            }
            request.method in setOf("POST", "PUT") -> {
                uploads++
                val metadata = remote.getValue("attachments").jsonArray.single().jsonObject
                val size = metadata.getValue("size").jsonPrimitive.content.toInt()
                if (request.method == "PUT") {
                    assertFalse("Authorization" in request.headers); bytes = request.body!!.copyOf()
                } else {
                    val marker = "Content-Type: application/octet-stream\r\n\r\n".encodeToByteArray()
                    val body = request.body!!
                    val start = (0..body.size - marker.size).first { offset -> marker.indices.all { body[offset + it] == marker[it] } } + marker.size
                    bytes = body.copyOfRange(start, start + size)
                }
                afterUpload?.invoke()
                if (loseUploadResponse) throw java.io.IOException("Injected lost upload response")
                BitwardenHttpResponse(204)
            }
            request.url.endsWith("/download") -> {
                downloads++; assertFalse("Authorization" in request.headers)
                BitwardenHttpResponse(if (bytes == null) 404 else 200, body = bytes?.copyOf() ?: byteArrayOf())
            }
            request.url.contains("/attachment/") -> response(remote.getValue("attachments").jsonArray.single().jsonObject)
            request.url.contains("/sync") -> response(sync())
            else -> response(remote)
        }
    }
}

object BitwardenAttachmentRestartProbe {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val root = File(args[1]); val server = AttachmentFixtureServer()
        val vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto())
        try {
            if (args[0] == "crash") vault.create(BitwardenAttachmentRecoveryTest.MASTER) else check(vault.unlock(BitwardenAttachmentRecoveryTest.MASTER) is VaultOpenResult.Success)
            val journal = AttachmentDiskJournal(vault, root)
            val service = JvmBitwardenVaultService(server)
            if (args[0] == "crash") {
                server.beforeAllocation = { check(journal.intent().phase == BitwardenAttachmentPhase.ALLOCATING); check(journal.payload(journal.intent().id).isNotEmpty()) }
                server.afterUpload = {
                    File(root, "remote.json").writeText(server.remote.toString(), Charsets.UTF_8)
                    File(root, "remote.payload").writeBytes(server.bytes!!)
                    println("UPLOADING"); System.out.flush(); Runtime.getRuntime().halt(0)
                }
                service.restoreCached(server.account, server.snapshot())
                service.uploadAttachmentDurably(server.account, "cipher-1", BitwardenAttachmentRecoveryTest.REVISION, "fixture.txt", BitwardenAttachmentRecoveryTest.CONTENT, journal)
                error("Crash injection not reached")
            } else {
                server.remote = Json.parseToJsonElement(File(root, "remote.json").readText(Charsets.UTF_8)).jsonObject
                server.bytes = File(root, "remote.payload").readBytes()
                service.restoreCached(server.account, server.snapshot())
                val original = journal.intent()
                check(original.phase == BitwardenAttachmentPhase.UPLOADING)
                val result = service.recoverAttachment(server.account, original.id, journal)
                check(!result.account.requiresReconciliation && journal.intent().phase == BitwardenAttachmentPhase.VERIFIED)
                check(server.allocations == 0 && server.uploads == 0 && server.downloads == 1)
                check(original.encryptedSha256 == journal.intent().encryptedSha256)
                println("VERIFIED")
            }
        } finally { vault.close() }
    }
}
