package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.util.UUID
import kotlin.test.*
import uniffi.mdbx_ffi.*

/** A late native error must roll back both old deletion and a large Blob-backed creation. */
class NativeMdbxCapacityRollbackTest {
    @Test fun lateExternalAttachmentFailureRetainsOriginalObjectsAttachmentsAndColdHead() {
        MdbxNativeRuntime.ensureLoaded()
        val root = Files.createTempDirectory("mdbx-delta-capacity-")
        val path = root.resolve("vault.mdbx")
        val password = "synthetic-capacity-rollback-master"
        val bytes = ByteArray(6 * 1024 * 1024) { (it % 239).toByte() }
        val small = byteArrayOf(9, 8, 7)
        try {
            lateinit var project: String
            lateinit var entry: String
            lateinit var baseline: List<MdbxBranchInfo>
            val asset = UUID.randomUUID().toString()
            createVault(path.toString(), password, "capacity-rollback").use { vault ->
                project = vault.createProject("Capacity").projectId
                entry = vault.createEntry(project, "api-token", "Retained", "{}").entryId
                vault.executePcGuardedCompositeWrite(vault.info().vaultId, vault.listBranches(), UUID.randomUUID().toString(),
                    listOf(MdbxWriteCommand.UpdateEntry(entry, project, "api-token", "Retained", "{}")),
                    listOf(MdbxAttachmentBatchCommand.Create(asset, project, entry, "retained.bin", null, small)))
                baseline = vault.listBranches()
                val original = vault.getObjectSummary(entry)
                val attachments = vault.listAttachments(project, entry)
                val missing = UUID.randomUUID().toString()
                val error = assertFailsWith<MdbxFfiException.Storage> {
                    vault.executePcGuardedCompositeWrite(vault.info().vaultId, baseline, UUID.randomUUID().toString(),
                        listOf(MdbxWriteCommand.UpdateEntry(entry, project, "api-token", "Must roll back", "{}")),
                        listOf(MdbxAttachmentBatchCommand.Delete(asset),
                            MdbxAttachmentBatchCommand.Create(UUID.randomUUID().toString(), project, entry, "large.bin", null, bytes),
                            MdbxAttachmentBatchCommand.Delete(missing)))
                }
                assertTrue(error.message.orEmpty().contains(missing), "The later invalid deletion must cause rollback")
                Files.walk(java.nio.file.Path.of("$path.blobs")).use { paths ->
                    assertTrue(paths.anyMatch { Files.isRegularFile(it) }, "External ciphertext was written before the later failure")
                }
                assertEquals(original, vault.getObjectSummary(entry))
                assertEquals(attachments, vault.listAttachments(project, entry))
                assertEquals(baseline, vault.listBranches())
                assertContentEquals(small, vault.readAttachmentContent(asset, 3uL))
            }
            openVault(path.toString(), password, "capacity-independent-cold").use { cold ->
                assertEquals("Retained", cold.getObjectSummary(entry)?.title)
                assertEquals(baseline, cold.listBranches())
                assertEquals(listOf(asset), cold.listAttachments(project, entry).map { it.attachmentId })
                assertContentEquals(small, cold.readAttachmentContent(asset, 3uL))
            }
        } finally {
            bytes.fill(0); small.fill(0)
            Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }
}
