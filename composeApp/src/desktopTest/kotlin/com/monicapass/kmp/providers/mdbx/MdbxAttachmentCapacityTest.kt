package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.mdbx.NativeMdbxAttachmentLimits
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import javax.swing.JPanel
import kotlin.test.*

class MdbxAttachmentCapacityTest {
    @Test fun all128NativeAssetsSaveReject129MoveAtomicallyAndColdReopen() = runBlocking {
        assertEquals(NativeMdbxAttachmentLimits.MAX_COUNT, MdbxAttachmentLimits.MAX_COUNT)
        assertEquals(NativeMdbxAttachmentLimits.MAX_BYTES, MdbxAttachmentLimits.MAX_BYTES)
        val path=Files.createTempDirectory("mdbx-capacity-").resolve("vault.mdbx").toString()
        val gateway=com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val session=gateway.session(path)
        val uploads=List(128) { MdbxUpload("file-$it.bin", "application/octet-stream", byteArrayOf(it.toByte())) }
        val payload=MdbxApiTokenPayload.update(MdbxApiTokenPayload.empty().toString(),"token","synthetic-capacity-token-123456")
        try {
            var revision=session.open("native-master",null,true,false)
            revision=session.write(revision,MdbxChange.Folder(title="Source")).revision
            revision=session.write(revision,MdbxChange.Folder(title="Target")).revision
            val folders=session.folders(expected=revision).items
            val source=folders.single { it.title=="Source" }.id;val target=folders.single { it.title=="Target" }.id
            val saved=session.write(revision,MdbxChange.Entry(folder=source,type="api-token",title="capacity",payload=payload,
                uploads=uploads,tokenMetadata=MdbxTokenMetadata(MdbxApiTokenMetadata.empty(),true)))
            revision=saved.revision
            val summary=session.apiTokens(source,revision).items.single()
            val detail=session.reveal(summary.id,revision)
            assertEquals(128,detail.attachments.size)
            val extra=MdbxUpload("overflow.bin",null,byteArrayOf(1))
            try {
                assertFails { session.write(revision,MdbxChange.Entry(summary.id,source,"api-token","must-not-change",detail.payload,
                    uploads=listOf(extra),tokenMetadata=detail.tokenMetadata)) }
            } finally { extra.clear() }
            assertEquals(detail.item,session.reveal(summary.id,revision).item)
            assertEquals(detail.attachments,session.reveal(summary.id,revision).attachments)
            val moved=session.moveApiTokens(revision,listOf(summary),target)
            assertTrue(session.apiTokens(source,moved.revision).items.isEmpty())
            val final=session.reveal(summary.id,moved.revision)
            assertEquals(target,final.item.folderId);assertEquals(128,final.attachments.size)
            assertTrue(final.tokenMetadata!!.favorite)
            assertTrue(final.attachments.none { file -> detail.attachments.any { it.id==file.id } })
            val recovery=gateway.session(moved.recoveryPath)
            try {
                val recovered=recovery.open("native-master",null,false,false)
                val original=recovery.reveal(summary.id,recovered)
                assertEquals(source,original.item.folderId);assertEquals(detail.attachments,original.attachments)
            } finally { recovery.lock() }
            session.lock()
            val cold=gateway.session(path)
            try {
                val opened=cold.open("native-master",null,false,false)
                val reopened=cold.reveal(summary.id,opened)
                assertEquals(final.attachments,reopened.attachments)
                reopened.attachments.forEach { file ->
                    val index=file.name.removePrefix("file-").removeSuffix(".bin").toInt()
                    val bytes=cold.attachment(opened,file)
                    try { assertContentEquals(byteArrayOf(index.toByte()),bytes) } finally { bytes.fill(0) }
                }
            } finally { cold.lock() }
        } finally { uploads.forEach(MdbxUpload::clear);session.lock() }
    }
}
