package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.send.receiver.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import java.util.Locale
import java.io.File
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SendDesktopInteractionTest {
    @Test fun selectedSendKeepsKeyboardFocusVisibleAtLargeTextInBothDirections() {
        for (direction in LayoutDirection.entries) runDesktopComposeUiTest(width = 240, height = 320) {
            var opens = 0
            val send = BitwardenSendItem("focus", "access", "key", 0, "Synthetic title",
                textContent = "Synthetic body", deletionAtEpochMillis = 1_800_100_000_000L, disabled = true)
            setContent {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f), LocalLayoutDirection provides direction) {
                        SendDesktopListRow(send, selected = true, editable = true,
                            onOpen = { opens++ }, onEdit = { error("Unexpected edit") }, onDelete = {})
                    }
                } }
            }
            val row = onNodeWithTag("send-row-focus")
            val bounds = row.getUnclippedBoundsInRoot()
            val idle = row.captureToImage().toPixelMap()
            val x = if (direction == LayoutDirection.Ltr) 2 else idle.width - 3
            val y = idle.height / 2
            row.requestFocus()
            row.assertIsFocused()
            val focused = row.captureToImage().toPixelMap()
            assertNotEquals(idle[x, y], focused[x, y], "Missing leading focus mark: $direction")
            assertEquals(bounds, row.getUnclippedBoundsInRoot())
            capture("send-focus-$direction", row)
            row.performKeyInput { pressKey(Key.Enter) }
            // Allow the editable row's double-click window to close before counting activations.
            mainClock.advanceTimeBy(600)
            runOnIdle { assertEquals(1, opens) }
        }
    }

    @Test fun editDraftSurvivesPrivacySuspensionAndRequiresExplicitDiscard() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1000, height = 1000) {
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            val workspace = DesktopWorkspaceState().apply { enabled = true }
            var visible by mutableStateOf(true)
            var suspended by mutableStateOf(false)
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }) }
                CompositionLocalProvider(com.monicapass.kmp.ui.platform.LocalDesktopWorkspace provides workspace) {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
                        if (visible && !suspended) SendEditDialog(app, BitwardenSendItem("id", "access", "key", 0, "Original",
                            textContent = "Synthetic", deletionAtEpochMillis = 1_800_100_000_000L)) { visible = false }
                        if (workspace.leaveConfirmationVisible) com.monicapass.kmp.ui.platform.DesktopLeaveConfirmation(workspace)
                    } }
                }
            }
            onNodeWithTag("send-edit-name").performTextReplacement("Preserved draft")
            runOnIdle { workspace.suspending = true; suspended = true }
            onNodeWithTag("send-edit-dialog").assertDoesNotExist()
            runOnIdle { workspace.suspending = false; suspended = false }
            onNodeWithTag("send-edit-name").assertTextContains("Preserved draft")
            onNodeWithText("Cancel").performClick()
            runOnIdle { assertTrue(visible); assertTrue(workspace.leaveConfirmationVisible); workspace.cancelLeave() }
            onNodeWithTag("send-edit-name").assertTextContains("Preserved draft")
            onNodeWithText("Cancel").performClick()
            runOnIdle { workspace.discardAndLeave() }
            onNodeWithTag("send-edit-dialog").assertDoesNotExist()
            assertFalse(workspace.hasUnsavedChanges)
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }

    @Test fun receivedHiddenTextRequiresRevealAndClosesOnBackground() {
        val previous=Locale.getDefault()
        try { runDesktopComposeUiTest(width=900,height=900) {
            val factory=Factory()
            var app: VaultAppState?=null
            var shown by mutableStateOf(true)
            val vault=SecureVaultService(MemoryVaultStorage(),JvmVaultCrypto(defaultKdfIterations=10_000))
            setContent {
                val scope=rememberCoroutineScope()
                val state=remember { VaultAppState(vault,scope,{ 1_800_000_000_000L },sendReceiverFactory=factory) }
                SideEffect { app=state }
                LaunchedEffect(Unit) { state.createVault("synthetic-password","synthetic-password") }
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
                    if(state.isUnlocked && shown) SendReceiverDialog(state) { shown=false }
                } }
            }
            waitUntil(timeoutMillis=15_000) { app?.isUnlocked==true }
            onNodeWithTag("send-receiver-link").performTextInput("https://send.bitwarden.com/#synthetic")
            onNodeWithText("Check link").performClick()
            assertEquals(0,factory.opens)
            onNodeWithTag("send-receiver-open").performClick()
            waitUntil(timeoutMillis=10_000) { factory.opens==1 }
            onNodeWithText("Synthetic received secret").assertDoesNotExist()
            onNodeWithText("Show text").performClick()
            onNodeWithTag("send-receiver-text").assertTextEquals("Synthetic received secret")
            runOnIdle { app!!.updateSendForeground(false) }
            waitUntil(timeoutMillis=10_000) { factory.closed }
            onNodeWithTag("send-receiver-dialog").assertDoesNotExist()
            assertEquals(1,factory.opens)
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }

    @Test fun editAndReceiveDialogsRenderFiveLanguagesAtLargeFont() {
        val previous=Locale.getDefault()
        try { for(language in listOf(VaultLanguage.ENGLISH,VaultLanguage.CHINESE,VaultLanguage.JAPANESE,VaultLanguage.RUSSIAN,VaultLanguage.VIETNAMESE)) {
            runDesktopComposeUiTest(width=1100,height=1050) {
                val vault=SecureVaultService(MemoryVaultStorage(),JvmVaultCrypto(defaultKdfIterations=10_000))
                var receiver by mutableStateOf(false)
                setContent {
                    val scope=rememberCoroutineScope()
                    val state=remember { VaultAppState(vault,scope,{ 1_800_000_000_000L },sendReceiverFactory=Factory()) }
                    CompositionLocalProvider(LocalDensity provides Density(1f,1.5f)) {
                        MonicaResourceProvider(language) { MaterialTheme {
                            if(receiver) SendReceiverDialog(state) {} else SendEditDialog(state,BitwardenSendItem("id","access","key",0,"Synthetic title",
                                textContent="Synthetic body",notes="Synthetic notes",deletionAtEpochMillis=1_800_100_000_000L)) {}
                        } }
                    }
                }
                onNodeWithTag("send-edit-save").assertIsDisplayed()
                capture("send-edit-${language.name}")
                runOnIdle { receiver=true }
                onNodeWithTag("send-receiver-link").assertExists()
                capture("send-receive-${language.name}")
                vault.close()
            }
        } } finally { Locale.setDefault(previous) }
    }

    @Test fun inlineSendOptionsUseWholeRowsAndPasswordChoiceControlsSave() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1000, height = 900) {
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            setContent {
                val scope = rememberCoroutineScope()
                val state = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }) }
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    SendEditDialog(state, BitwardenSendItem("id", "access", "key", 0, "Synthetic title",
                        textContent = "Synthetic body", deletionAtEpochMillis = 1_800_100_000_000L), inline = true) {}
                } }
            }
            for (index in 0..2) {
                val row = onNodeWithTag("send-edit-option-$index")
                row.performScrollTo().assertIsOff()
                row.performMouseInput { click(androidx.compose.ui.geometry.Offset(width * .75f, height / 2f)) }
                row.assertIsOn()
                row.performClick().assertIsOff()
            }
            onNodeWithTag("send-edit-password-REPLACE").performScrollTo().performClick().assertIsSelected()
            onNodeWithTag("send-edit-save").assertIsNotEnabled()
            onNodeWithTag("send-edit-password-KEEP").performClick().assertIsSelected()
            onNodeWithTag("send-edit-save").assertIsEnabled()
            val bitmap = onRoot().captureToImage(); val pixels = bitmap.toPixelMap()
            val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
            ImageIO.write(image, "png", File(System.getProperty("monica.kmp.uiEvidenceDir"), "send-inline-security.png"))
            onNodeWithTag("send-edit-name").performScrollTo().assertTextContains("Synthetic title")
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }

    private fun ComposeUiTest.capture(name: String, node: SemanticsNodeInteraction = onNode(isDialog())) {
        val bitmap=node.captureToImage();val pixels=bitmap.toPixelMap()
        val image=BufferedImage(bitmap.width,bitmap.height,BufferedImage.TYPE_INT_ARGB)
        for(y in 0 until bitmap.height) for(x in 0 until bitmap.width) image.setRGB(x,y,pixels[x,y].toArgb())
        val dir=File(System.getProperty("monica.kmp.uiEvidenceDir"));dir.mkdirs()
        ImageIO.write(image,"png",File(dir,"$name.png"))
    }
    private class Factory:SendReceiverFactory {
        override val available=true
        var opens=0;var closed=false
        override fun inspect(raw:String)=SendReceiverReview("https://send.bitwarden.com/","https://api.bitwarden.com/","https://identity.bitwarden.com/",false)
        override fun create(raw:String,api:String,identity:String,reviewed:Boolean,requireCurrent:()->Unit):SendReceiverHandle = object:SendReceiverHandle {
            override val state=MutableStateFlow<BitwardenSendReceiverState>(BitwardenSendReceiverState.Idle)
            override suspend fun open() { requireCurrent();opens++;state.value=BitwardenSendReceiverState.TextReady("Synthetic title","Synthetic received secret",true,null,null) }
            override suspend fun password(value:CharArray) { value.fill('\u0000') }
            override suspend fun requestEmailCode(value:String) {}
            override suspend fun emailCode(value:CharArray) { value.fill('\u0000') }
            override suspend fun saveFile()=false
            override fun close() { closed=true;state.value=BitwardenSendReceiverState.Closed }
        }
    }
}
