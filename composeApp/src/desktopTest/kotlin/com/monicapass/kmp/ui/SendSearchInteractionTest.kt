package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.send.receiver.*
import com.monicapass.kmp.ui.secondary.SendVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SendSearchInteractionTest {
    @Test fun ordinarySearchAndMalformedLinksDoNotStartReceiving() = withSend { state, factory ->
        onNodeWithTag("send-receive").assertDoesNotExist()
        capture("send-capsule")
        onNodeWithTag("secondary_search_action").performClick()
        for (query in listOf("travel notes", "https://send.bitwarden.com/#invalid", "https://example.com/")) {
            onNodeWithTag("topbar-search-input").performTextReplacement(query)
            onNodeWithTag("topbar-search-submit").assertDoesNotExist()
            onNodeWithTag("topbar-search-input").performImeAction()
            onNodeWithTag("send-receiver-dialog").assertDoesNotExist()
            runOnIdle { assertEquals(query, state.searchQuery) }
        }
        assertEquals(0, factory.creates)
        assertEquals(0, factory.opens)
    }

    @Test fun pastingAndPressingEnterReviewsLocallyBeforeExplicitOpen() = withSend { state, factory ->
        onNodeWithTag("secondary_search_action").performClick()
        onNodeWithTag("topbar-search-input").performTextInput(OFFICIAL_LINK)
        onNodeWithTag("topbar-search-submit").assertIsDisplayed()
        capture("send-search-link")
        assertEquals(0, factory.creates)
        onNodeWithTag("topbar-search-input").performKeyInput { pressKey(Key.Enter) }
        onNodeWithTag("send-receiver-link").assertTextContains(OFFICIAL_LINK)
        onNodeWithTag("send-receiver-open").assertIsEnabled()
        runOnIdle { assertEquals("", state.searchQuery) }
        assertEquals(0, factory.creates)
        assertEquals(0, factory.opens)
        onNodeWithTag("send-receiver-open").performClick()
        waitUntil { factory.opens == 1 }
        onNodeWithTag("send-receiver-text").assertTextEquals("Synthetic received text")
        runOnIdle { state.updateSendForeground(false) }
        onNodeWithTag("send-receiver-dialog").assertDoesNotExist()
        assertTrue(factory.closed)
        assertEquals(1, factory.creates)
    }

    @Test fun searchButtonKeepsCustomServerReviewAndCancelDoesNotConnect() = withSend { state, factory ->
        onNodeWithTag("secondary_search_action").performClick()
        onNodeWithTag("topbar-search-input").performTextInput(CUSTOM_LINK)
        onNodeWithTag("topbar-search-submit").performClick()
        onNodeWithTag("send-receiver-link").assertTextContains(CUSTOM_LINK)
        onNodeWithTag("send-receiver-open").assertIsNotEnabled()
        assertEquals(0, factory.creates)
        onNode(isToggleable()).performClick()
        onNodeWithTag("send-receiver-open").assertIsEnabled()
        onNodeWithText("Close").performClick()
        onNodeWithTag("send-receiver-dialog").assertDoesNotExist()
        onNodeWithTag("topbar-search-submit").assertDoesNotExist()
        runOnIdle { assertEquals("", state.searchQuery) }
        assertEquals(0, factory.creates)
        assertEquals(0, factory.opens)
    }

    private fun withSend(block: ComposeUiTest.(VaultAppState, Factory) -> Unit) {
        val previous = Locale.getDefault()
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        try {
            runDesktopComposeUiTest(width = 1080, height = 860) {
                val factory = Factory()
                var state: VaultAppState? = null
                setContent {
                    val scope = rememberCoroutineScope()
                    val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L },
                        navigationPolicy = DesktopNavigationPolicy, sendReceiverFactory = factory) }
                    SideEffect { state = app }
                    LaunchedEffect(Unit) {
                        app.createVault("synthetic-password", "synthetic-password")
                    }
                    LaunchedEffect(app.isUnlocked) {
                        if (app.isUnlocked) app.selectDestination(VaultDestination.SEND)
                    }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        MaterialTheme(colorScheme = darkColorScheme()) {
                            if (app.isUnlocked) SendVaultScreen(app, Modifier.testTag("send-search-page"))
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state?.isUnlocked == true && state?.currentDestination == VaultDestination.SEND }
                block(state!!, factory)
            }
        } finally { vault.close(); Locale.setDefault(previous) }
    }

    private fun ComposeUiTest.capture(name: String) {
        val bitmap = onNodeWithTag("send-search-page").captureToImage()
        val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
        val dir = File(System.getProperty("monica.kmp.uiEvidenceDir")); dir.mkdirs()
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }

    private class Factory : SendReceiverFactory {
        override val available = true
        var creates = 0
        var opens = 0
        var closed = false
        override fun inspect(raw: String) = BitwardenSendReceiverLink.parse(raw).use {
            SendReceiverReview(it.webBase.toString(), it.suggestedApiBase.toString(), it.suggestedIdentityBase.toString(), it.requiresTargetReview)
        }
        override fun create(raw: String, api: String, identity: String, reviewed: Boolean, requireCurrent: () -> Unit): SendReceiverHandle {
            BitwardenSendReceiverLink.parse(raw).use { it.target(api, identity, reviewed) }
            requireCurrent(); creates++
            return object : SendReceiverHandle {
                override val state = MutableStateFlow<BitwardenSendReceiverState>(BitwardenSendReceiverState.Idle)
                override suspend fun open() {
                    requireCurrent(); opens++
                    state.value = BitwardenSendReceiverState.TextReady("Synthetic", "Synthetic received text", false, null, null)
                }
                override suspend fun password(value: CharArray) { value.fill('\u0000') }
                override suspend fun requestEmailCode(value: String) = Unit
                override suspend fun emailCode(value: CharArray) { value.fill('\u0000') }
                override suspend fun saveFile() = false
                override fun close() { closed = true; state.value = BitwardenSendReceiverState.Closed }
            }
        }
    }

    companion object {
        private const val PART = "AAAAAAAAAAAAAAAAAAAAAA"
        private const val OFFICIAL_LINK = "https://send.bitwarden.com/#$PART/$PART"
        private const val CUSTOM_LINK = "https://vault.example.test/#/send/$PART/$PART"
    }
}
