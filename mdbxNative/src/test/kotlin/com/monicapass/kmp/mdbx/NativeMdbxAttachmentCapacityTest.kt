package com.monicapass.kmp.mdbx

import kotlinx.coroutines.runBlocking
import uniffi.mdbx_ffi.*
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import kotlin.test.*

class NativeMdbxAttachmentCapacityTest {
    private fun id()=UUID.randomUUID().toString()
    @Test fun nativeTransactionAcceptsExactly64MiBRejectsExtraByteAndColdAuthenticates() = runBlocking {
        MdbxNativeRuntime.ensureLoaded()
        val root=Files.createTempDirectory("mdbx-capacity64-")
        val path=root.resolve("vault.mdbx")
        val receiver=root.resolve("receiver.mdbx")
        val password="synthetic-native-capacity-master"
        val bytes=ByteArray(NativeMdbxAttachmentLimits.MAX_BYTES.toInt()) { (it % 239).toByte() }
        val hash=MessageDigest.getInstance("SHA-256").digest(bytes)
        lateinit var project:String;lateinit var entry:String;val asset=id()
        try {
            createVaultWithTigaMode(path.toString(),password,"capacity-test",MdbxTigaMode.SKY).use { vault ->
                vault.createPcRecoveryBackup(receiver.toString())
                project=vault.createProject("Capacity").projectId
                entry=vault.createEntry(project,"api-token","Before","{}").entryId
                val command=MdbxWriteCommand.UpdateEntry(entry,project,"api-token","Exactly64MiB","{}")
                val upload=MdbxAttachmentBatchCommand.Create(asset,project,entry,"large.bin","application/octet-stream",bytes)
                val before=vault.listBranches()
                val operation=id()
                val saved=vault.executePcGuardedCompositeWrite(vault.info().vaultId,before,operation,listOf(command),listOf(upload))
                val observed=vault.listBranches()
                val replay=vault.executePcGuardedCompositeWrite(vault.info().vaultId,before,operation,listOf(command),listOf(upload))
                assertTrue(replay.alreadyCommitted)
                assertEquals(saved.commitId,replay.commitId)
                assertEquals(observed,vault.listBranches())
                assertFails { vault.executePcGuardedCompositeWrite(vault.info().vaultId,before,id(),listOf(command),listOf(upload.copy(attachmentId=id()))) }
                val extra=id()
                assertFails { vault.executePcGuardedCompositeWrite(vault.info().vaultId,observed,id(),
                    listOf(command.copy(title="Rejected")),listOf(upload.copy(attachmentId=id()),
                        MdbxAttachmentBatchCommand.Create(extra,project,entry,"extra.bin",null,byteArrayOf(1)))) }
                assertEquals("Exactly64MiB",vault.getObjectSummary(entry)?.title)
                assertEquals(observed.map { it.headCommitId },vault.listBranches().map { it.headCommitId })
                assertEquals(listOf(asset),vault.listAttachments(project,entry).map { it.attachmentId })
                val bundle=root.resolve("metadata.mdbx-sync")
                vault.exportManualSyncBundle(bundle.toString())
                assertTrue(Files.size(bundle)<16L*1024*1024,"Metadata sync must stay below the existing delta bound")
                var transferred=0L
                openVault(receiver.toString(),password,"capacity-receiver").use { target ->
                    var cursor:String?=null
                    var references=0
                    do {
                        val page=vault.listExternalBlobReferences(cursor,31u)
                        for(reference in page.items) {
                            val size=requireNotNull(reference.totalSize)
                            var offset=0uL
                            do {
                                val chunk=vault.readExternalBlobChunk(reference.blobId,size,offset,64u*1024u)
                                assertTrue(chunk.ciphertext.isNotEmpty() && chunk.ciphertext.size<=64*1024)
                                target.writeExternalBlobChunk(reference.blobId,size,offset,chunk.ciphertext,chunk.isLast)
                                offset+=chunk.ciphertext.size.toULong()
                                transferred+=chunk.ciphertext.size
                            } while(!chunk.isLast)
                            assertEquals(size,offset)
                            references++
                        }
                        cursor=page.nextCursor
                    } while(cursor!=null)
                    assertTrue(references>=256)
                    assertTrue(transferred>bytes.size)
                    val applied=target.applyManualSyncBundle(bundle.toString())
                    assertEquals(0u,applied.missingParentCount)
                    assertEquals(0u,target.applyManualSyncBundle(bundle.toString()).appliedCommits)
                }
                openVault(receiver.toString(),password,"capacity-receiver-cold").use { target ->
                    val decoded=target.readAttachmentContent(asset,bytes.size.toULong())
                    try { assertContentEquals(hash,MessageDigest.getInstance("SHA-256").digest(decoded)) }
                    finally { decoded.fill(0) }
                }
                println("MDBX_EXTERNAL_SYNC plaintextBytes=${bytes.size} metadataBytes=${Files.size(bundle)} ciphertextBytes=$transferred")
            }
            val cold=journaledSession(path,"capacity-cold")
            try {
                val revision=cold.open(password)
                val detail=cold.reveal(entry,revision)
                val descriptor=detail.attachments.single()
                assertEquals(NativeMdbxAttachmentLimits.MAX_BYTES.toULong(),descriptor.size)
                val decoded=cold.attachment(revision,descriptor)
                try { assertEquals(bytes.size,decoded.size);assertContentEquals(hash,MessageDigest.getInstance("SHA-256").digest(decoded)) }
                finally { decoded.fill(0) }
                assertFails { cold.write(revision,listOf(MdbxWriteCommand.UpdateEntry(entry,project,"api-token","Rejected by Kotlin","{}")),
                    listOf(MdbxAttachmentBatchCommand.Create(id(),project,entry,"second.bin",null,bytes),
                        MdbxAttachmentBatchCommand.Create(id(),project,entry,"extra.bin",null,byteArrayOf(1)))) }
                assertEquals(detail.item,cold.reveal(entry,revision).item)
                assertEquals(detail.attachments,cold.reveal(entry,revision).attachments)
            } finally { cold.close() }
        } finally {
            bytes.fill(0);hash.fill(0)
            Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }
}
