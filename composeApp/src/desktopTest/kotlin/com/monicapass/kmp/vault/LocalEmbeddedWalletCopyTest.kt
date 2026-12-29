package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

/** Real encrypted files and generated image bytes; no account, provider or device is contacted. */
class LocalEmbeddedWalletCopyTest {
    @Test fun completeCardCopyOwnsFreshAssetsAndOneParentCommitSurvivesColdRead() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (source, payloads) = f.cardSource()
            val before = f.vaultFile.readBytes()
            val originalFiles = f.encodedFiles()
            val copy = f.vault.prepareLocalEmbeddedWalletCopy(source, "parent-editor", f.vault.sessionGeneration, 20)
            assertEquals("parent-editor", copy.ownerId)
            assertEquals(f.vault.sessionGeneration, copy.generation)
            assertEquals("monica.content.wallet.bank_card", copy.fieldName)
            assertContentEquals(before, f.vaultFile.readBytes(), "Preparing a copy must not publish a parent entry")
            assertTrue(f.vault.getAll().isEmpty())
            assertEquals(source, f.vault.getSecureItems().single())
            originalFiles.forEach { (name, bytes) -> assertContentEquals(bytes, File(f.attachmentDirectory, name).readBytes()) }
            assertCopiedAssets(f, copy, payloads)
            val envelope = Json.parseToJsonElement(copy.snapshotJson).jsonObject
            val data = envelope.getValue("data").jsonObject
            assertEquals("4111111111111111", data.getValue("cardNumber").jsonPrimitive.content)
            assertEquals("Original card notes", envelope.getValue("notes").jsonPrimitive.content)
            assertTrue(envelope.getValue("favorite").jsonPrimitive.boolean)
            val faceId = data.getValue("cardFace").jsonObject.getValue("imageAttachmentName").jsonPrimitive.content
            assertEquals(copy.attachments.single { it.fileName == "face.jpg" }.id, faceId)
            val assets = envelope.getValue("assets").jsonArray.map(JsonElement::jsonObject)
            assertEquals(setOf("CARD_FACE", "FRONT", "BACK", "ATTACHMENT"), assets.map { it.getValue("role").jsonPrimitive.content }.toSet())
            assertEquals(source.bankCard!!.customFields.map { it.value }, data.getValue("customFields").jsonArray.map { it.jsonObject.getValue("value").jsonPrimitive.content })
            val parent = parentEntry(copy)
            f.vault.savePasswordProject(listOf(parent), emptySet(), 30, expectedEntries = emptyList(),
                attachmentDraftOwners = mapOf(parent.id to copy.ownerId))
            f.vault.discardLocalEmbeddedWalletCopy(copy)
            f.vault.discardSecureItemAttachmentDrafts(copy.ownerId)
            f.cold { cold ->
                val saved = cold.getAll().single()
                assertEquals(copy.snapshotJson, saved.customFields.single().value)
                assertTrue(saved.customFields.single().isProtected)
                assertEquals(source, cold.getSecureItems().single())
                saved.attachments.forEach { attachment ->
                    assertContentEquals(payloads.getValue(attachment.fileName), cold.readAttachmentContent(attachment.id))
                }
            }
        }
    }

    @Test fun noteInlineAndLegacyImageReferencesResolveToIndependentCopiedBytes() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val inlineBytes = image("png", 0xffc24080.toInt())
            val legacyBytes = image("jpg", 0xff3070c0.toInt())
            val binaryBytes = byteArrayOf(0, -1, 17, 0, 91, 42)
            val inline = f.attachment("note-source", "inline.png", inlineBytes, "image/png")
            val legacy = f.attachment("note-source", "legacy.jpg", legacyBytes, "image/jpeg")
            val binary = f.attachment("note-source", "archive.bin", binaryBytes, "application/octet-stream")
            val source = f.save(VaultSecureItem("note-source", VaultSecureItemType.NOTE, "A rich note",
                notes = "Preserved outer note", imageReferences = listOf(legacy.fileName), attachments = listOf(inline, legacy, binary),
                note = VaultNoteData("# Heading\n![diagram](monica-image://${inline.id})\nEnd", tags = listOf("private", "test"),
                    isMarkdown = true, customFields = listOf(VaultSecureField("same", "first"), VaultSecureField("same", "second", VaultSecureFieldType.HIDDEN)))))
            val before = f.vaultFile.readBytes()
            val copy = f.vault.prepareLocalEmbeddedWalletCopy(source, "note-parent", f.vault.sessionGeneration, 20)
            val data = Json.parseToJsonElement(copy.snapshotJson).jsonObject.getValue("data").jsonObject
            val content = data.getValue("content").jsonPrimitive.content
            val inlineCopy = copy.attachments.single { it.fileName == inline.fileName }
            val legacyCopy = copy.attachments.single { it.fileName == legacy.fileName }
            assertTrue("![diagram](monica-image://${inlineCopy.id})" in content)
            assertTrue("monica-image://${legacyCopy.id}" in content, "A legacy image must remain reachable in the copied note")
            assertFalse("monica-image://${inline.id}" in content)
            assertTrue(data.getValue("isMarkdown").jsonPrimitive.boolean)
            assertEquals(listOf("private", "test"), data.getValue("tags").jsonArray.map { it.jsonPrimitive.content })
            assertEquals(listOf("first", "second"), data.getValue("customFields").jsonArray.map { it.jsonObject.getValue("value").jsonPrimitive.content })
            assertCopiedAssets(f, copy, mapOf(inline.fileName to inlineBytes, legacy.fileName to legacyBytes, binary.fileName to binaryBytes))
            assertContentEquals(before, f.vaultFile.readBytes())
            assertEquals(source, f.vault.getSecureItems().single())
            val parent = parentEntry(copy)
            f.vault.savePasswordProject(listOf(parent), emptySet(), 30, expectedEntries = emptyList(),
                attachmentDraftOwners = mapOf(parent.id to copy.ownerId))
            f.cold { cold ->
                val saved = cold.getAll().single()
                assertEquals(copy.snapshotJson, saved.customFields.single().value)
                assertContentEquals(inlineBytes, cold.readAttachmentContent(inlineCopy.id))
                assertContentEquals(legacyBytes, cold.readAttachmentContent(legacyCopy.id))
                assertContentEquals(binaryBytes, cold.readAttachmentContent(saved.attachments.single { it.fileName == binary.fileName }.id))
            }
        }
    }

    @Test fun cancellingOneCopyKeepsSameOwnerOtherDraftsAndAllSourceFiles() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (source, _) = f.cardSource()
            val before = f.vaultFile.readBytes()
            val unrelated = f.attachment("same-editor", "unrelated.bin", byteArrayOf(7, 8, 9), "application/octet-stream")
            val first = f.vault.prepareLocalEmbeddedWalletCopy(source, "same-editor", f.vault.sessionGeneration, 20)
            val second = f.vault.prepareLocalEmbeddedWalletCopy(source, "same-editor", f.vault.sessionGeneration, 21)
            assertTrue(first.attachments.map { it.id }.intersect(second.attachments.map { it.id }.toSet()).isEmpty())
            f.vault.discardLocalEmbeddedWalletCopy(first)
            first.attachments.forEach { assertNull(f.blobs.read(it.id)) }
            second.attachments.forEach { assertNotNull(f.blobs.read(it.id)) }
            source.attachments.forEach { assertNotNull(f.blobs.read(it.id)) }
            assertContentEquals(byteArrayOf(7, 8, 9), f.vault.readPasswordDraftAttachment("same-editor", unrelated.id))
            assertContentEquals(before, f.vaultFile.readBytes())
            assertTrue(f.vault.getAll().isEmpty())
            f.vault.discardLocalEmbeddedWalletCopy(second)
            assertNotNull(f.blobs.read(unrelated.id))
        }
    }

    @Test fun missingOrAmbiguousReferencedAssetsNeverPublishMetadataOrCreateBlobs() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val a = f.attachment("ambiguous", "same.png", image("png", 0xff509040.toInt()), "image/png")
            val b = f.attachment("ambiguous", "same.png", image("png", 0xff903040.toInt()), "image/png")
            val ambiguous = f.save(VaultSecureItem("ambiguous", VaultSecureItemType.BANK_CARD, "Ambiguous card",
                bankCard = VaultBankCardData("4111", "Holder", "12", "2030", cardFace = VaultCardFaceConfig("same.png")),
                attachments = listOf(a, b)))
            val before = f.vaultFile.readBytes()
            val files = f.encodedFiles()
            assertFails {
                f.vault.prepareLocalEmbeddedWalletCopy(ambiguous, "target", f.vault.sessionGeneration, 20)
            }
            assertFileSetEquals(files, f.encodedFiles())
            assertContentEquals(before, f.vaultFile.readBytes())
            val missing = f.save(ambiguous.copy(bankCard = ambiguous.bankCard!!.copy(cardFace = VaultCardFaceConfig("missing.png"))))
            val missingBefore = f.vaultFile.readBytes()
            assertFails {
                f.vault.prepareLocalEmbeddedWalletCopy(missing, "target", f.vault.sessionGeneration, 21)
            }
            assertFileSetEquals(files, f.encodedFiles())
            assertContentEquals(missingBefore, f.vaultFile.readBytes())
            assertTrue(f.vault.getAll().isEmpty())
        }
    }

    @Test fun missingAndCorruptStoredBytesRejectTheWholeCopyWithoutTouchingParent() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (source, _) = f.cardSource()
            val before = f.vaultFile.readBytes()
            val missing = source.attachments.last()
            val original = assertNotNull(f.blobs.read(missing.id))
            f.blobs.delegate.delete(missing.id)
            val withoutMissing = f.encodedFiles()
            assertFails { f.vault.prepareLocalEmbeddedWalletCopy(source, "target", f.vault.sessionGeneration, 20) }
            assertFileSetEquals(withoutMissing, f.encodedFiles())
            assertContentEquals(before, f.vaultFile.readBytes())
            f.blobs.delegate.write(missing.id, original)
            original[original.lastIndex] = (original.last().toInt() xor 1).toByte()
            f.blobs.delegate.write(missing.id, original)
            val corrupted = f.encodedFiles()
            assertFails { f.vault.prepareLocalEmbeddedWalletCopy(source, "target", f.vault.sessionGeneration, 21) }
            assertFileSetEquals(corrupted, f.encodedFiles())
            assertContentEquals(before, f.vaultFile.readBytes())
            assertTrue(f.vault.getAll().isEmpty())
        }
    }

    @Test fun partialWriteThenThrowRemovesOnlyNewCopyFilesAndRetainsOtherDraft() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (source, _) = f.cardSource()
            val unrelated = f.attachment("target", "unrelated.bin", byteArrayOf(5, 9, 2), "application/octet-stream")
            val before = f.vaultFile.readBytes()
            val files = f.encodedFiles()
            f.blobs.failAfterWriteNumber = f.blobs.writes + 2
            assertFailsWith<IllegalStateException> {
                f.vault.prepareLocalEmbeddedWalletCopy(source, "target", f.vault.sessionGeneration, 20)
            }
            assertFileSetEquals(files, f.encodedFiles())
            assertContentEquals(before, f.vaultFile.readBytes())
            assertContentEquals(byteArrayOf(5, 9, 2), f.vault.readPasswordDraftAttachment("target", unrelated.id))
            assertEquals(source, f.vault.getSecureItems().single())
            assertTrue(f.vault.getAll().isEmpty())
        }
    }

    @Test fun sourceMetadataSizeOrHashMismatchCannotPublishCopiedContent() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (original, _) = f.cardSource()
            val binary = original.attachments.last()
            for (invalid in listOf(binary.copy(sizeBytes = binary.sizeBytes + 1), binary.copy(sha256Hex = "0".repeat(64)))) {
                val source = f.save(original.copy(attachments = original.attachments.dropLast(1) + invalid))
                val before = f.vaultFile.readBytes()
                val files = f.encodedFiles()
                assertFailsWith<IllegalArgumentException> {
                    f.vault.prepareLocalEmbeddedWalletCopy(source, "target", f.vault.sessionGeneration, 20)
                }
                assertContentEquals(before, f.vaultFile.readBytes())
                assertFileSetEquals(files, f.encodedFiles())
                assertTrue(f.vault.getAll().isEmpty())
            }
        }
    }

    @Test fun changedSourceAndRevokedGenerationRejectInsteadOfReturningAPreparedCopy() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (stale, _) = f.cardSource()
            val source = f.save(stale.copy(title = "Changed source"))
            val before = f.vaultFile.readBytes()
            val files = f.encodedFiles()
            assertFailsWith<IllegalArgumentException> {
                f.vault.prepareLocalEmbeddedWalletCopy(stale, "target", f.vault.sessionGeneration, 20)
            }
            assertFileSetEquals(files, f.encodedFiles())
            assertContentEquals(before, f.vaultFile.readBytes())
            val generation = f.vault.sessionGeneration
            // Session revocation is synchronous and may happen while a storage read owns the mutex.
            f.blobs.afterRead = { id -> if (id == source.attachments.last().id) {
                f.blobs.afterRead = null
                f.vault.invalidateSessionAccess()
            } }
            assertFailsWith<VaultLockedException> {
                f.vault.prepareLocalEmbeddedWalletCopy(source, "target", generation, 21)
            }
            assertFileSetEquals(files, f.encodedFiles())
            assertContentEquals(before, f.vaultFile.readBytes())
            assertFalse(f.vault.isUnlocked)
            assertNotEquals(generation, f.vault.sessionGeneration)
        }
    }

    @Test fun wrongOwnerMissingFinalAttachmentAndChangedBlobRejectTheParentCommit() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (source, _) = f.cardSource()
            val copy = f.vault.prepareLocalEmbeddedWalletCopy(source, "owner-a", f.vault.sessionGeneration, 20)
            val before = f.vaultFile.readBytes()
            val parent = parentEntry(copy)
            assertFailsWith<IllegalArgumentException> {
                f.vault.savePasswordProject(listOf(parent), emptySet(), 30, expectedEntries = emptyList(),
                    attachmentDraftOwners = mapOf(parent.id to "owner-b"))
            }
            assertFails {
                f.vault.savePasswordProject(listOf(parent.copy(attachments = parent.attachments.dropLast(1))), emptySet(), 31,
                    expectedEntries = emptyList(), attachmentDraftOwners = mapOf(parent.id to copy.ownerId))
            }
            assertContentEquals(before, f.vaultFile.readBytes())
            val damaged = copy.attachments.first()
            val encoded = assertNotNull(f.blobs.read(damaged.id))
            encoded[encoded.lastIndex] = (encoded.last().toInt() xor 1).toByte()
            f.blobs.delegate.write(damaged.id, encoded)
            assertFails {
                f.vault.savePasswordProject(listOf(parent), emptySet(), 32, expectedEntries = emptyList(),
                    attachmentDraftOwners = mapOf(parent.id to copy.ownerId))
            }
            assertContentEquals(before, f.vaultFile.readBytes())
            assertTrue(f.vault.getAll().isEmpty())
        }
    }

    @Test fun observedParentReplacementAndLaterDiscardCannotDeleteCommittedAssets() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (source, payloads) = f.cardSource()
            val copy = f.vault.prepareLocalEmbeddedWalletCopy(source, "target", f.vault.sessionGeneration, 20)
            val parent = parentEntry(copy)
            f.storage.throwAfterWrite = true
            f.vault.savePasswordProject(listOf(parent), emptySet(), 30, expectedEntries = emptyList(),
                attachmentDraftOwners = mapOf(parent.id to copy.ownerId), acceptObservedCommit = true)
            f.storage.throwAfterWrite = false
            f.vault.discardLocalEmbeddedWalletCopy(copy)
            f.vault.discardSecureItemAttachmentDrafts(copy.ownerId)
            copy.attachments.forEach { assertNotNull(f.blobs.read(it.id)) }
            f.cold { cold ->
                val saved = cold.getAll().single()
                assertEquals(parent.id, saved.id)
                assertEquals(copy.snapshotJson, saved.customFields.single().value)
                saved.attachments.forEach { assertContentEquals(payloads.getValue(it.fileName), cold.readAttachmentContent(it.id)) }
            }
        }
    }

    @Test fun untouchedDamagedAndFutureEmbeddedMetadataSurvivesTitleEditButChangedMalformedContentIsRejected() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val badAssets = """{"version":1,"id":"bad-assets","kind":"NOTE","title":"Old note","notes":"","data":{"content":"retained"},"assets":[{"role":"INLINE_IMAGE","size":1,"sha256":"${"0".repeat(64)}"}]}"""
            val missingData = """{"version":1,"id":"no-data","kind":"DOCUMENT","title":"Old document","notes":"","assets":[]}"""
            val mismatchedKind = """{"version":1,"id":"wrong-kind","kind":"ADDRESS","title":"Old address","notes":"","data":{},"assets":[]}"""
            val unknownRole = """{"version":1,"id":"future-role","kind":"ADDRESS","title":"Future asset","notes":"","data":{"future":"keep"},"assets":[{"name":"wallet-future","role":"FUTURE_RENDERED_ASSET","size":7,"sha256":"${"a".repeat(64)}","future":{"flag":true}}]}"""
            val fields = listOf(
                VaultCustomField("bad-assets", "monica.content.wallet.note", badAssets, isProtected = true),
                VaultCustomField("no-data", "monica.content.wallet.document", missingData),
                VaultCustomField("wrong-kind", "monica.content.wallet.bank_card", mismatchedKind, isProtected = true),
                VaultCustomField("future-role", "monica.content.wallet.address", unknownRole),
            )
            f.vault.upsert(VaultEntry("legacy-parent", "Old title", "legacy", "secret", customFields = fields))
            val baseline = f.vault.getAll()
            f.vault.savePasswordProject(listOf(baseline.single().copy(title = "New title")), setOf("legacy-parent"), 20,
                expectedEntries = baseline)
            val saved = f.vault.getAll().single()
            assertEquals(fields, saved.customFields)
            assertTrue(saved.attachments.isEmpty())
            f.cold { cold ->
                val reopened = cold.getAll().single()
                assertEquals("New title", reopened.title)
                assertEquals(fields, reopened.customFields, "Every opaque JSON value, field ID and protection flag must survive")
            }
            val before = f.vaultFile.readBytes()
            val changedBadAssets = JsonObject(Json.parseToJsonElement(badAssets).jsonObject + ("notes" to JsonPrimitive("edited"))).toString()
            val edited = saved.copy(customFields = saved.customFields.map { if (it.id == "bad-assets") it.copy(value = changedBadAssets) else it })
            assertFails {
                f.vault.savePasswordProject(listOf(edited), setOf(saved.id), 21, expectedEntries = listOf(saved))
            }
            assertContentEquals(before, f.vaultFile.readBytes())
            assertEquals(saved, f.vault.getAll().single())
            val added = f.attachment("legacy-editor", "new.bin", byteArrayOf(1, 4, 9), "application/octet-stream")
            assertFails {
                f.vault.savePasswordProject(listOf(saved.copy(attachments = listOf(added))), setOf(saved.id), 22,
                    expectedEntries = listOf(saved), attachmentDraftOwners = mapOf(saved.id to "legacy-editor"))
            }
            assertContentEquals(before, f.vaultFile.readBytes())
            f.cold { cold -> assertEquals(saved, cold.getAll().single()) }
        }
    }

    @Test fun providerOwnedSourceAndDeletedSourceStayOutOfLocalCopy() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val (local, _) = f.cardSource()
            for (candidate in listOf(local.copy(bitwardenVaultId = 9), local.copy(keepassDatabaseId = 8),
                local.copy(mdbxDatabaseId = 7), local.copy(keepassGroupPath = "external/group"),
                local.copy(keepassGroupUuid = "external-group"), local.copy(keepassEntryUuid = "external-entry"),
                local.copy(mdbxFolderId = "external-folder"), local.copy(bitwardenCipherId = "external-cipher"),
                local.copy(bitwardenFolderId = "external-folder"), local.copy(bitwardenRevisionDate = "2026-11-09T00:00:00Z"),
                local.copy(bitwardenLocalModified = true), local.copy(replicaGroupId = "external-replica"),
                local.copy(syncStatus = "PENDING"), local.copy(isDeleted = true, deletedAtEpochMillis = 10))) {
                val source = f.save(candidate)
                val before = f.vaultFile.readBytes()
                val files = f.encodedFiles()
                assertFailsWith<IllegalArgumentException> {
                    f.vault.prepareLocalEmbeddedWalletCopy(source, "target", f.vault.sessionGeneration, 20)
                }
                assertContentEquals(before, f.vaultFile.readBytes())
                assertFileSetEquals(files, f.encodedFiles())
                assertTrue(f.vault.getAll().isEmpty())
            }
        }
    }

    private suspend fun assertCopiedAssets(f: Fixture, copy: PreparedLocalWalletCopy, payloads: Map<String, ByteArray>) {
        assertEquals(payloads.keys, copy.attachments.map { it.fileName }.toSet())
        assertEquals(copy.attachments.size, copy.attachments.map { it.id }.distinct().size)
        val originalIds = f.vault.getSecureItems().flatMap { it.attachments }.map { it.id }.toSet()
        val assets = Json.parseToJsonElement(copy.snapshotJson).jsonObject.getValue("assets").jsonArray.map(JsonElement::jsonObject)
        assertEquals(copy.attachments.map { it.id }.toSet(), assets.map { it.getValue("name").jsonPrimitive.content }.toSet())
        copy.attachments.forEach { attachment ->
            assertTrue(attachment.id.startsWith("wallet-"))
            assertFalse(attachment.id in originalIds)
            assertEquals(VaultAttachment.SOURCE_LOCAL, attachment.source)
            assertNull(attachment.bitwardenAttachmentId)
            assertNull(attachment.bitwardenUrl)
            assertNull(attachment.keepassBinaryRef)
            val expected = payloads.getValue(attachment.fileName)
            assertEquals(expected.size.toLong(), attachment.sizeBytes)
            assertEquals(sha256(expected), attachment.sha256Hex)
            assertContentEquals(expected, f.vault.readPasswordDraftAttachment(copy.ownerId, attachment.id))
            val asset = assets.single { it.getValue("name").jsonPrimitive.content == attachment.id }
            assertEquals(sha256(expected), asset.getValue("sha256").jsonPrimitive.content)
            assertEquals(expected.size.toLong(), asset.getValue("size").jsonPrimitive.long)
            val encoded = assertNotNull(f.blobs.read(attachment.id))
            assertFalse(encoded.contentEquals(expected), "The copied file must be encrypted")
            assertNotNull(attachment.wrappedCek)
        }
    }

    private fun parentEntry(copy: PreparedLocalWalletCopy) = VaultEntry("parent", "Copied content", "parent@example.invalid", "synthetic-secret",
        customFields = listOf(VaultCustomField("embedded", copy.fieldName, copy.snapshotJson, isProtected = true)), attachments = copy.attachments)

    private class Fixture : AutoCloseable {
        val directory: File = Files.createTempDirectory("monica-kmp-embedded-copy-").toFile()
        val vaultFile = File(directory, "vault.mkv")
        val attachmentDirectory = File(directory, "attachments")
        val storage = ObservedFileStorage(JvmFileVaultStorage(vaultFile))
        val blobs = FaultingFileBlobs(JvmFileAttachmentBlobStorage(attachmentDirectory))
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        private var nextAttachment = 0
        private var nextTime = 1L

        suspend fun create() { assertIs<VaultCreateResult.Success>(vault.create(MASTER)) }

        suspend fun attachment(owner: String, name: String, bytes: ByteArray, mime: String, role: String? = null): VaultAttachment {
            val id = "source-${++nextAttachment}"
            val blob = vault.putAttachmentContent(id, bytes, owner)
            return VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, name, mime, blob.plaintextSize,
                sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1,
                walletPhotoRole = role)
        }

        suspend fun save(item: VaultSecureItem): VaultSecureItem {
            vault.saveSecureItem(item, nextTime++)
            return vault.getSecureItems().single { it.id == item.id }
        }

        suspend fun cardSource(): Pair<VaultSecureItem, Map<String, ByteArray>> {
            val payloads = linkedMapOf("face.jpg" to image("jpg", 0xffd06030.toInt()),
                "front.png" to image("png", 0xff2060a0.toInt()), "back.jpg" to image("jpg", 0xff20a060.toInt()),
                "document.bin" to ByteArray(513) { index -> (index * 37).toByte() })
            val attachments = payloads.map { (name, bytes) -> attachment("card-source", name, bytes,
                when (name.substringAfterLast('.')) { "jpg" -> "image/jpeg"; "png" -> "image/png"; else -> "application/octet-stream" },
                when (name) { "front.png" -> VaultAttachment.PHOTO_FRONT; "back.jpg" -> VaultAttachment.PHOTO_BACK; else -> null }) }
            val source = save(VaultSecureItem("card-source", VaultSecureItemType.BANK_CARD, "Synthetic card", notes = "Original card notes",
                isFavorite = true, imageReferences = attachments.filter { it.walletPhotoRole != null }.map { it.id }, attachments = attachments,
                bankCard = VaultBankCardData("4111111111111111", "Synthetic Holder", "12", "2030", "999", bankName = "Test Bank",
                    customFields = listOf(VaultSecureField("same", "first"), VaultSecureField("same", "second", VaultSecureFieldType.HIDDEN)),
                    cardFace = VaultCardFaceConfig(attachments.first().fileName, displayMode = VaultCardFaceDisplayMode.CARD_NUMBER_ONLY))))
            return source to payloads
        }

        fun encodedFiles(): Map<String, ByteArray> = attachmentDirectory.listFiles().orEmpty().filter(File::isFile).associate { it.name to it.readBytes() }

        suspend fun cold(block: suspend (SecureVaultService) -> Unit) {
            val cold = SecureVaultService(JvmFileVaultStorage(vaultFile), JvmVaultCrypto(10_000), JvmFileAttachmentBlobStorage(attachmentDirectory))
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                block(cold)
            } finally { cold.close() }
        }

        override fun close() {
            vault.close()
            check(directory.name.startsWith("monica-kmp-embedded-copy-") &&
                directory.canonicalFile.parentFile == File(System.getProperty("java.io.tmpdir")).canonicalFile)
            check(directory.deleteRecursively())
        }
    }

    private class ObservedFileStorage(delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        var throwAfterWrite = false
        override suspend fun intercept(commit: suspend () -> Unit) {
            commit()
            if (throwAfterWrite) error("injected after atomic vault replacement")
        }
    }

    private class FaultingFileBlobs(val delegate: AttachmentBlobStorage) : AttachmentBlobStorage {
        var writes = 0
        var failAfterWriteNumber: Int? = null
        var afterRead: ((String) -> Unit)? = null
        override suspend fun write(attachmentId: String, data: ByteArray): String {
            val currentWrite = ++writes
            val path = delegate.write(attachmentId, data)
            if (currentWrite == failAfterWriteNumber) error("injected after attachment replacement")
            return path
        }
        override suspend fun read(attachmentId: String): ByteArray? {
            val result = delegate.read(attachmentId)
            afterRead?.invoke(attachmentId)
            return result
        }
        override suspend fun delete(attachmentId: String) = delegate.delete(attachmentId)
    }

    private fun assertFileSetEquals(expected: Map<String, ByteArray>, actual: Map<String, ByteArray>) {
        assertEquals(expected.keys, actual.keys)
        expected.forEach { (name, bytes) -> assertContentEquals(bytes, actual.getValue(name), name) }
    }

    private companion object {
        const val MASTER = "Embedded-copy-synthetic-master-2026!"

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun image(format: String, color: Int): ByteArray {
            val raster = BufferedImage(9, 7, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until raster.height) for (x in 0 until raster.width) raster.setRGB(x, y, color xor (x * 0x100 + y))
            return ByteArrayOutputStream().use { output -> check(ImageIO.write(raster, format, output)); output.toByteArray() }
        }
    }
}
