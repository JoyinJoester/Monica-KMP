package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import uniffi.mdbx_ffi.*

class NativeMdbxAssetsTest {
    private val password = "synthetic-asset-password"
    private fun fixture(action: suspend (java.nio.file.Path) -> Unit) = runBlocking {
        MdbxNativeRuntime.ensureLoaded()
        val root = Files.createTempDirectory("monica-mdbx-assets-")
        try { action(root) } finally { Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) } }
    }

    @Test fun compositeSaveHasOneCommitAuthenticatedBytesAndIndependentRecovery() = fixture { root ->
        val path = root.resolve("source.mdbx")
        val session = NativeMdbxSession(path, "asset-test")
        val project = UUID.randomUUID().toString(); val entry = UUID.randomUUID().toString(); val asset = UUID.randomUUID().toString()
        val bytes = ByteArray(512 * 1024 + 7) { (it % 239).toByte() }
        try {
            val revision = session.create(password)
            val saved = session.write(revision, listOf(MdbxWriteCommand.CreateProject(project, "Work"),
                MdbxWriteCommand.CreateEntry(entry, project, "login", "Before", """{"password_plain":"secret","unknown":9007199254740993}""")),
                listOf(MdbxAttachmentBatchCommand.Create(asset, project, entry, "fixture.bin", "application/octet-stream", bytes)))
            val detail = session.reveal(entry, saved.revision)
            assertEquals(asset, detail.attachments.single().id)
            assertContentEquals(bytes, session.attachment(saved.revision, detail.attachments.single()))
            assertEquals(7.toByte(), bytes[7], "Input buffer remains owned by the caller")
            val history = session.history(saved.revision)
            val commit = history.items.single { it.id == saved.commitId }
            assertTrue(commit.changes.any { it.objectId == entry })
            assertTrue(commit.changes.any { it.objectId == asset })
            val changed = session.write(saved.revision, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "After", detail.payload)),
                listOf(MdbxAttachmentBatchCommand.Delete(asset)))
            assertTrue(session.reveal(entry, changed.revision).attachments.isEmpty())
            openVault(changed.recoveryPath, password, "independent-recovery").use {
                assertEquals("Before", it.getObjectSummary(entry)?.title)
                assertContentEquals(bytes, it.readAttachmentContent(asset, bytes.size.toULong()))
            }
            assertEquals(NativeMdbxFailure.CHANGED, assertFailsWith<NativeMdbxException> {
                session.attachment(saved.revision, detail.attachments.single())
            }.reason)
        } finally { bytes.fill(0); session.close() }
    }

    @Test fun nativeGuardRejectsOtherWriterAndRollsBackObjectWhenAttachmentFails() = fixture { root ->
        createVault(root.resolve("source.mdbx").toString(), password, "guard-test").use { vault ->
            val project = vault.createProject("Work").projectId
            val entry = vault.createEntry(project, "login", "Before", "{}").entryId
            val stale = vault.listBranches()
            val other = vault.createEntry(project, "note", "Other", "{}").entryId
            val update = MdbxWriteCommand.UpdateEntry(entry, project, "login", "After", "{}")
            fun attachment() = MdbxAttachmentBatchCommand.Create(UUID.randomUUID().toString(), project, entry,
                "a.txt", "text/plain", "synthetic".encodeToByteArray())
            assertFails { vault.executePcGuardedCompositeWrite(vault.info().vaultId, stale,
                UUID.randomUUID().toString(), listOf(update), listOf(attachment())) }
            assertEquals("Before", vault.getObjectSummary(entry)?.title)
            assertNotNull(vault.getObjectSummary(other))
            val baseline = vault.listBranches()
            assertFails { vault.executePcGuardedCompositeWrite(vault.info().vaultId, baseline,
                UUID.randomUUID().toString(), listOf(update), listOf(attachment(), MdbxAttachmentBatchCommand.Delete(UUID.randomUUID().toString()))) }
            assertEquals("Before", vault.getObjectSummary(entry)?.title)
            assertTrue(vault.listAttachments(project, entry).isEmpty())
            assertEquals(baseline.map { it.headCommitId }, vault.listBranches().map { it.headCommitId })
            val operation = UUID.randomUUID().toString(); val upload = attachment()
            val saved = vault.executePcGuardedCompositeWrite(vault.info().vaultId, baseline, operation, listOf(update), listOf(upload))
            val replay = vault.executePcGuardedCompositeWrite(vault.info().vaultId, baseline, operation, listOf(update), listOf(upload))
            assertTrue(replay.alreadyCommitted); assertEquals(saved.commitId, replay.commitId)
            assertFails { vault.executePcGuardedCompositeWrite(vault.info().vaultId, baseline, operation,
                listOf(update), listOf(upload.copy(content = "different".encodeToByteArray()))) }
        }
    }
}
