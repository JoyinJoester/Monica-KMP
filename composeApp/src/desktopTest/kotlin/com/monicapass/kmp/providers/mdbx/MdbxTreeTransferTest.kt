package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import java.util.UUID
import javax.swing.JPanel
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class MdbxTreeTransferTest {
    private fun id() = UUID.randomUUID().toString()
    @Test fun reviewRejectsDescendantsAndTrashRestoreKeepsFolderIdentity() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-folder-review-")
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val state = MdbxWorkspaceState(local, scope, gateway)
        suspend fun settle() = withTimeout(20_000) { while (state.busy) delay(5) }
        try {
            local.create("local-master")
            state.connect(SavedMdbxConnection(root.resolve("folders.mdbx").toString(), "Folders"), "native-master", null, true, false) {}; settle()
            state.saveFolder("Parent") {}; settle()
            state.saveFolder("Other") {}; settle()
            val a = state.folders.single { it.title == "Parent" }; val b = state.folders.single { it.title == "Other" }
            state.select(a); settle(); state.saveFolder("Child") {}; settle(); state.root()
            val child = state.folders.single { it.title == "Child" }
            state.reviewFolder(a, MdbxFolderAction.MOVE); settle()
            val move = assertNotNull(state.folderReview); assertEquals(listOf(b), move.options)
            state.confirmFolder(move, a.title, child.id); settle(); assertNull(state.folders.single { it.id == a.id }.parentId)
            state.confirmFolder(move, a.title, b.id); settle()
            assertEquals(b.id, state.folders.single { it.id == a.id }.parentId)
            state.reviewFolder(child, MdbxFolderAction.TRASH); settle()
            state.confirmFolder(assertNotNull(state.folderReview), child.title, null); settle()
            assertFalse(state.folders.any { it.id == child.id })
            state.toggleTrash(); settle(); val deleted = state.folders.single { it.id == child.id }; assertTrue(deleted.deleted)
            state.reviewFolder(deleted, MdbxFolderAction.RESTORE); settle()
            state.confirmFolder(assertNotNull(state.folderReview), child.title, b.id); settle()
            assertFalse(state.folders.any { it.id == child.id }); state.toggleTrash(); settle()
            assertEquals(child.copy(parentId = b.id), state.folders.single { it.id == child.id })
        } finally { state.lock(); local.close(); scope.cancel() }
    }

    @Test fun twoRealVaultsVerifyAllDescendantsAndRejectChangedTargetBeforeRetirement() = runBlocking<Unit> {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val root = Files.createTempDirectory("mdbx-trees-")
        val source = gateway.session(root.resolve("source.mdbx").toString())
        val target = gateway.session(root.resolve("target.mdbx").toString())
        try {
            var from = source.open("master", null, true, false); var to = target.open("target-master", null, true, false)
            suspend fun write(s: MdbxWorkspaceSession, revision: MdbxRevision, change: MdbxChange): MdbxRevision {
                val result = s.write(revision, change); result.operation?.let { s.acknowledgeOperation(it) }; return result.revision
            }
            from = write(source, from, MdbxChange.Folder(title = "parent"))
            val parent = source.folders(expected = from).items.single()
            from = write(source, from, MdbxChange.Folder(title = "outside"))
            val outside = source.folders(expected = from).items.single { it.title == "outside" }
            from = write(source, from, MdbxChange.Entry(folder = outside.id, type = "login", title = "Unrelated",
                payload = """{"kind":"password","username":"other","password_plain":"outside-only"}"""))
            from = write(source, from, MdbxChange.Folder(title = "child", parent = parent.id))
            val child = source.folders(expected = from).items.single { it.parentId == parent.id }
            val linked = id()
            val raw = """{"kind":"password","username":"alice","password_plain":"synthetic","extension":9007199254740993,"bound_note_entry_id":"$linked"}"""
            from = write(source,from,MdbxChange.Entry(folder=parent.id,type="note",title="Bound note",payload="""{"kind":"note","item_data":"note body"}""",createId=linked))
            val asset = MdbxUpload("sample.bin", "application/octet-stream", byteArrayOf(0, 1, 2, 3))
            from = try { write(source, from, MdbxChange.Entry(folder = child.id, type = "login", title = "record", payload = raw, uploads = listOf(asset))) } finally { asset.clear() }
            val info = source.treeInfo(from, parent.id, true)
            assertEquals(2, info.folders); assertEquals(2, info.items); assertEquals(4, info.bytes)
            val plan = MdbxTreeIntent("source", source.sourceIdentity()!!, from.frontierProof!!, "target", target.sourceIdentity()!!,
                to.frontierProof!!, parent.id, parent.title, true, info, id(), id())
            val install = target.installTree(to, source, from, plan); to = install.revision
            assertTrue(target.treeReceipt(to, plan.installId)); assertEquals(info, target.treeInfo(to, parent.id, false))
            val detail = target.reveal(target.items(child.id, to).items.single().id, to)
            val originalPayload = source.reveal(detail.item.id, from).payload
            assertEquals(originalPayload, detail.payload); assertContentEquals(byteArrayOf(0,1,2,3), target.attachment(to, detail.attachments.single()))
            target.acknowledgeOperation(install.operation!!)
            val modified = write(target, to, MdbxChange.Entry(detail.item.id, child.id, "login", "changed", detail.payload))
            assertFails { source.retireTree(from, target, modified, plan) }
            assertEquals(info, source.treeInfo(from, parent.id, true)); assertFalse(source.treeReceipt(from, plan.retireId))
            val repaired = write(target, modified, MdbxChange.Entry(detail.item.id, child.id, "login", "record", detail.payload))
            val retired = source.retireTree(from, target, repaired, plan)
            assertTrue(source.treeReceipt(retired.revision, plan.retireId)); assertEquals(listOf(outside), source.folders(expected = retired.revision).items)
            val commit = source.history(retired.revision).items.single { it.id == retired.operation!!.commitId }
            val assetId = detail.attachments.single().id
            assertTrue(commit.changes.any { it.id == assetId && it.action == "delete" })
            assertTrue(commit.changes.map { it.id }.containsAll(listOf(parent.id, child.id, detail.item.id, linked)))
            assertContentEquals(byteArrayOf(0,1,2,3), target.attachment(repaired, detail.attachments.single()))
            assertEquals("Unrelated", source.items(outside.id,retired.revision).items.single().title)
            assertEquals("Bound note", target.reveal(linked,repaired).item.title)
            assertEquals(info, target.treeInfo(repaired, parent.id, false))
        } finally { source.lock(); target.lock() }
    }

    @Test fun coldResumeAfterSourceTombstonesFinishesWithoutReplayingEitherNativeWrite() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-tree-resume-"); val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val sourceConn = SavedMdbxConnection(root.resolve("source.mdbx").toString(), "Source")
        val targetConn = SavedMdbxConnection(root.resolve("target.mdbx").toString(), "Target")
        val source = gateway.session(sourceConn.location); val target = gateway.session(targetConn.location)
        val storage = MemoryVaultStorage()
        var vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.create("local-master")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); var state: MdbxWorkspaceState? = null
        try {
            var from = source.open("master", null, true, false); var to = target.open("master", null, true, false)
            val folderResult = source.write(from, MdbxChange.Folder(title = "Tree")); from = folderResult.revision
            source.acknowledgeOperation(folderResult.operation!!)
            val dir = source.folders(expected = from).items.single()
            val src = sourceConn.copy(sourceIdentity = source.sourceIdentity()); val dst = targetConn.copy(sourceIdentity = target.sourceIdentity())
            val connections = vault.getProviderConnections(); vault.saveProviderConnections(connections.copy(localMdbx = listOf(src, dst)), vault.sessionGeneration, connections)
            val plan = MdbxTreeIntent(src.location, src.sourceIdentity!!, from.frontierProof!!, dst.location, dst.sourceIdentity!!,
                to.frontierProof!!, dir.id, dir.title, true, source.treeInfo(from, dir.id, true), id(), id())
            vault.updateMdbxTree(null, plan, vault.sessionGeneration)
            to = target.installTree(to, source, from, plan).revision
            from = source.retireTree(from, target, to, plan).revision
            val sourceCount = source.history(from).items.size; val targetCount = target.history(to).items.size
            source.lock(); target.lock(); vault.close()
            vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.unlock("local-master")
            val current = MdbxWorkspaceState(vault, scope, gateway); state = current
            suspend fun settle() = withTimeout(20_000) { while (current.busy) delay(5) }
            current.connect(src, "master", null, false, false) {}; settle()
            assertEquals(plan, current.treeIntent); current.prepareTree(dst, "master", null, true); settle()
            current.confirmTree(assertNotNull(current.treeReview)); settle(); assertNull(current.problem)
            assertNull(current.treeIntent); assertNull(vault.pendingMdbxTree()); current.lock()
            val srcRev = source.open("master", null, false, false); val dstRev = target.open("master", null, false, false)
            assertEquals(sourceCount, source.history(srcRev).items.size); assertEquals(targetCount, target.history(dstRev).items.size)
            assertTrue(source.treeReceipt(srcRev, plan.retireId)); assertTrue(target.treeReceipt(dstRev, plan.installId))
        } finally { state?.lock(); source.lock(); target.lock(); vault.close(); scope.cancel() }
    }
}
