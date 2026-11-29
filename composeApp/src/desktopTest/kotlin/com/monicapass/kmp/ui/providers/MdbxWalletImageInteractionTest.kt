package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JPanel
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxWalletImageInteractionTest {
    @Test fun actualCardImageFailureIsVisibleAndPreservesDraftThenValidPngCanBeAccepted() {
        val vault=SecureVaultService(MemoryVaultStorage(),JvmVaultCrypto(defaultKdfIterations=10_000))
        runBlocking { vault.create("synthetic-local");vault.lock() }
        val native=testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val invalid=byteArrayOf(-119,80,78,71,13,10,26,10)
        val png=ByteArrayOutputStream().use { stream -> ImageIO.write(BufferedImage(4,4,BufferedImage.TYPE_INT_RGB),"png",stream);stream.toByteArray() }
        var selected: ByteArray?=invalid
        val gateway=object:MdbxWorkspaceGateway by native {
            override suspend fun chooseAttachment()=selected?.let { MdbxUpload("extensionless","application/octet-stream",it) }
        }
        val path=Files.createTempDirectory("mdbx-wallet-image-ui-").resolve("vault.mdbx")
        val snapshot=EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.BANK_CARD,"Synthetic card",buildJsonObject {
            put("cardNumber","4111111111111111");put("cardholderName","Synthetic");put("expiryMonth","12");put("expiryYear","2030")
        })
        assertEquals("Synthetic card", EmbeddedWalletDraftAdapter(snapshot, emptyList()).initial.title)
        var state:MdbxWorkspaceState?=null
        var host:VaultAppState?=null
        var result:EmbeddedWalletContent.Snapshot?=null
        var resultUploads:List<MdbxUpload> = emptyList()
        try { runDesktopComposeUiTest(width=1100,height=1000) {
            setContent {
                val scope=rememberCoroutineScope()
                val app=remember { VaultAppState(vault,scope,System::currentTimeMillis) }
                val workspace=remember { MdbxWorkspaceState(vault,scope,gateway) }
                SideEffect { state=workspace;host=app }
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme {
                    if(app.isUnlocked && !workspace.busy && workspace.unlocked) MdbxTokenWalletEditor(workspace,null,app,snapshot,emptyList(),{}, { value,uploads -> result=value;resultUploads=uploads })
                } }
            }
            runOnIdle { host!!.initialize() }
            waitUntil(timeoutMillis=20_000) { host!!.isInitialized }
            runOnIdle { host!!.unlock("synthetic-local") }
            waitUntil(timeoutMillis=20_000) { !host!!.isBusy }
            assertTrue(host!!.isUnlocked, "Synthetic profile unlock")
            runOnIdle { state!!.connect(SavedMdbxConnection(path.toString(),"synthetic"),"synthetic-native",null,true,false){} }
            waitUntil(timeoutMillis=20_000) { !state!!.busy }
            assertTrue(state!!.unlocked, "Native connection: ${state!!.problem}")
            val before=Files.readAllBytes(path)
            try { waitUntil(timeoutMillis=5_000) { onAllNodesWithTag("embedded_wallet_card_face", useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() } }
            catch (failure:Throwable) { println(onAllNodes(isRoot(),useUnmergedTree=true).printToString()); throw failure }
            onNodeWithTag("embedded_wallet_card_face",useUnmergedTree=true).performScrollTo().performClick()
            onNodeWithText("Choose image").performScrollTo().performClick()
            waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("mdbx-content-image-error").fetchSemanticsNodes().isNotEmpty() }
            assertContentEquals(ByteArray(invalid.size),invalid)
            assertContentEquals(before,Files.readAllBytes(path));assertNull(result)
            onNode(hasText("Back") and hasAnyAncestor(hasTestTag("mdbx-content-image-error"))).performClick()
            runOnIdle { selected=null }
            onNodeWithText("Choose image").performScrollTo().performClick()
            waitForIdle();onNodeWithTag("mdbx-content-image-error").assertDoesNotExist()
            runOnIdle { selected=png }
            onNodeWithText("Choose image").performScrollTo().performClick()
            waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("photo_crop_apply").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("photo_crop_apply").assertIsDisplayed().performClick()
            waitUntil(timeoutMillis=5_000) { onAllNodesWithTag("photo_crop").fetchSemanticsNodes().isEmpty() }
            val confirmations=onAllNodesWithContentDescription("Confirm")
            confirmations.assertCountEquals(2)
            confirmations[1].assertIsDisplayed().performClick()
            waitUntil(timeoutMillis=5_000) { onAllNodesWithContentDescription("Confirm").fetchSemanticsNodes().size==1 }
            onNodeWithContentDescription("Confirm").performClick()
            waitUntil(timeoutMillis=5_000) { result!=null }
            assertEquals("Synthetic card",result!!.title)
            assertEquals("image/png",resultUploads.single().mimeType)
            assertEquals(EmbeddedWalletContent.AssetRole.CARD_FACE,result!!.assets.single().role)
            assertContentEquals(before,Files.readAllBytes(path))
        } } finally { resultUploads.forEach(MdbxUpload::clear);state?.lock();vault.close() }
    }
}
