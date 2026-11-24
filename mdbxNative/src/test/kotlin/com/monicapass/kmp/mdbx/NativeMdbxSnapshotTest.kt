package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import uniffi.mdbx_ffi.*

class NativeMdbxSnapshotTest {
    private val password = "synthetic-snapshot-password"
    private val device = MdbxDeviceContext(MdbxDeviceAssurance.STANDARD, false, false, false)

    @Test fun nativeSnapshotsRestoreEntriesAndAttachmentBytesWithIndependentRecovery() = runBlocking {
        val root = Files.createTempDirectory("mdbx-snapshot-")
        val session = NativeMdbxSession(root.resolve("fixture.mdbx"), "snapshot-test")
        val project = UUID.randomUUID().toString(); val entry = UUID.randomUUID().toString(); val asset = UUID.randomUUID().toString()
        val bytes = "snapshot authenticated bytes".encodeToByteArray()
        try {
            val first = session.write(session.create(password), listOf(MdbxWriteCommand.CreateProject(project, "Work"),
                MdbxWriteCommand.CreateEntry(entry, project, "login", "Before", """{"password_plain":"before","future":9007199254740993}""")),
                listOf(MdbxAttachmentBatchCommand.Create(asset, project, entry, "a.txt", "text/plain", bytes)))
            val checkpoint = session.changeSnapshot(first.revision, NativeMdbxSnapshotAction.CREATE, "Before editing")
            val snapshot = session.snapshots(checkpoint.revision).items.single()
            assertTrue(snapshot.intact); assertFalse(snapshot.automatic)
            val after = session.write(checkpoint.revision, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "After", """{"password_plain":"after"}""")),
                listOf(MdbxAttachmentBatchCommand.Delete(asset)))
            val preview = session.snapshotPreview(after.revision, snapshot.id)
            assertTrue(preview.current.any { it.name == "After" }); assertTrue(preview.saved.any { it.name == "Before" })
            val restored = session.changeSnapshot(after.revision, NativeMdbxSnapshotAction.RESTORE, snapshot.id)
            val detail = session.reveal(entry, restored.revision)
            assertEquals("Before", detail.item.title); assertTrue(detail.payload.contains("9007199254740993"))
            assertContentEquals(bytes, session.attachment(restored.revision, detail.attachments.single()))
            openVault(restored.recoveryPath, password, "recovery-check").use { recovery ->
                assertEquals("After", recovery.getObjectSummary(entry)?.title)
                assertTrue(recovery.listAttachments(project, entry).isEmpty())
            }
            val deleted = session.changeSnapshot(restored.revision, NativeMdbxSnapshotAction.DELETE, snapshot.id)
            assertTrue(session.snapshots(deleted.revision).items.isEmpty())
            assertEquals("Before", session.reveal(entry, deleted.revision).item.title)
        } finally { session.close(); Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) } }
    }

    @Test fun ffiSnapshotGuardRejectsStaleReviewsWithoutChangingEntriesOrSnapshots() {
        MdbxNativeRuntime.ensureLoaded()
        val root = Files.createTempDirectory("mdbx-snapshot-guard-")
        try { createVault(root.resolve("fixture.mdbx").toString(), password, "guard-test").use { vault ->
            val project = vault.createProject("Work").projectId
            val entry = vault.createEntry(project, "login", "Before", "{}").entryId
            val snapshot = vault.createManualSnapshot("Baseline", device)
            val stale = vault.listBranches()
            vault.updateEntry(project, entry, "login", "After", "{}")
            val baseline = vault.listBranches()
            for (action in listOf("create", "restore", "delete")) {
                assertFails { vault.executePcGuardedSnapshot(vault.info().vaultId, stale, action,
                    if (action == "create") "Unreviewed" else snapshot.snapshotId, device) }
                assertEquals("After", vault.getObjectSummary(entry)?.title)
                assertEquals(listOf(snapshot.snapshotId), vault.listManagedSnapshots(50u, null).items.map { it.snapshotId })
                assertEquals(baseline, vault.listBranches())
            }
            assertFails { vault.executePcGuardedSnapshot(vault.info().vaultId, baseline, "restore", UUID.randomUUID().toString(), device) }
            assertEquals(baseline, vault.listBranches())
        } } finally { Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) } }
    }
}
