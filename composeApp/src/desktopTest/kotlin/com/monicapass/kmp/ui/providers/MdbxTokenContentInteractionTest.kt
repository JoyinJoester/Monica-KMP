package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import javax.swing.JPanel
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxTokenContentInteractionTest {
    private val master="Content-synthetic-local-master"
    private val bytes=byteArrayOf(0,-1,3,17,92)
    private fun seed(vault:SecureVaultService)=runBlocking {
        vault.create(master)
        val blob=vault.putAttachmentContent("source-file",bytes,"source-note")
        vault.saveSecureItem(VaultSecureItem("source-note",VaultSecureItemType.NOTE,"Original independent note",
            note=VaultNoteData("# Original\nKeep complete source",listOf("tag"),true),
            attachments=listOf(VaultAttachment("source-file",VaultAttachment.SOURCE_LOCAL,"private.bin","application/octet-stream",
                blob.plaintextSize,blob.sha256Hex,wrappedCek=blob.wrappedCek,localPath=blob.encryptedPath,
                createdAtEpochMillis=1,updatedAtEpochMillis=1))),2)
        vault.getSecureItems().single().also { vault.lock() }
    }
    @Test fun actualBlockAndLocalNoteCopySaveColdOpenEditAndKeepSourceBytes() {
        val root=Files.createTempDirectory("mdbx-content-ui-").toFile()
        val vaultFile=File(root,"local.mkv");val assets=File(root,"assets")
        fun service()=SecureVaultService(JvmFileVaultStorage(vaultFile),JvmVaultCrypto(defaultKdfIterations=10_000),JvmFileAttachmentBlobStorage(assets))
        val vault=service();val source=seed(vault)
        val gateway=com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val connection=SavedMdbxConnection(File(root,"native.mdbx").absolutePath,"Development")
        var state:MdbxWorkspaceState?=null;var app:VaultAppState?=null
        try { runDesktopComposeUiTest(width=1040,height=1000) {
            setContent {
                val scope=rememberCoroutineScope();val host=remember { VaultAppState(vault,scope,System::currentTimeMillis) }
                val native=remember { MdbxWorkspaceState(vault,scope,gateway) };SideEffect { app=host;state=native }
                LaunchedEffect(Unit) { host.initialize() }
                LaunchedEffect(host.isInitialized) { if(host.isInitialized) host.unlock(master) }
                LaunchedEffect(host.isUnlocked) { if(host.isUnlocked) native.connect(connection,"native-master",null,true,false) {} }
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme { if(host.isUnlocked) MdbxWorkspaceScreen(native,app=host) } }
            }
            waitUntil(timeoutMillis=20_000) { state?.unlocked==true && !state!!.busy }
            runOnIdle { state!!.saveFolder("API") {} };waitUntil(timeoutMillis=20_000) { !state!!.busy && state!!.folders.size==1 }
            runOnIdle { state!!.select(state!!.folders.single()) };waitUntil(timeoutMillis=20_000) { !state!!.busy }
            onNodeWithTag("mdbx-create-menu").performClick()
            onNodeWithTag("mdbx-new-token").performClick()
            onNodeWithTag("mdbx-token-title").performTextInput("gitlab-content")
            onNodeWithTag("mdbx-token-token").performTextInput("synthetic-content-token-123456")
            onNodeWithTag("password_content_add").performScrollTo().performClick()
            onNodeWithTag("block_add_API_KEY").performClick()
            onNodeWithTag("block_title").performTextInput("Independent API Key")
            onNodeWithTag("block_field_key").performTextInput("synthetic-key-content")
            onNodeWithTag("block_save").performClick()
            waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("content_block_editor").fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("password_content_add").performScrollTo().performClick()
            onNodeWithTag("password_content_choose_NOTES").performScrollTo().performClick()
            waitUntil(timeoutMillis=20_000) { onAllNodesWithTag("mdbx-content-copy-${source.id}").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("mdbx-content-copy-${source.id}").performClick()
            waitUntil(timeoutMillis=20_000) { onAllNodesWithTag("mdbx-content-copy-${source.id}").fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("mdbx-token-save").assertIsEnabled()
            capture("token-content-parent-zh")
            onNodeWithTag("mdbx-token-save").performClick()
            waitUntil(timeoutMillis=20_000) { !state!!.busy && state!!.items.size==1 }
            assertNull(state!!.problem)
            runOnIdle { state!!.reveal(state!!.items.single()) }
            waitUntil(timeoutMillis=20_000) { !state!!.busy && state!!.detail!=null }
            val detail=state!!.detail!!
            val fields=MdbxTokenContent.fields(detail.tokenMetadata!!.payload)
            assertEquals("synthetic-key-content",PasswordContentBlocks.read(fields).single().block!!.value("key"))
            val wallet=(EmbeddedWalletContent.read(fields.single { EmbeddedWalletContent.isMetadata(it.title) }.value) as EmbeddedWalletContent.ReadResult.Available).snapshot
            assertEquals("# Original\nKeep complete source",wallet.itemData["content"]!!.jsonPrimitive.content)
            assertTrue(wallet.assets.single().name.startsWith("wallet-"))
            assertContentEquals(bytes,runBlocking { state!!.readAttachment(detail,detail.attachments.single()) })
            onNodeWithTag("mdbx-detail-edit").performClick()
            val fieldId=MdbxTokenContent.fields(detail.tokenMetadata!!.payload).single { EmbeddedWalletContent.isMetadata(it.title) }.id
            onNodeWithTag("mdbx-content-wallet-$fieldId").performScrollTo().performClick()
            onNodeWithTag("mdbx-content-wallet-editor").assertExists()
            capture("token-content-note-editor-zh",dialog=true)
            onNodeWithContentDescription("保存").performClick()
            waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("mdbx-content-wallet-editor").fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("mdbx-token-save").performClick()
            waitUntil(timeoutMillis=20_000) { !state!!.busy && onAllNodesWithTag("mdbx-token-save").fetchSemanticsNodes().isEmpty() }
            assertNull(state!!.problem)
            runOnIdle { state!!.lock() }
            val cold=gateway.session(connection.location)
            try { runBlocking {
                val revision=cold.open("native-master",null,false,false);val final=cold.reveal(detail.item.id,revision)
                assertContentEquals(bytes,cold.attachment(revision,final.attachments.single()))
                val finalWallet=(EmbeddedWalletContent.read(MdbxTokenContent.fields(final.tokenMetadata!!.payload).single {
                    EmbeddedWalletContent.isMetadata(it.title) }.value) as EmbeddedWalletContent.ReadResult.Available).snapshot
                assertEquals(wallet.id,finalWallet.id)
                assertEquals("private.bin",finalWallet.assets.single().displayName)
            } } finally { cold.lock() }
            val local=service()
            try { runBlocking { assertEquals(VaultOpenResult.Success,local.unlock(master));assertEquals(source,local.getSecureItems().single())
                assertTrue(local.getAll().isEmpty());assertContentEquals(bytes,local.readSecureItemDetailAttachment(source,"source-file",local.sessionGeneration)) } }
            finally { local.close() }
        } } finally { state?.lock(true);app?.lock();vault.close() }
    }
    @Test fun actualCopiedNoteParentDiscardKeepsNativeFileAndCardCopyColdReopens() {
        val root=Files.createTempDirectory("mdbx-content-discard-ui-").toFile()
        val vaultFile=File(root,"local.mkv");val assets=File(root,"assets")
        val vault=SecureVaultService(JvmFileVaultStorage(vaultFile),JvmVaultCrypto(defaultKdfIterations=10_000),JvmFileAttachmentBlobStorage(assets))
        val note=seed(vault)
        val card=runBlocking {
            assertEquals(VaultOpenResult.Success,vault.unlock(master))
            vault.saveSecureItem(VaultSecureItem("source-card",VaultSecureItemType.BANK_CARD,"Independent card",
                bankCard=VaultBankCardData("4111111111111111","Synthetic holder","12","2030")),3)
            vault.getSecureItems().single { it.id=="source-card" }.also { vault.lock() }
        }
        val gateway=com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val connection=SavedMdbxConnection(File(root,"native.mdbx").absolutePath,"Development")
        var state:MdbxWorkspaceState?=null;var app:VaultAppState?=null
        try { runDesktopComposeUiTest(width=1040,height=1000) {
            setContent {
                val scope=rememberCoroutineScope();val host=remember { VaultAppState(vault,scope,System::currentTimeMillis) }
                val native=remember { MdbxWorkspaceState(vault,scope,gateway) };SideEffect { app=host;state=native }
                LaunchedEffect(Unit) { host.initialize() }
                LaunchedEffect(host.isInitialized) { if(host.isInitialized) host.unlock(master) }
                LaunchedEffect(host.isUnlocked) { if(host.isUnlocked) native.connect(connection,"native-master",null,true,false) {} }
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme { if(host.isUnlocked) MdbxWorkspaceScreen(native,app=host) } }
            }
            waitUntil(timeoutMillis=20_000) { state?.unlocked==true && !state!!.busy }
            runOnIdle { state!!.saveFolder("API") {} };waitUntil(timeoutMillis=20_000) { !state!!.busy && state!!.folders.size==1 }
            runOnIdle { state!!.select(state!!.folders.single()) };waitUntil(timeoutMillis=20_000) { !state!!.busy }
            val unchanged=File(connection.location).readBytes()
            onNodeWithTag("mdbx-create-menu").performClick()
            onNodeWithTag("mdbx-new-token").performClick()
            onNodeWithTag("mdbx-token-title").performTextInput("discarded-content")
            onNodeWithTag("password_content_add").performScrollTo().performClick()
            onNodeWithTag("password_content_choose_NOTES").performScrollTo().performClick()
            waitUntil(timeoutMillis=20_000) { onAllNodesWithTag("mdbx-content-copy-${note.id}").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("mdbx-content-copy-${note.id}").performClick()
            waitUntil(timeoutMillis=20_000) { onAllNodesWithTag("mdbx-content-copy-${note.id}").fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("mdbx-token-back").performClick()
            onNodeWithTag("mdbx-token-discard").performClick()
            waitUntil(timeoutMillis=20_000) { onAllNodesWithTag("mdbx-token-save").fetchSemanticsNodes().isEmpty() }
            assertContentEquals(unchanged,File(connection.location).readBytes())
            assertTrue(state!!.items.isEmpty())
            onNodeWithTag("mdbx-create-menu").performClick()
            onNodeWithTag("mdbx-new-token").performClick()
            onNodeWithTag("mdbx-token-title").performTextInput("card-content")
            onNodeWithTag("mdbx-token-token").performTextInput("synthetic-card-token-123456")
            onNodeWithTag("password_content_add").performScrollTo().performClick()
            onNodeWithTag("password_content_choose_PAYMENT").performScrollTo().performClick()
            waitUntil(timeoutMillis=20_000) { onAllNodesWithTag("mdbx-content-copy-${card.id}").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("mdbx-content-copy-${card.id}").performClick()
            waitUntil(timeoutMillis=20_000) { onAllNodesWithTag("mdbx-content-copy-${card.id}").fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("mdbx-token-save").performClick()
            waitUntil(timeoutMillis=20_000) { !state!!.busy && state!!.items.size==1 }
            assertNull(state!!.problem)
            val id=state!!.items.single().id
            runOnIdle { state!!.lock() }
            val cold=gateway.session(connection.location)
            try { runBlocking {
                val revision=cold.open("native-master",null,false,false)
                val detail=cold.reveal(id,revision)
                val fields=MdbxTokenContent.fields(detail.tokenMetadata!!.payload)
                assertEquals(1,fields.count { EmbeddedWalletContent.isMetadata(it.title) })
                val saved=(EmbeddedWalletContent.read(fields.single { EmbeddedWalletContent.isMetadata(it.title) }.value) as EmbeddedWalletContent.ReadResult.Available).snapshot
                assertEquals(EmbeddedWalletContent.Kind.BANK_CARD,saved.kind)
                assertEquals(card.bankCard!!.cardNumber,saved.itemData["cardNumber"]!!.jsonPrimitive.content)
                assertTrue(detail.attachments.isEmpty())
                assertEquals(listOf(note,card).toSet(),vault.getSecureItems().toSet())
                assertContentEquals(bytes,vault.readSecureItemDetailAttachment(note,"source-file",vault.sessionGeneration))
            } } finally { cold.lock() }
        } } finally { state?.lock(true);app?.lock();vault.close() }
    }
    private fun ComposeUiTest.capture(name:String,dialog:Boolean=false) {
        val pixels=(if(dialog) onNode(isDialog()) else onRoot()).captureToImage().toPixelMap()
        val result=BufferedImage(pixels.width,pixels.height,BufferedImage.TYPE_INT_ARGB)
        for(y in 0 until pixels.height) for(x in 0 until pixels.width) result.setRGB(x,y,pixels[x,y].toArgb())
        val target=File(requireNotNull(System.getProperty("monica.kmp.uiEvidenceDir")),"$name.png")
        target.parentFile.mkdirs();ImageIO.write(result,"png",target)
    }
}
