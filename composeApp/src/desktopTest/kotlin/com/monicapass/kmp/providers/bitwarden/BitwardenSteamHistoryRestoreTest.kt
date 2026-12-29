package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.*

internal class ReplacementDiskHistory(private val vault: SecureVaultService, root: File) : BitwardenSteamReplacementHistory {
    private val payloads = JvmBackupPayloadStore(File(root, "payloads")).steamReplacement
    override val available = true
    override suspend fun loadVerified(id: String): BitwardenSteamReplacementRecord =
        requireNotNull(vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"].orEmpty().singleOrNull { it.id == id })
            .also { BitwardenSteamReplacementPolicy.validate(it); check(it.phase == BitwardenSteamReplacementPhase.VERIFIED) }
    override suspend fun originalPayload(id: String) = payloads.read(loadVerified(id).originalPayloadId)
    override suspend fun uploadPayload(id: String): ByteArray { loadVerified(id); return payloads.read(id) }
}

/** Production full replacement coordinator, native/file MACs and encrypted cold persistence. */
class BitwardenSteamHistoryRestoreTest {
    @Test fun exactNormalMissingAndLocalIdentityHistoryRestoresAsNewReplacementAndCanBeReapplied() = runBlocking {
        val local = missingNativeSteamRaw.replace("\"monica_missing_steamid\":true,", "\"monica_local_steamid\":\"monica-missing-steamid-0123456789abcdef\",")
        for (raw in listOf(nativeSteamRaw, missingNativeSteamRaw, local)) for (type in 0..1) fixture(raw) { f ->
            val identityCase = listOf(nativeSteamRaw, missingNativeSteamRaw, local).indexOf(raw)
            suspend fun <T> stage(name: String, block: suspend () -> T): T = try { block() } catch (failure: Throwable) {
                throw AssertionError("Synthetic history case=$identityCase uploadType=$type stage=$name counts=${f.server.allocations}/${f.server.uploads}/${f.server.deletes} lastRequests=${f.server.requests.takeLast(5)}", failure)
            }
            f.server.uploadType = type
            val first = stage("initial-replacement") { f.replace() }; val updated = f.server.decryptPayload("new")
            val restored = stage("restore-original") { f.restore(first.record.id) }
            assertEquals(BitwardenSteamReplacementPhase.VERIFIED, restored.record.phase)
            assertEquals(first.record.id, restored.record.restoredFromId)
            assertEquals("76561198000000001", restored.record.steamId)
            assertEquals(raw, f.server.decryptPayload("new2"))
            assertEquals(listOf("notes", "new2"), restored.view.ciphers.single().attachments.map { it.id })
            assertEquals(first.record.originalCipherJson.let { Json.parseToJsonElement(it).jsonObject["vendor"] }, f.server.remote["vendor"])
            assertEquals(first.record.originalCipherJson.let { Json.parseToJsonElement(it).jsonObject["fields"] }, f.server.remote["fields"])
            val history = f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"]!!
            assertEquals(listOf(first.record, restored.record), history)
            val retained = f.history.originalPayload(first.record.id)
            try { assertContentEquals(f.server.originalEncrypted, retained) } finally { retained.fill(0) }
            val beforeRestore = f.history.originalPayload(restored.record.id)
            try { assertContentEquals(f.server.encrypted("new"), beforeRestore) } finally { beforeRestore.fill(0) }
            assertEquals(2, f.server.allocations); assertEquals(2, f.server.uploads); assertEquals(2, f.server.deletes)
            val reapplied = stage("reapply-new-history") { f.restore(restored.record.id) }
            assertEquals(updated, f.server.decryptPayload("new3"))
            assertEquals(restored.record.id, reapplied.record.restoredFromId)
            assertEquals(3, f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"]!!.size)
            assertEquals(3, f.server.allocations); assertEquals(3, f.server.uploads); assertEquals(3, f.server.deletes)
            assertFalse(File(f.root, "vault.mkv").readBytes().decodeToString().contains("replacement-access"))
        }
    }

    @Test fun laterCompleteCipherRevisionOtherAttachmentAndPayloadChangesRejectBeforeAnyWrite() = runBlocking {
        for (change in listOf("revision", "vendor", "field", "attachment", "payload", "during-read")) fixture { f ->
            val first = f.replace()
            when (change) {
                "revision" -> f.server.remote = JsonObject(f.server.remote + ("revisionDate" to JsonPrimitive("later")))
                "vendor" -> f.server.remote = JsonObject(f.server.remote + ("vendor" to JsonPrimitive("later")))
                "field" -> f.server.remote = JsonObject(f.server.remote + ("fields" to JsonArray(emptyList())))
                "attachment" -> f.server.remote = JsonObject(f.server.remote + ("attachments" to JsonArray(f.server.attachments().map {
                    if (it["id"]!!.jsonPrimitive.content == "notes") JsonObject(it + ("key" to JsonPrimitive("2.later"))) else it
                })))
                "payload" -> f.server.encrypted("new")[20] = (f.server.encrypted("new")[20].toInt() xor 1).toByte()
                else -> { f.server.newReads = 0; f.server.afterNewRead = { f.server.remote = JsonObject(f.server.remote + ("vendor" to JsonPrimitive("during-read"))) } }
            }
            if (change != "during-read") f.service.restoreCached(f.account, f.server.snapshot())
            assertFailsWith<BitwardenVaultException> { f.restore(first.record.id) }
            assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
            assertEquals(listOf(first.record), f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"])
        }
    }

    @Test fun corruptedRetainedBytesMacMetadataAndForeignBindingsNeverReachWrites() = runBlocking {
        for (case in listOf("old-hash", "new-hash", "old-mac", "document", "account", "device")) fixture { f ->
            val first = f.replace(); val payloads = JvmBackupPayloadStore(File(f.root, "payloads")).steamReplacement
            var changed = first.record
            if (case in setOf("old-hash", "new-hash", "old-mac")) {
                val id = if (case == "new-hash") first.record.id else first.record.originalPayloadId
                val bytes = payloads.read(id)
                try {
                    bytes[20] = (bytes[20].toInt() xor 1).toByte()
                    payloads.remove(id); payloads.create(id, bytes)
                    if (case == "old-mac") changed = changed.copy(originalEncryptedSha256 = providerSha256(bytes))
                } finally { bytes.fill(0) }
            } else changed = when (case) {
                "document" -> changed.copy(originalCipherSha256 = "f".repeat(64))
                "account" -> changed.copy(accountBinding = "f".repeat(64))
                else -> changed.copy(deviceBinding = "f".repeat(64))
            }
            f.vault.saveProviderConnections(f.vault.getProviderConnections().copy(bitwardenSteamReplacementHistory = mapOf("fixture" to listOf(changed))), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            assertFailsWith<BitwardenVaultException> { f.restore(first.record.id) }
            assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
        }
    }

    @Test fun coldInterruptedIdentitylessRestorationNeverReplaysAllocationUploadOrUncertainDelete() = runBlocking {
        for (loss in listOf("upload", "delete", "reject-delete", "allocate", "allocated")) fixture(missingNativeSteamRaw) { f ->
            val first = f.replace()
            when (loss) {
                "upload" -> f.server.loseUpload = true
                "delete" -> f.server.loseDelete = true
                "reject-delete" -> f.server.rejectDelete = true
                "allocate" -> f.server.loseAllocation = true
                else -> f.journal.rejectUploading = true
            }
            val failure = assertFailsWith<BitwardenVaultException> { f.restore(first.record.id) }
            f.cold(assertNotNull(failure.account))
            val pending = f.journal.record(); assertEquals(first.record.id, pending.restoredFromId)
            assertEquals("", pending.restoration!!.targetSteamId)
            val counts = Triple(f.server.allocations, f.server.uploads, f.server.deletes)
            when (loss) {
                "upload" -> {
                    val ready = f.recover(); assertEquals(BitwardenSteamReplacementPhase.READY_TO_REMOVE, ready.record.phase)
                    assertEquals(counts, Triple(f.server.allocations, f.server.uploads, f.server.deletes))
                    f.recover(true); assertEquals(2, f.server.deletes); assertEquals(missingNativeSteamRaw, f.server.decryptPayload("new2"))
                }
                "delete" -> { val done = f.recover(); assertEquals(BitwardenSteamRemovalProof.VERIFIED_ABSENT, done.record.removalProof) }
                else -> { repeat(2) { assertFailsWith<BitwardenVaultException> { f.recover(true) } }; assertEquals(counts, Triple(f.server.allocations, f.server.uploads, f.server.deletes)) }
            }
            assertEquals(2, f.server.allocations)
            if (loss in setOf("upload", "delete")) assertEquals(2, f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"]!!.size)
            else assertTrue("fixture" in f.vault.getProviderConnections().pendingWrites)
        }
    }

    @Test fun finalPublicationFailurePreservesBothHistoriesAndCompletesOnlyTheMatchingPendingOperation() = runBlocking {
        fixture(missingNativeSteamRaw) { f ->
            val first = f.replace(); f.journal.rejectComplete = true
            val failure = assertFailsWith<BitwardenVaultException> { f.restore(first.record.id) }
            assertEquals(BitwardenSteamReplacementPhase.VERIFIED, f.journal.record().phase)
            assertEquals(listOf(first.record), f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"])
            f.cold(assertNotNull(failure.account)); val complete = f.recover()
            assertEquals(2, f.server.deletes); assertEquals(2, f.vault.getProviderConnections().bitwardenSteamReplacementHistory["fixture"]!!.size)
            assertEquals(missingNativeSteamRaw, f.server.decryptPayload(complete.record.upload.attachmentId!!))
            assertFalse("fixture" in f.vault.getProviderConnections().pendingWrites)
        }
    }

    @Test fun protectedRestoreRequiresItsOwnPasswordAndDoesNotPublishReusableReadAuthorization() = runBlocking {
        fixture(missingNativeSteamRaw) { f ->
            f.server.protect(); f.service.restoreCached(f.account, f.server.snapshot())
            val first = f.replaceProtected(f.server.password)
            f.service.revealProtectedCipher(f.account, "steam", "r3", f.server.password)
            assertFailsWith<BitwardenVaultException> { f.restore(first.record.id) }
            val before = f.server.requests.size
            assertEquals(BitwardenVaultError.AUTHENTICATION, assertFailsWith<BitwardenVaultException> { f.restoreProtected(first.record.id, "wrong") }.error)
            assertEquals(before, f.server.requests.size)
            val restored = f.restoreProtected(first.record.id, f.server.password)
            assertEquals(missingNativeSteamRaw, f.server.decryptPayload(restored.record.upload.attachmentId!!))
            assertFailsWith<BitwardenVaultException> { f.service.downloadAttachment(f.account, "steam", restored.record.upload.attachmentId!!) }
            assertEquals(2, f.server.allocations); assertEquals(2, f.server.uploads); assertEquals(2, f.server.deletes)
        }
    }

    @Test fun restorationIdentityOrFinalCipherBindingsCannotBeChangedDuringColdRecovery() = runBlocking {
        for (part in listOf("source", "target", "final")) fixture(missingNativeSteamRaw) { f ->
            val first = f.replace(); f.server.loseUpload = true
            val failure = assertFailsWith<BitwardenVaultException> { f.restore(first.record.id) }
            f.cold(assertNotNull(failure.account))
            val pending = f.journal.record(); val binding = assertNotNull(pending.restoration)
            val changed = pending.copy(restoration = when (part) {
                "source" -> binding.copy(currentSteamId = "")
                "target" -> binding.copy(targetSteamId = pending.steamId)
                else -> binding.copy(selectedFinalCipherSha256 = "f".repeat(64))
            })
            f.vault.saveProviderConnections(f.vault.getProviderConnections().copy(pendingBitwardenSteamReplacements = mapOf("fixture" to changed)), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            assertFailsWith<BitwardenVaultException> { f.recover(true) }
            assertEquals(2, f.server.allocations); assertEquals(2, f.server.uploads); assertEquals(1, f.server.deletes)
        }
    }

    @Test fun transportUrlRotationAndAttachmentOrderAreAcceptedButUnknownMetadataAndRevisionAreNot() = runBlocking {
        fixture { f ->
            val first = f.replace()
            f.server.remote = JsonObject(f.server.remote + ("attachments" to JsonArray(f.server.attachments().reversed().map {
                JsonObject(it + ("url" to JsonPrimitive("https://storage.example.test/rotated/${it["id"]!!.jsonPrimitive.content}")))
            })))
            f.service.restoreCached(f.account, f.server.snapshot())
            // Metadata response uses the selected native URL; point it back to the same synthetic ciphertext.
            // The transport below is read-only and preserves the production URL validation.
            val transport = object : com.monicapass.kmp.send.BitwardenHttpTransport {
                override suspend fun execute(request: com.monicapass.kmp.send.BitwardenHttpRequest): com.monicapass.kmp.send.BitwardenHttpResponse =
                    f.server.execute(if (request.url.contains("/rotated/")) request.copy(url = request.url.replace("/rotated/", "/")) else request)
            }
            f.service = JvmBitwardenVaultService(transport); f.service.restoreCached(f.account, f.server.snapshot())
            val restored = f.restore(first.record.id)
            assertEquals(nativeSteamRaw, f.server.decryptPayload(restored.record.upload.attachmentId!!))
            assertEquals(2, f.server.deletes)
        }
    }

    @Test fun productionHistoryReaderNeverLoadsPendingAndCannotCompleteAnUnrelatedWriteGate() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            f.app.confirmNativeSteamSession(f.review()); settleNativeSteam(f.app)
            val key = f.state.activeKey; val completed = f.state.connections.bitwardenSteamReplacementHistory[key]!!.single()
            val history = f.state.steamReplacementHistory(f.state.desktopLibraryEpoch, key, completed)
            assertEquals(completed, history.loadVerified(completed.id))
            val old = history.originalPayload(completed.id)
            try { assertContentEquals(f.server.originalEncrypted, old) } finally { old.fill(0) }
            assertFailsWith<IllegalArgumentException> { history.loadVerified(completed.originalPayloadId) }
            f.vault.saveProviderConnections(f.state.connections.copy(pendingWrites = setOf(key)), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            val saved = f.state.connections.bitwarden.single(); f.state.lock(); f.state.hydrate(); f.state.show(); f.state.openBitwarden(saved); f.settle()
            assertFailsWith<CancellationException> { history.loadVerified(completed.id) }
            val reopened = f.state.desktopLibraryEpoch
            assertEquals(completed, f.state.steamReplacementHistory(reopened, key, completed).loadVerified(completed.id))
            val journal = f.state.steamReplacementJournal(reopened, key)
            assertFailsWith<IllegalArgumentException> { journal.load(completed.id) }
            assertFailsWith<IllegalStateException> { journal.complete(completed, f.state.bitwardenView!!) }
            assertTrue(key in f.vault.getProviderConnections().pendingWrites)
        }
    }

    private suspend fun fixture(raw: String = nativeSteamRaw, block: suspend (ReplacementFixture) -> Unit) {
        ReplacementFixture(raw).use { f ->
            f.vault.create(ReplacementFixture.MASTER); f.service.restoreCached(f.account, f.server.snapshot()); block(f)
        }
    }
}
