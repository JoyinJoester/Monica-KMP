package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.nio.file.Files
import java.io.File
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import javax.swing.JPanel
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxAttachmentCapacityInteractionTest {
    @Test fun actual128AttachmentEditorKeepsSaveAvailableRefusesMoreAndRenamesWithoutAssetLoss() {
        val path=Files.createTempDirectory("mdbx-128-ui-").resolve("vault.mdbx").toString()
        val gateway=com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val connection=SavedMdbxConnection(path,"Capacity")
        val uploads=List(128) { MdbxUpload("file-$it.bin",null,byteArrayOf(it.toByte())) }
        val before=runBlocking {
            val seed=gateway.session(path)
            try {
                val created=seed.open("native-master",null,true,false)
                val revision=seed.write(created,MdbxChange.Folder(title="API")).revision
                val folder=seed.folders(expected=revision).items.single().id
                val payload=MdbxApiTokenPayload.update(MdbxApiTokenPayload.empty().toString(),"token","synthetic-128-token-123456")
                val saved=seed.write(revision,MdbxChange.Entry(folder=folder,type="api-token",title="capacity-token",payload=payload,
                    uploads=uploads,tokenMetadata=MdbxTokenMetadata(MdbxApiTokenMetadata.empty(),false)))
                seed.reveal(seed.items(folder,saved.revision).items.single().id,saved.revision)
            } finally { seed.lock();uploads.forEach(MdbxUpload::clear) }
        }
        val vault=SecureVaultService(MemoryVaultStorage(),JvmVaultCrypto(defaultKdfIterations=10_000))
        runBlocking { vault.create("local-master") }
        var state:MdbxWorkspaceState?=null
        try { runDesktopComposeUiTest(width=1040,height=1000) {
            setContent {
                val scope=rememberCoroutineScope();val current=remember { MdbxWorkspaceState(vault,scope,gateway) }
                SideEffect { state=current }
                LaunchedEffect(Unit) { current.connect(connection,"native-master",null,false,false) {} }
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme { MdbxWorkspaceScreen(current) } }
            }
            waitUntil(timeoutMillis=20_000) { state?.unlocked==true && !state!!.busy }
            onNodeWithText("API").performClick()
            waitUntil(timeoutMillis=20_000) { state!!.items.size==1 && !state!!.busy }
            onNodeWithText("capacity-token").performClick()
            waitUntil(timeoutMillis=20_000) { state!!.detail!=null && !state!!.busy }
            onNodeWithTag("mdbx-detail-edit").performClick()
            onNodeWithTag("mdbx-token-save").assertIsDisplayed().assertIsEnabled()
            onNodeWithTag("mdbx-token-add-attachment").performScrollTo().assertIsNotEnabled()
            onNodeWithText("最多 128 份附件，每次保存新增附件合计不超过 64 MiB。大附件保存在加密的配套目录中，例如 vault.mdbx.blobs。移动或备份时，请同时保留数据库和该目录。").performScrollTo().assertIsDisplayed()
            onNodeWithTag("mdbx-token-save").assertIsDisplayed().assertIsEnabled()
            capture("mdbx-128-attachment-editor")
            onNodeWithTag("mdbx-token-title").performScrollTo().performTextReplacement("capacity-renamed")
            onNodeWithTag("mdbx-token-save").performClick()
            waitUntil(timeoutMillis=20_000) { !state!!.busy && state!!.items.single().title=="capacity-renamed" }
            assertNull(state!!.problem)
            runOnIdle { state!!.lock() }
            val cold=gateway.session(path)
            try { runBlocking {
                val revision=cold.open("native-master",null,false,false)
                val after=cold.reveal(before.item.id,revision)
                assertEquals("capacity-renamed",after.item.title);assertEquals(before.attachments,after.attachments)
                assertEquals(before.payload,after.payload);assertEquals(before.tokenMetadata!!.payload,after.tokenMetadata!!.payload)
                assertTrue(vault.getAll().isEmpty())
            } } finally { cold.lock() }
        } } finally { state?.lock(true);vault.close() }
    }

    private fun ComposeUiTest.capture(name: String) {
        val pixels = onRoot().captureToImage().toPixelMap()
        val result = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) result.setRGB(x, y, pixels[x, y].toArgb())
        val target = File(requireNotNull(System.getProperty("monica.kmp.uiEvidenceDir")), "$name.png")
        target.parentFile.mkdirs(); ImageIO.write(result, "png", target)
    }
}
