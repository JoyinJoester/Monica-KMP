package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.password.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.nio.file.Files
import java.util.UUID
import javax.swing.JPanel
import kotlin.test.*

class MdbxTokenContentNativeTest {
    private val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
    private val payload = """{"schema":"monica.gateway.credential.v1","provider":"gitlab","api_base":"https://gitlab.com/api/v4/","token":"synthetic-content-token-123456","vendor":{"integer":9007199254740993}}"""
    private fun metadata(bytes: ByteArray): String {
        val snapshot = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.NOTE, "Independent note", buildJsonObject {
            put("content", "# note\n![asset](monica-image://wallet-native-fixture)"); put("isMarkdown", true); put("vendor", buildJsonObject { put("number", 9007199254740993L) })
        }).withAssets(listOf(EmbeddedWalletContent.Asset("wallet-native-fixture", "asset.bin", "application/octet-stream",
            EmbeddedWalletContent.AssetRole.ATTACHMENT, bytes.size.toLong(), MdbxTokenContent.digest(bytes))))
        val block = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_KEY).edited("Independent API Key", mapOf("key" to "synthetic-block-key", "notes" to "retain"))
        return MdbxTokenContent.withFields(MdbxApiTokenMetadata.empty(), PasswordContentBlocks.put(EmbeddedWalletContent.put(emptyList(), snapshot), block))
    }
    @Test fun nativeSaveColdOpenRecoveryAndSameFileMoveKeepIndependentContentAndAuthenticatedBytes() = runBlocking {
        val path = Files.createTempDirectory("mdbx-token-content-").resolve("vault.mdbx").toString()
        val bytes = byteArrayOf(0,-1,3,17,92); val metadata = metadata(bytes)
        val session = gateway.session(path)
        try {
            var revision = session.open("native-master", null, true, false)
            revision = session.write(revision, MdbxChange.Folder(title="Source")).revision
            revision = session.write(revision, MdbxChange.Folder(title="Target")).revision
            val folders = session.folders(expected=revision).items
            val folder = folders.single { it.title == "Source" }.id; val target = folders.single { it.title == "Target" }.id
            val saved = session.write(revision, MdbxChange.Entry(folder=folder,type="api-token",title="gitlab-work",payload=payload,
                uploads=listOf(MdbxUpload("wallet-native-fixture","application/octet-stream",bytes)), tokenMetadata=MdbxTokenMetadata(metadata,true)))
            revision = saved.revision
            val id = session.items(folder,revision).items.single().id
            val detail = session.reveal(id,revision)
            assertEquals(Json.parseToJsonElement(metadata),Json.parseToJsonElement(detail.tokenMetadata!!.payload))
            assertContentEquals(bytes,session.attachment(revision,detail.attachments.single()))
            val recovery = gateway.session(saved.recoveryPath)
            try { val recovered = recovery.open("native-master",null,false,false); assertTrue(recovery.items(folder,recovered).items.isEmpty()) }
            finally { recovery.lock() }
            val moving = session.apiTokens(folder,revision).items.single()
            val moved = session.moveApiTokens(revision,listOf(moving),target)
            val final = session.reveal(id,moved.revision)
            assertEquals(target,final.item.folderId); assertEquals(detail.payload,final.payload)
            assertEquals(detail.tokenMetadata!!.payload,final.tokenMetadata!!.payload)
            assertTrue(final.tokenMetadata!!.favorite)
            assertContentEquals(bytes,session.attachment(moved.revision,final.attachments.single()))
            session.lock()
            val cold = gateway.session(path)
            try {
                val opened = cold.open("native-master",null,false,false); val reopened=cold.reveal(id,opened)
                assertEquals(final.item,reopened.item); assertEquals(final.tokenMetadata!!.payload,reopened.tokenMetadata!!.payload)
                val fields=MdbxTokenContent.fields(reopened.tokenMetadata!!.payload)
                assertEquals("synthetic-block-key",PasswordContentBlocks.read(fields).single().block!!.value("key"))
                val wallet=(EmbeddedWalletContent.read(fields.single { EmbeddedWalletContent.isMetadata(it.title) }.value) as EmbeddedWalletContent.ReadResult.Available).snapshot
                assertEquals(9007199254740993L,wallet.itemData["vendor"]!!.jsonObject["number"]!!.jsonPrimitive.long)
                assertContentEquals(bytes,cold.attachment(opened,reopened.attachments.single()))
            } finally { cold.lock() }
        } finally { session.lock() }
    }
    @Test fun incompleteAmbiguousAndWrongDigestAssetsRefuseTheWholeNativeWrite() = runBlocking {
        val path=Files.createTempDirectory("mdbx-content-refusal-").resolve("vault.mdbx").toString()
        val session=gateway.session(path)
        try {
            var revision=session.open("native-master",null,true,false)
            revision=session.write(revision,MdbxChange.Folder(title="API")).revision
            val folder=session.folders(expected=revision).items.single().id
            val bytes=byteArrayOf(9,8,7);val metadata=metadata(bytes)
            fun change(uploads:List<MdbxUpload>)=MdbxChange.Entry(folder=folder,type="api-token",title="gitlab-work",payload=payload,uploads=uploads,
                tokenMetadata=MdbxTokenMetadata(metadata,false))
            assertFails { session.write(revision,change(emptyList())) }
            assertTrue(session.items(folder,revision).items.isEmpty())
            assertFails { session.write(revision,change(listOf(MdbxUpload("wallet-native-fixture",null,byteArrayOf(1,2,3))))) }
            assertTrue(session.items(folder,revision).items.isEmpty())
            assertFails { session.write(revision,change(listOf(MdbxUpload("wallet-native-fixture",null,bytes),MdbxUpload("wallet-native-fixture",null,bytes)))) }
            assertTrue(session.items(folder,revision).items.isEmpty())
        } finally { session.lock() }
    }
}
