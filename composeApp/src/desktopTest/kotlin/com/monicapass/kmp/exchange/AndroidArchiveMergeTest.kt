package com.monicapass.kmp.exchange

import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryAttachmentBlobStorage
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class AndroidArchiveMergeTest {
    @Test fun identicalFilesMergeAfterReencryptionAndArchiveRenumbering() = runTest {
        withImportedVault { vault ->
            vault.lock()
            assertIs<VaultOpenResult.Success>(vault.unlock(MASTER))
            val incoming = archive(imagesFirst = true)
            val saved = vault.getSecureItems().single()
            assertNotEquals(incoming.secureItems.single().imageReferences, saved.imageReferences)
            assertEquals(saved.attachments.map { it.id }, saved.imageReferences)
            assertNotNull(saved.attachments.first().wrappedCek)
            assertNotNull(saved.attachments.first().localPath)

            val target = vault.importTarget()
            assertEquals(2, vault.reviewPortableImport(incoming, PortableImportMode.MERGE, target))
            vault.importPortableData(incoming, PortableImportMode.MERGE, 30, target)
            val passwordFile = vault.getAll().single().attachments.single()
            val note = vault.getSecureItems().single()
            assertContentEquals(byteArrayOf(1, 2), vault.readAttachmentContent(passwordFile.id))
            assertEquals(note.attachments.map { it.id }, note.imageReferences)
            assertContentEquals(byteArrayOf(3, 4), vault.readAttachmentContent(note.imageReferences.first()))
            assertContentEquals(byteArrayOf(5, 6), vault.readAttachmentContent(note.imageReferences.last()))
        }
    }

    @Test fun missingOrReplacedFilesBlockBothPreviewAndMerge() = runTest {
        withImportedVault { vault ->
            assertConflict(vault, archive(passwordFile = null))
            assertConflict(vault, archive(passwordFile = byteArrayOf(2, 1)))
            assertConflict(vault, archive(cover = null))
            assertConflict(vault, archive(cover = byteArrayOf(4, 3)))
        }
    }

    @Test fun imageTargetsAndLegacyNamesMustMatchIndependentlyOfRecordMetadata() = runTest {
        withImportedVault { vault ->
            val incoming = archive()
            val note = incoming.secureItems.single()
            for (references in listOf(note.imageReferences.reversed(), note.imageReferences.drop(1), listOf("legacy.enc"))) {
                assertConflict(vault, incoming.copy(secureItems = listOf(note.copy(imageReferences = references))))
            }
        }
    }

    private suspend fun assertConflict(vault: SecureVaultService, incoming: PortableVaultData) {
        val before = vault.exportPortableData(40)
        val target = vault.importTarget()
        assertFailsWith<IllegalArgumentException> { vault.reviewPortableImport(incoming, PortableImportMode.MERGE, target) }
        assertFailsWith<IllegalArgumentException> { vault.importPortableData(incoming, PortableImportMode.MERGE, 30, target) }
        assertEquals(before, vault.exportPortableData(40))
        assertEquals(target, vault.importTarget())
    }

    private suspend fun withImportedVault(block: suspend (SecureVaultService) -> Unit) {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000), MemoryAttachmentBlobStorage())
        try {
            assertIs<VaultCreateResult.Success>(vault.create(MASTER))
            vault.importPortableData(archive(), PortableImportMode.MERGE, 20)
            block(vault)
        } finally {
            vault.close()
        }
    }

    private fun archive(
        passwordFile: ByteArray? = byteArrayOf(1, 2),
        cover: ByteArray? = byteArrayOf(3, 4),
        imagesFirst: Boolean = false,
    ): PortableVaultData {
        val files = mutableMapOf(
            "passwords/password_1.json" to """{"id":1,"title":"Login","password":"test"}""".encodeToByteArray(),
            "notes/item_1.json" to """{"id":1,"title":"Note","createdAt":10,"updatedAt":15,
                "itemData":"{\"content\":\"body\"}","imagePaths":"[\"cover.jpg\",\"back.jpg\"]"}""".encodeToByteArray(),
        )
        fun attachment(name: String, bytes: ByteArray, owner: String) = buildJsonObject {
            val path = "attachments_portable/$name.bin"
            files[path] = bytes
            put(owner, 1)
            put("fileName", name)
            put("mimeType", if (name.endsWith("jpg")) "image/jpeg" else "application/octet-stream")
            put("payloadPath", path)
            put("sizeBytes", bytes.size)
            put("createdAt", 10)
            put("updatedAt", 15)
        }
        val password = listOfNotNull(passwordFile?.let { attachment("login.bin", it, "parentPasswordId") })
        val images = listOfNotNull(
            cover?.let { attachment("cover.jpg", it, "parentSecureItemId") },
            attachment("back.jpg", byteArrayOf(5, 6), "parentSecureItemId"),
        )
        files["attachments_portable/attachments_portable.json"] = buildJsonObject {
            put("version", 2)
            put("entries", JsonArray(if (imagesFirst) images + password else password + images))
        }.toString().encodeToByteArray()
        return decodeAndroidArchiveFiles(files, now = 20, authenticated = true).data
    }

    private companion object {
        const val MASTER = "Archive-Merge-2026!"
    }
}
