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
        val path=Files.createTempDirectory("mdbx-capacity64-").resolve("vault.mdbx")
        val password="synthetic-native-capacity-master"
        val bytes=ByteArray(NativeMdbxAttachmentLimits.MAX_BYTES.toInt()) { (it % 239).toByte() }
        val hash=MessageDigest.getInstance("SHA-256").digest(bytes)
        lateinit var project:String;lateinit var entry:String;val asset=id()
        try {
            createVault(path.toString(),password,"capacity-test").use { vault ->
                project=vault.createProject("Capacity").projectId
                entry=vault.createEntry(project,"api-token","Before","{}").entryId
                val command=MdbxWriteCommand.UpdateEntry(entry,project,"api-token","Exactly64MiB","{}")
                val upload=MdbxAttachmentBatchCommand.Create(asset,project,entry,"large.bin","application/octet-stream",bytes)
                vault.executePcGuardedCompositeWrite(vault.info().vaultId,vault.listBranches(),id(),listOf(command),listOf(upload))
                val observed=vault.listBranches()
                val extra=id()
                assertFails { vault.executePcGuardedCompositeWrite(vault.info().vaultId,observed,id(),
                    listOf(command.copy(title="Rejected")),listOf(upload.copy(attachmentId=id()),
                        MdbxAttachmentBatchCommand.Create(extra,project,entry,"extra.bin",null,byteArrayOf(1)))) }
                assertEquals("Exactly64MiB",vault.getObjectSummary(entry)?.title)
                assertEquals(observed.map { it.headCommitId },vault.listBranches().map { it.headCommitId })
                assertEquals(listOf(asset),vault.listAttachments(project,entry).map { it.attachmentId })
            }
            val cold=NativeMdbxSession(path,"capacity-cold")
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
        } finally { bytes.fill(0);hash.fill(0) }
    }
}
