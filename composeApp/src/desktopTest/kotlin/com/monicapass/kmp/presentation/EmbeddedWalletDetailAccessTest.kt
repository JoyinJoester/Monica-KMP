package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class EmbeddedWalletDetailAccessTest {
    @Test fun coldParentReadAndExportValidateAssetsAndNeverUseIndependentItemIdentity() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val before = f.snapshot()
            val cold = f.newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                var buffer: ByteArray? = null
                var copied: ByteArray? = null
                var request: ExchangeSaveRequest? = null
                val access = f.access(cold) { saved -> buffer = saved.bytes; copied = saved.bytes.copyOf(); request = saved }
                val bytes = assertNotNull(access.read(f.asset.requirement.name))
                try { assertContentEquals(PAYLOAD, bytes) } finally { bytes.fill(0) }
                access.export(f.asset.requirement.name)
                assertContentEquals(PAYLOAD, copied)
                assertTrue(assertNotNull(buffer).all { it == 0.toByte() })
                assertEquals("proof.bin", request?.suggestedName)
                assertEquals("application/octet-stream", request?.mimeType)
                assertNull(access.read(f.ordinary.id))
                assertNull(access.read("independent-source-file"))
                access.close()
                assertFalse(access.isCurrent)
                assertNull(access.read(f.asset.requirement.name))
            } finally { cold.close() }
            f.assertFiles(before)
        }
    }

    @Test fun closedOrReplacedParentDuringReadDiscardsLateResultAndDoesNotExport() = runBlocking<Unit> {
        for (close in listOf(false, true)) Fixture().use { f ->
            f.seed()
            val before = f.snapshot()
            var current = true
            var exported = false
            val access = f.access(current = { current }) { exported = true }
            f.blobs.blockedId = f.asset.requirement.name
            val result = async(Dispatchers.Default) { access.export(f.asset.requirement.name) }
            withTimeout(10_000) { f.blobs.entered.await() }
            if (close) access.close() else current = false
            f.blobs.release.complete(Unit)
            withTimeout(10_000) { result.await() }
            assertFalse(exported)
            assertFalse(access.isCurrent)
            f.assertFiles(before)
        }
    }

    @Test fun cancellationDuringReadCannotPublishOrExportLatePlaintext() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val before = f.snapshot()
            var exported = false
            val access = f.access { exported = true }
            f.blobs.blockedId = f.asset.requirement.name
            val job = launch(Dispatchers.Default) { access.export(f.asset.requirement.name) }
            withTimeout(10_000) { f.blobs.entered.await() }
            job.cancel()
            f.blobs.release.complete(Unit)
            withTimeout(10_000) { job.join() }
            assertTrue(job.isCancelled)
            assertFalse(exported)
            f.assertFiles(before)
        }
    }

    @Test fun lockDuringReadRejectsOldAccessEvenAfterUnlockAndRetainsAllFiles() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val before = f.snapshot()
            var exported = false
            val access = f.access { exported = true }
            f.blobs.blockedId = f.asset.requirement.name
            val result = async(Dispatchers.Default) { runCatching { access.export(f.asset.requirement.name) } }
            withTimeout(10_000) { f.blobs.entered.await() }
            val previousGeneration = f.vault.sessionGeneration
            f.vault.invalidateSessionAccess()
            f.blobs.release.complete(Unit)
            assertTrue(withTimeout(10_000) { result.await() }.isFailure)
            assertFalse(exported)
            f.vault.clearRevokedSession(previousGeneration = previousGeneration)
            assertIs<VaultOpenResult.Success>(f.vault.unlock(MASTER))
            assertFalse(access.isCurrent)
            assertNull(access.read(f.asset.requirement.name))
            f.assertFiles(before)
        }
    }

    @Test fun exactParentRevisionAndMetadataMembershipAreRequiredAtServiceBoundary() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val generation = f.vault.sessionGeneration
            val ordinaryRequirement = EmbeddedWalletAssetRequirement(f.ordinary.id, f.ordinary.sizeBytes, f.ordinary.sha256Hex!!)
            assertFailsWith<IllegalArgumentException> { f.vault.readEmbeddedWalletAttachment(f.parent, ordinaryRequirement, generation) }
            val access = f.access()
            f.vault.saveEntry(f.parent.copy(title = "Changed parent title"), 10)
            assertFailsWith<IllegalArgumentException> { access.read(f.asset.requirement.name) }
            val latest = f.vault.getAll().single()
            val beforeRead = f.snapshot()
            val bytes = f.vault.readEmbeddedWalletAttachment(latest, f.asset.requirement, generation)
            try { assertContentEquals(PAYLOAD, bytes) } finally { bytes.fill(0) }
            f.assertFiles(beforeRead)
        }
    }

    @Test fun exportFailureStillClearsPlaintextAndPreservesVaultAndBlobBytes() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val before = f.snapshot()
            var buffer: ByteArray? = null
            val access = f.access { request -> buffer = request.bytes; error("Synthetic export failure") }
            assertFailsWith<IllegalStateException> { access.export(f.asset.requirement.name) }
            assertTrue(assertNotNull(buffer).all { it == 0.toByte() })
            f.assertFiles(before)
        }
    }

    @Test fun matchingButIncorrectSavedMetadataCannotAuthorizeDifferentEncryptedAssetBytes() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val wrongHash = "0".repeat(64)
            val original = f.parent.customFields.single()
            val envelope = Json.parseToJsonElement(original.value).jsonObject
            val assets = envelope.getValue("assets").jsonArray.map { JsonObject(it.jsonObject + ("sha256" to JsonPrimitive(wrongHash))) }
            val altered = f.parent.copy(customFields = listOf(original.copy(value = JsonObject(envelope + ("assets" to JsonArray(assets))).toString())),
                attachments = f.parent.attachments.map { if (it.id == f.asset.requirement.name) it.copy(sha256Hex = wrongHash) else it })
            // Simulate historical/imported metadata: generic saves retain it without touching the blob.
            f.vault.saveEntry(altered, 10)
            val parent = f.vault.getAll().single()
            val asset = f.asset.copy(requirement = f.asset.requirement.copy(sha256 = wrongHash))
            var exported = false
            val access = EmbeddedWalletDetailAccess(parent, listOf(asset), f.vault.sessionGeneration, f.vault, { true }, { exported = true })
            val before = f.snapshot()
            assertFailsWith<IllegalArgumentException> { access.export(asset.requirement.name) }
            assertFalse(exported)
            f.assertFiles(before)
            val actual = f.vault.readAttachmentContent(asset.requirement.name)
            try { assertContentEquals(PAYLOAD, actual) } finally { actual.fill(0) }
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-embedded-detail-access-").toFile()
        val file = File(directory, "vault.mkv")
        val blobs = BlockingStorage(JvmFileAttachmentBlobStorage(File(directory, "attachments")))
        val vault = newService()
        lateinit var parent: VaultEntry
        lateinit var ordinary: VaultAttachment
        lateinit var asset: EmbeddedWalletDetailAsset
        fun newService() = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(10_000), blobs,
            workerContext = Dispatchers.IO.limitedParallelism(1))
        suspend fun seed() {
            assertIs<VaultCreateResult.Success>(vault.create(MASTER))
            val original = vault.createLocalWalletDraftAttachment("source", vault.sessionGeneration, PAYLOAD.copyOf(), "proof.bin", "application/octet-stream", null, 1)
            vault.saveSecureItem(VaultSecureItem("source", VaultSecureItemType.BANK_CARD, "Source",
                bankCard = VaultBankCardData("4111", "Holder", "12", "2030"), attachments = listOf(original)), 2)
            val copy = vault.prepareLocalEmbeddedWalletCopy(vault.getSecureItems().single(), "owner", vault.sessionGeneration, 3)
            ordinary = vault.createLocalWalletDraftAttachment("owner", vault.sessionGeneration, byteArrayOf(7, 8), "ordinary.bin", "application/octet-stream", null, 3)
            val prepared = VaultEntry("parent", "Parent", "user", "secret",
                customFields = listOf(VaultCustomField("wallet", copy.fieldName, copy.snapshotJson, isProtected = true)),
                attachments = copy.attachments + ordinary)
            vault.savePasswordProject(listOf(prepared), emptySet(), 4, expectedEntries = emptyList(), attachmentDraftOwners = mapOf(prepared.id to "owner"))
            parent = vault.getAll().single()
            val required = embeddedWalletAssetRequirements(parent.customFields).single()
            asset = EmbeddedWalletDetailAsset(required, "../folder/\u0001proof.bin", "application/octet-stream")
        }
        fun access(service: SecureVaultService = vault, current: () -> Boolean = { true }, save: suspend (ExchangeSaveRequest) -> Unit = {}) =
            EmbeddedWalletDetailAccess(parent, listOf(asset), service.sessionGeneration, service, current, save)
        fun snapshot() = directory.walkTopDown().filter(File::isFile).associate { it.relativeTo(directory).path to it.readBytes() }
        fun assertFiles(expected: Map<String, ByteArray>) {
            val actual = snapshot(); assertEquals(expected.keys, actual.keys)
            expected.forEach { (name, bytes) -> assertContentEquals(bytes, actual.getValue(name), name) }
        }
        override fun close() {
            blobs.release.complete(Unit); vault.close()
            check(directory.name.startsWith("monica-embedded-detail-access-")); directory.deleteRecursively()
        }
    }

    private class BlockingStorage(private val delegate: AttachmentBlobStorage) : AttachmentBlobStorage {
        @Volatile var blockedId: String? = null
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        override suspend fun read(attachmentId: String): ByteArray? {
            if (attachmentId == blockedId) { entered.complete(Unit); release.await() }
            return delegate.read(attachmentId)
        }
        override suspend fun write(attachmentId: String, data: ByteArray) = delegate.write(attachmentId, data)
        override suspend fun delete(attachmentId: String) = delegate.delete(attachmentId)
    }
    private companion object {
        const val MASTER = "Embedded-Detail-Access-Synthetic!"
        val PAYLOAD = byteArrayOf(0, -1, 2, 55, 0, 92)
    }
}
