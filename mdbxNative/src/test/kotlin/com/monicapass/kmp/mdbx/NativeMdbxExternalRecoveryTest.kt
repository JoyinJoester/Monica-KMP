package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import uniffi.mdbx_ffi.*

class NativeMdbxExternalRecoveryTest {
    private val password = "synthetic-external-recovery-master"

    @Test fun consecutiveRecoveriesReuseIndependentImmutableCiphertext() = fixture { path, project, entry, asset, bytes ->
        val session=journaledSession(path,"recovery-reuse")
        val first: NativeMdbxWriteReceipt
        val second: NativeMdbxWriteReceipt
        try {
            first=session.write(session.open(password),listOf(MdbxWriteCommand.UpdateEntry(entry,project,"api-token","First","{}")))
            second=session.write(first.revision,listOf(MdbxWriteCommand.UpdateEntry(entry,project,"api-token","Second","{}")))
        } finally { session.close() }
        val one=Path.of(first.recoveryPath+".blobs");val two=Path.of(second.recoveryPath+".blobs")
        val files=Files.walk(one).use { it.filter(Files::isRegularFile).toList() }
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            assertTrue(Files.isSameFile(file,two.resolve(one.relativize(file))))
            assertFalse(Files.isSameFile(file,Path.of("$path.blobs").resolve(one.relativize(file))))
        }
        Files.move(Path.of("$path.blobs"),path.resolveSibling("source-hidden"))
        listOf(first.recoveryPath to "Before",second.recoveryPath to "First").forEach { (backup,title) ->
            openVault(backup,password,"independent").use {
                assertEquals(title,it.getObjectSummary(entry)?.title)
                assertContentEquals(bytes,it.readAttachmentContent(asset,bytes.size.toULong()))
            }
        }
    }
    private fun fixture(action: suspend (Path, String, String, String, ByteArray) -> Unit) = runBlocking {
        MdbxNativeRuntime.ensureLoaded()
        val root = Files.createTempDirectory("mdbx-external-recovery-")
        val path = root.resolve("source.mdbx")
        val bytes = ByteArray(2 * 1024 * 1024) { (it % 239).toByte() }
        val asset = UUID.randomUUID().toString()
        try {
            lateinit var project: String; lateinit var entry: String
            createVault(path.toString(), password, "external-source").use { vault ->
                project = vault.createProject("Synthetic").projectId
                entry = vault.createEntry(project, "api-token", "Before", "{}").entryId
                vault.createAttachmentWithExternalContent(UUID.randomUUID().toString(),
                    MdbxAttachmentCreateRequest(asset, project, entry, "external.bin", null), bytes,
                    MdbxAttachmentContentLimits(256uL * 1024uL, bytes.size.toULong()))
            }
            action(path, project, entry, asset, bytes)
        } finally {
            bytes.fill(0)
            Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test fun guardedWriteRecoveryRetainsExternalBytesWithoutOriginalSidecar() = fixture { path, project, entry, asset, bytes ->
        val session = journaledSession(path, "external-editor")
        val receipt = try {
            session.write(session.open(password), listOf(MdbxWriteCommand.UpdateEntry(entry, project, "api-token", "After", "{}")))
        } finally { session.close() }
        // The recovery must be independently readable, even with the source directory unavailable.
        Files.move(Path.of("$path.blobs"), path.resolveSibling("source-blobs-retained"))
        openVault(receipt.recoveryPath, password, "independent-recovery").use { recovery ->
            assertEquals("Before", recovery.getObjectSummary(entry)?.title)
            assertContentEquals(bytes, recovery.readAttachmentContent(asset, bytes.size.toULong()))
        }
    }

    @Test fun missingOrCorruptExternalBytesRejectWriteBeforeChangingHead() {
        for (corrupt in listOf(false, true)) fixture { path, project, entry, _, _ ->
            val blobs = Path.of("$path.blobs")
            val blob = Files.walk(blobs).use { paths -> paths.filter { Files.isRegularFile(it) }.findFirst().orElseThrow() }
            if (corrupt) Files.write(blob, byteArrayOf(1, 2, 3)) else Files.delete(blob)
            val before = openVault(path.toString(), password, "before").use { it.listBranches() }
            val session = journaledSession(path, "external-editor")
            try {
                val revision = session.open(password)
                assertFails { session.write(revision, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "api-token", "Must not save", "{}"))) }
                assertFails { session.changeSnapshot(revision, NativeMdbxSnapshotAction.CREATE, "Must not create") }
            } finally { session.close() }
            openVault(path.toString(), password, "after").use {
                assertEquals(before, it.listBranches())
                assertEquals("Before", it.getObjectSummary(entry)?.title)
            }
            val recoveryDir = path.parent.resolve(".monica-mdbx-recovery")
            if (Files.exists(recoveryDir)) Files.list(recoveryDir).use { paths ->
                // The verified immutable ciphertext cache may remain after refusal;
                // no published DB/manifest backup or changed source head may remain.
                assertTrue(paths.allMatch { it.fileName.toString() == ".mdbx-recovery-ciphertext" && Files.isDirectory(it) })
            }
        }
    }

    @Test fun replacedExternalContentSurvivesSnapshotRestoreFromIndependentRecovery() = fixture { path, project, entry, asset, original ->
        val replacement = ByteArray(3 * 1024 * 1024) { (it % 197).toByte() }
        val session = journaledSession(path, "snapshot-editor")
        lateinit var recoveryPath: String
        lateinit var snapshotId: String
        try {
            val checkpoint = session.changeSnapshot(session.open(password), NativeMdbxSnapshotAction.CREATE, "Original bytes")
            snapshotId = session.snapshots(checkpoint.revision).items.single().id
            val replaced = session.write(checkpoint.revision,
                listOf(MdbxWriteCommand.UpdateEntry(entry, project, "api-token", "Replaced", "{}")),
                listOf(MdbxAttachmentBatchCommand.Replace(asset, replacement)))
            assertContentEquals(replacement, session.attachment(replaced.revision, session.reveal(entry, replaced.revision).attachments.single()))
            val restored = session.changeSnapshot(replaced.revision, NativeMdbxSnapshotAction.RESTORE, snapshotId)
            recoveryPath = restored.recoveryPath
            assertContentEquals(original, session.attachment(restored.revision, session.reveal(entry, restored.revision).attachments.single()))
        } finally { session.close() }
        Files.move(Path.of("$path.blobs"), path.resolveSibling("source-blobs-retained"))
        try {
            openVault(recoveryPath, password, "snapshot-recovery").use { backup ->
                assertEquals("Replaced", backup.getObjectSummary(entry)?.title)
                assertContentEquals(replacement, backup.readAttachmentContent(asset, replacement.size.toULong()))
                backup.restoreSnapshot(snapshotId, MdbxDeviceContext(MdbxDeviceAssurance.STANDARD, false, false, false))
                assertEquals("Before", backup.getObjectSummary(entry)?.title)
                assertContentEquals(original, backup.readAttachmentContent(asset, original.size.toULong()))
            }
        } finally { replacement.fill(0) }
    }

    @Test fun existingDatabaseOrCompanionDirectoryIsNeverReusedOrRemoved() = fixture { path, _, _, _, _ ->
        val destination = path.resolveSibling("existing.mdbx")
        val marker = byteArrayOf(7, 6, 5)
        openVault(path.toString(), password, "no-clobber").use { vault ->
            Files.write(destination, marker)
            assertFails { vault.createPcRecoveryBackup(destination.toString()) }
            assertContentEquals(marker, Files.readAllBytes(destination))
            Files.delete(destination)
            val companion = Files.createDirectory(Path.of("$destination.blobs"))
            Files.write(companion.resolve("owned-by-user"), marker)
            assertFails { vault.createPcRecoveryBackup(destination.toString()) }
            assertFalse(Files.exists(destination))
            assertContentEquals(marker, Files.readAllBytes(companion.resolve("owned-by-user")))
        }
    }

    @Test fun externalAttachmentCanBeReplacedBySmallerEmbeddedContentAndColdRead() = fixture { path, project, entry, asset, _ ->
        val replacement = byteArrayOf(11, 22, 33)
        val session = journaledSession(path, "small-replacement")
        try {
            val saved = session.write(session.open(password),
                listOf(MdbxWriteCommand.UpdateEntry(entry, project, "api-token", "Smaller", "{}")),
                listOf(MdbxAttachmentBatchCommand.Replace(asset, replacement)))
            val descriptor = session.reveal(entry, saved.revision).attachments.single()
            assertEquals(3uL, descriptor.size)
            assertContentEquals(replacement, session.attachment(saved.revision, descriptor))
        } finally { session.close() }
        val cold = journaledSession(path, "small-replacement-cold")
        try {
            val revision = cold.open(password)
            assertContentEquals(replacement, cold.attachment(revision, cold.reveal(entry, revision).attachments.single()))
        } finally { cold.close() }
    }
}
