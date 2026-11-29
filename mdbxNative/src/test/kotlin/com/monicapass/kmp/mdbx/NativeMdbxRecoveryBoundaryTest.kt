package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import uniffi.mdbx_ffi.*
import kotlin.test.*

class NativeMdbxRecoveryBoundaryTest {
    private val password = "synthetic-recovery-boundary"
    private fun id() = UUID.randomUUID().toString()
    private fun session(path: Path, root: Path = path.parent, cipher: NativeMdbxJournalCipher = JournalFixtureCipher) =
        NativeMdbxSession(path, "synthetic-installation", journalFactory = { NativeMdbxJournal(root.resolve("journals").resolve(it), cipher) })

    @Test fun unknownRequiresReviewAndOneExplicitNewActionWithoutReplaying() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-unknown-boundary-"); val path = root.resolve("vault.mdbx")
        val project = id(); val entry = id(); val s = session(path)
        try {
            val initial = s.write(s.create(password), listOf(MdbxWriteCommand.CreateProject(project, "fixture"),
                MdbxWriteCommand.CreateEntry(entry, project, "login", "before", "{}")))
            s.acknowledgeOperation(initial.operationId!!, initial.proof!!, initial.commitId)
            s.operationBoundaryObserver = { phase, _ -> if (phase == "EXECUTING") error("synthetic pre-dispatch interruption") }
            assertFails { s.write(initial.revision, listOf(MdbxWriteCommand.CreateEntry(id(), project, "login", "uncertain", "{}"))) }
            s.close(); s.operationBoundaryObserver = null
            val reopened = s.open(password); val unknown = s.pendingOperations().single()
            assertEquals(NativeMdbxOperationStatus.UNKNOWN, unknown.status)
            assertEquals(1, s.objects(project, reopened).items.size)
            val proof = mapOf(unknown.id to unknown.proof)
            assertFails { s.authorizeNewAction(reopened, proof) }
            val fresh = s.reviewUnknownOperation(unknown.id, unknown.proof)
            assertFails { s.write(fresh, listOf(MdbxWriteCommand.CreateEntry(id(), project, "login", "blocked", "{}"))) }
            val edited = s.write(fresh, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "reviewed edit", "{}")))
            s.acknowledgeOperation(edited.operationId!!, edited.proof!!, edited.commitId)
            fun upload() = listOf(MdbxAttachmentBatchCommand.Create(id(), project, entry, "synthetic.txt", "text/plain", byteArrayOf(4,5,6)))
            fun update() = listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "reviewed edit", "{}"))
            fun backups() = Files.list(root.resolve(".monica-mdbx-recovery")).use { it.filter { p -> p.toString().endsWith(".mdbx") }.count() }
            val backupCount = backups(); val history = s.history(edited.revision).items.map { it.id }
            assertFails { s.write(edited.revision, update(), upload()) }
            assertEquals(backupCount, backups()); assertEquals(history, s.history(edited.revision).items.map { it.id })
            assertTrue(s.reveal(entry, edited.revision).attachments.isEmpty())
            s.authorizeNewAction(edited.revision, proof)
            val attached = s.write(edited.revision, update(), upload())
            s.acknowledgeOperation(attached.operationId!!, attached.proof!!, attached.commitId)
            assertEquals(1, s.reveal(entry, attached.revision).attachments.size)
            assertFails { s.write(attached.revision, update(), upload()) }
            s.authorizeNewAction(attached.revision, proof)
            val created = s.write(attached.revision, listOf(MdbxWriteCommand.CreateEntry(id(), project, "login", "explicit new action", "{}")))
            s.acknowledgeOperation(created.operationId!!, created.proof!!, created.commitId)
            assertFails { s.write(created.revision, listOf(MdbxWriteCommand.CreateEntry(id(), project, "login", "second blocked", "{}"))) }
            assertEquals(2, s.objects(project, created.revision).items.size)
            val preserved = s.pendingOperations().single()
            assertEquals(unknown.id, preserved.id); assertTrue(preserved.reviewed)
            assertEquals(NativeMdbxOperationStatus.UNKNOWN, preserved.status)
            s.authorizeNewAction(created.revision, proof)
            s.close(); val cold = s.open(password)
            assertFails { s.write(cold, listOf(MdbxWriteCommand.CreateEntry(id(), project, "login", "permit cannot survive reopen", "{}"))) }
            assertFails { s.write(cold, update(), upload()) }
            assertEquals(1, s.reveal(entry, cold).attachments.size)
        } finally { s.close() }
    }

    @Test fun sourceAliasCannotBypassLiveExecutorAndRevokedResultRecovers() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-source-alias-"); val path = root.resolve("vault.mdbx")
        val project = id(); val entry = id(); val s = session(path)
        val reached = CountDownLatch(1); val release = CountDownLatch(1)
        var peer: NativeMdbxSession? = null
        try {
            val initial = s.write(s.create(password), listOf(MdbxWriteCommand.CreateProject(project, "fixture")))
            s.acknowledgeOperation(initial.operationId!!, initial.proof!!, initial.commitId)
            Files.createDirectory(root.resolve("subdir"))
            val alias = root.resolve("subdir/../vault.mdbx")
            peer = session(alias, root)
            peer.open(password)
            assertEquals(s.currentSourceIdentity(), peer.currentSourceIdentity())
            s.operationBoundaryObserver = { phase, _ -> if (phase == "NATIVE_COMMITTED") {
                reached.countDown(); check(release.await(20, TimeUnit.SECONDS))
            } }
            val writing = async(Dispatchers.IO) { runCatching { s.write(initial.revision,
                listOf(MdbxWriteCommand.CreateEntry(entry, project, "login", "committed-before-lock", "{}"))) } }
            check(reached.await(20, TimeUnit.SECONDS))
            assertFails { peer.pendingOperations() }
            s.lock(); release.countDown()
            assertTrue(writing.await().isFailure)
            val pending = peer.pendingOperations().single()
            assertEquals(NativeMdbxOperationStatus.COMMITTED, pending.status)
            val fresh = peer.collections().revision
            assertEquals(entry, peer.objects(project, fresh).items.single().id)
            peer.acknowledgeOperation(pending.id, pending.proof, pending.commitId)
            assertTrue(peer.pendingOperations().isEmpty())
        } finally { release.countDown(); s.close(); peer?.close() }
    }

    @Test fun rejectedWriteHasTerminalRecordAndCorrectionWorks() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-rejected-write-"); val s = session(root.resolve("vault.mdbx")); val project = id()
        try {
            val initial = s.write(s.create(password), listOf(MdbxWriteCommand.CreateProject(project, "fixture")))
            s.acknowledgeOperation(initial.operationId!!, initial.proof!!, initial.commitId)
            assertFails { s.write(initial.revision, listOf(MdbxWriteCommand.CreateProject(project, "duplicate"))) }
            val rejected = s.pendingOperations().single()
            assertEquals(NativeMdbxOperationStatus.NOT_APPLIED, rejected.status)
            assertNull(rejected.commitId)
            assertFails { s.acknowledgeOperation(rejected.id, "0".repeat(64), null) }
            s.acknowledgeOperation(rejected.id, rejected.proof, null)
            val correction = s.write(s.collections().revision, listOf(MdbxWriteCommand.CreateProject(id(), "corrected")))
            assertEquals(2, s.collections(expected = correction.revision).items.size)
        } finally { s.close() }
    }

    @Test fun sqliteHardlinkAliasIsRejectedBeforeOpeningSeparateWal() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-hardlink-db-"); val path = root.resolve("vault.mdbx")
        val s = session(path)
        try { s.write(s.create(password), listOf(MdbxWriteCommand.CreateProject(id(), "fixture"))) }
        finally { s.close() }
        val alias = root.resolve("alias.mdbx"); Files.createLink(alias, path)
        val before = Files.readAllBytes(path)
        for (candidate in listOf(path, alias)) {
            val rejected = session(candidate)
            try { assertEquals(NativeMdbxFailure.INVALID_PATH, assertFailsWith<NativeMdbxException> { rejected.open(password) }.reason) }
            finally { rejected.close() }
        }
        assertFalse(Files.exists(root.resolve("alias.mdbx-wal")))
        assertContentEquals(before, Files.readAllBytes(path))
    }

    @Test fun unreadableProfileJournalRetainsSourceAndBlocksOnlyThatSource() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-profile-journal-"); val path = root.resolve("vault.mdbx"); val s = session(path)
        try {
            s.write(s.create(password), listOf(MdbxWriteCommand.CreateProject(id(), "fixture")))
        } finally { s.close() }
        val records = Files.walk(root.resolve("journals")).use { it.filter { p -> p.toString().endsWith(".record") }.toList() }
        val before = records.associateWith(Files::readAllBytes)
        val unavailable = object : NativeMdbxJournalCipher {
            override suspend fun seal(scope: String, plaintext: ByteArray): ByteArray = error("different profile")
            override suspend fun open(scope: String, ciphertext: ByteArray): ByteArray = error("different profile")
        }
        val otherProfile = session(path, root, unavailable)
        try {
            val revision = otherProfile.open(password)
            assertEquals(1, otherProfile.collections(expected = revision).items.size)
            assertFails { otherProfile.pendingOperations() }
            assertFails { otherProfile.write(revision, listOf(MdbxWriteCommand.CreateProject(id(), "must not overwrite"))) }
            before.forEach { (p, bytes) -> assertContentEquals(bytes, Files.readAllBytes(p)) }
        } finally { otherProfile.close() }
        val independent = session(root.resolve("other.mdbx"))
        try { independent.write(independent.create(password), listOf(MdbxWriteCommand.CreateProject(id(), "independent"))) }
        finally { independent.close() }
    }
}
