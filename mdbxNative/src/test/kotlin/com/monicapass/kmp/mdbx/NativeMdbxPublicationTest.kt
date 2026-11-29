package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import uniffi.mdbx_ffi.*
import kotlin.test.*

class NativeMdbxPublicationTest {
    @Test fun existingDirectoryAfterFailedParentBarrierMustBeResynchronizedBeforeDispatch() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-directory-retry-")
        val journal = NativeMdbxJournal(root.resolve("new-parent/source"), JournalFixtureCipher)
        var initializeNewDirectory = false
        val s = NativeMdbxSession(root.resolve("vault.mdbx"), "synthetic", journalFactory = {
            if (initializeNewDirectory) journal else NativeMdbxJournal(root.resolve("bootstrap"), JournalFixtureCipher)
        })
        val seen = mutableListOf<java.nio.file.Path>()
        var executed = false
        try {
            val revision = s.create("synthetic-directory-master")
            initializeNewDirectory = true
            s.operationBoundaryObserver = { boundary, _ -> if (boundary == "EXECUTING") executed = true }
            journal.directorySyncObserver = { directory ->
                seen.add(directory)
                if (directory == root) error("synthetic parent barrier failure after mkdir")
            }
            repeat(2) {
                assertFails { s.write(revision, listOf(MdbxWriteCommand.CreateProject(UUID.randomUUID().toString(), "blocked"))) }
                assertTrue(Files.isDirectory(root.resolve("new-parent/source")))
                assertFalse(executed)
                assertTrue(s.collections(expected = revision).items.isEmpty())
            }
            assertEquals(2, seen.count { it == root })
            seen.clear()
            journal.directorySyncObserver = { seen.add(it) }
            val receipt = s.write(revision, listOf(MdbxWriteCommand.CreateProject(UUID.randomUUID().toString(), "once")))
            assertTrue(executed)
            assertTrue(seen.indexOf(root) < seen.indexOf(root.resolve("new-parent")))
            assertTrue(seen.indexOf(root.resolve("new-parent")) < seen.indexOf(root.resolve("new-parent/source")))
            assertEquals(1, s.collections(expected = receipt.revision).items.size)
        } finally { s.close() }
    }

    @Test fun exactAcknowledgmentRetriesAfterAckedCleanupAndLostResponseWithoutBusinessWrites() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-ack-retry-")
        val journal = NativeMdbxJournal(root.resolve("journal"), JournalFixtureCipher)
        val s = NativeMdbxSession(root.resolve("vault.mdbx"), "synthetic", journalFactory = { journal })
        try {
            var revision = s.create("synthetic-ack-master")
            for (phase in listOf("ACKED", "CLEANUP", "response")) {
                val receipt = s.write(revision, listOf(MdbxWriteCommand.CreateProject(UUID.randomUUID().toString(), phase)))
                revision = receipt.revision
                val unrelated = s.write(revision, listOf(MdbxWriteCommand.CreateProject(UUID.randomUUID().toString(), "unrelated")))
                revision = unrelated.revision
                val history = s.history(revision).items.map { it.id }
                journal.cleanupBoundaryObserver = { boundary, _ -> if (boundary == phase) error("synthetic interrupted cleanup") }
                if (phase == "response") s.acknowledgeOperation(receipt.operationId!!, receipt.proof!!, receipt.commitId)
                else assertFails { s.acknowledgeOperation(receipt.operationId!!, receipt.proof!!, receipt.commitId) }
                journal.cleanupBoundaryObserver = null
                assertFails { s.acknowledgeOperation(receipt.operationId!!, "0".repeat(64), receipt.commitId) }
                assertFails { s.acknowledgeOperation(receipt.operationId!!, receipt.proof!!, UUID.randomUUID().toString()) }
                s.acknowledgeOperation(receipt.operationId!!, receipt.proof!!, receipt.commitId)
                s.acknowledgeOperation(receipt.operationId!!, receipt.proof!!, receipt.commitId)
                assertEquals(listOf(unrelated.operationId), s.pendingOperations().map { it.id })
                assertEquals(history, s.history(revision).items.map { it.id })
                s.acknowledgeOperation(unrelated.operationId!!, unrelated.proof!!, unrelated.commitId)
            }
            assertFails { s.acknowledgeOperation(UUID.randomUUID().toString(), "0".repeat(64), null) }
            val project = s.collections(expected = revision).items.first().id
            assertFails { s.write(revision, listOf(MdbxWriteCommand.CreateProject(project, "duplicate"))) }
            val rejected = s.pendingOperations().single()
            assertEquals(NativeMdbxOperationStatus.NOT_APPLIED, rejected.status)
            s.acknowledgeOperation(rejected.id, rejected.proof, null)
            s.acknowledgeOperation(rejected.id, rejected.proof, null)
            assertFails { s.acknowledgeOperation(rejected.id, "0".repeat(64), null) }
            s.close(); s.open("synthetic-ack-master")
            assertFails { s.acknowledgeOperation(rejected.id, rejected.proof, null) }
        } finally { s.close() }
    }

    @Test fun barrierOrderAndFailuresCannotPublishSuccessEarly() = runBlocking<Unit> {
        for (status in listOf(NativeMdbxOperationStatus.PREPARED, NativeMdbxOperationStatus.EXECUTING, NativeMdbxOperationStatus.COMMITTED)) {
            val root = Files.createTempDirectory("mdbx-publication-${status.name}-")
            val journal = NativeMdbxJournal(root.resolve("new-parent/source"), JournalFixtureCipher)
            val path = root.resolve("vault.mdbx")
            val s = NativeMdbxSession(path, "synthetic", journalFactory = { journal })
            val project = UUID.randomUUID().toString()
            val order = mutableListOf<String>()
            try {
                val revision = s.create("synthetic-publication-master")
                journal.publicationBoundaryObserver = { phase, record ->
                    order += "${record.status}:$phase"
                    if (record.status == status && phase == "BEFORE_NAMESPACE_SYNC") error("synthetic persistence barrier failure")
                }
                assertFails { s.write(revision, listOf(MdbxWriteCommand.CreateProject(project, "fixture"))) }
                s.close()
                assertTrue(order.indexOf("$status:FILE_SYNCED") < order.indexOf("$status:BEFORE_NAMESPACE_SYNC"))
                assertFalse("$status:PUBLISHED" in order)
                journal.publicationBoundaryObserver = null
                val reopened = s.open("synthetic-publication-master")
                val committed = status == NativeMdbxOperationStatus.COMMITTED
                assertEquals(if (committed) 1 else 0, s.collections(expected = reopened).items.size)
                val records = s.pendingOperations()
                if (committed) assertEquals(NativeMdbxOperationStatus.COMMITTED, records.single().status)
                else assertTrue(records.none { it.status == NativeMdbxOperationStatus.COMMITTED })
                val before = s.history(reopened).items.map { it.id }
                s.pendingOperations()
                assertEquals(before, s.history(reopened).items.map { it.id })
            } finally { s.close() }
        }
    }

    @Test fun ackTombstoneCanResumeWithoutRemovingRecoveryMaterials() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-acked-tombstone-")
        val journal = NativeMdbxJournal(root, JournalFixtureCipher)
        val initial = fixtureRecord()
        journal.exclusive {
            prepare(initial)
            val rejected = initial.copy(status = NativeMdbxOperationStatus.NOT_APPLIED)
            transition(initial, rejected)
            transition(rejected, rejected.copy(status = NativeMdbxOperationStatus.ACKED))
        }
        val original = root.resolve("${initial.id}.record")
        val tombstone = root.resolve("${initial.id}.acked")
        NativeJournalDurability.move(original, tombstone)
        val backup = root.resolve("independent-recovery.mdbx")
        Files.write(backup, byteArrayOf(1,2,3))
        journal.exclusive {
            assertEquals(NativeMdbxOperationStatus.ACKED, records().single().status)
            cleanupAcknowledged(initial.id)
            assertTrue(records().isEmpty())
        }
        assertContentEquals(byteArrayOf(1,2,3), Files.readAllBytes(backup))
    }
}
