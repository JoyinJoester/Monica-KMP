package com.monicapass.kmp.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard as ComposeClipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.test.*
import com.monicapass.kmp.platform.ConfiguredSensitiveClipboard
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.platform.decodeBarcodeImage
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.CompletableDeferred
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import kotlin.test.*

/** Real selection gestures and code pixels; only an isolated AWT clipboard, never the system clipboard. */
@OptIn(ExperimentalTestApi::class)
class SensitiveDetailInteractionTest {
    @Test fun copyButtonResolvesTheCurrentCodeAtClickTime() {
        val clipboard = Clipboard("monica-current-code-test")
        val sensitive = DesktopSensitiveClipboard(clipboard)
        try {
            runDesktopComposeUiTest(width = 480, height = 400) {
                var current = "111111"
                setContent {
                    CompositionLocalProvider(LocalSensitiveClipboard provides sensitive, LocalClipboard provides ForbiddenSystemClipboard) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                            SensitiveDetailField("Code", "111111", valueAtCopy = { current })
                        } }
                    }
                }
                runOnIdle { current = "222222" }
                onNodeWithContentDescription("Copy").performClick()
                waitUntil(timeoutMillis = 5_000) { clipboard.getContents(null) != null }
                assertEquals("222222", clipboard.getData(DataFlavor.stringFlavor))
            }
        } finally { sensitive.close() }
    }

    @Test fun narrowScreenRejectsEightyCharacterLinearCodeAndKeepsQrScannable() =
        runDesktopComposeUiTest(width = 320, height = 900) {
            val value = "ABCDEFGH".repeat(10)
            setContent {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    Surface(Modifier.fillMaxSize()) { SensitiveDetailField("Synthetic code", value) }
                } }
            }
            onNodeWithTag("sensitive_field_value").performClick()
            onNodeWithText("Show as QR / barcode").performClick()
            awaitTag("field_barcode_preview_QR_CODE")
            assertEquals(value, decodedPreview("field_barcode_preview_QR_CODE"))
            onNode(isDialog()).capturePageDesign("sensitive-qr-narrow")
            onNodeWithTag("field_barcode_format_CODE_128").performClick()
            awaitTag("field_barcode_error")
            onNodeWithText("This barcode needs more screen width. Rotate your device or use a QR code.").assertIsDisplayed()
            onNodeWithTag("field_barcode_preview_CODE_128").assertDoesNotExist()
            onNodeWithTag("field_barcode_format_QR_CODE").performClick()
            awaitTag("field_barcode_preview_QR_CODE")
            assertEquals(value, decodedPreview("field_barcode_preview_QR_CODE"))
        }

    @Test fun actualLargeTextSelectionCopiesThroughConfiguredExpiry() {
        val clipboard = Clipboard("monica-selection-test")
        val native = DesktopSensitiveClipboard(clipboard)
        val sensitive = ConfiguredSensitiveClipboard(native) { 800L }
        try {
            runDesktopComposeUiTest(width = 480, height = 800) {
                setContent {
                    CompositionLocalProvider(LocalSensitiveClipboard provides sensitive, LocalClipboard provides ForbiddenSystemClipboard) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                            Surface(Modifier.fillMaxSize()) { SensitiveDetailField("Synthetic field", "Synthetic", hidden = true) }
                        } }
                    }
                }
                openLargeAndCopySelection()
                waitUntil(timeoutMillis = 5_000) { clipboard.getContents(null)?.isDataFlavorSupported(DataFlavor.stringFlavor) == true }
                assertEquals("Synthetic", clipboard.getData(DataFlavor.stringFlavor))
                waitUntil(timeoutMillis = 5_000) { clipboard.getData(DataFlavor.stringFlavor) == "" }
                onNodeWithTag("sensitive_field_large").assertExists()
            }
        } finally { sensitive.close() }
    }

    @Test fun disposingLargeTextCancelsASuspendedSelectionCopyBeforeClipboardWrite() {
        val clipboard = Clipboard("monica-cancel-selection-test")
        val native = DesktopSensitiveClipboard(clipboard)
        val gate = CompletableDeferred<Unit>()
        val entered = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val delayed = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) {
                entered.set(true)
                try { gate.await(); native.copySensitive(text, expiresAfterMillis) }
                finally { if (!gate.isCompleted) cancelled.set(true) }
            }
            override fun clearOwned() = native.clearOwned()
            override fun close() = native.close()
        }
        try {
            runDesktopComposeUiTest(width = 480, height = 800) {
                val visible = mutableStateOf(true)
                setContent {
                    CompositionLocalProvider(LocalSensitiveClipboard provides delayed, LocalClipboard provides ForbiddenSystemClipboard) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                            Surface(Modifier.fillMaxSize()) {
                                if (visible.value) SensitiveDetailField("Synthetic field", "Synthetic", hidden = true)
                            }
                        } }
                    }
                }
                openLargeAndCopySelection()
                waitUntil(timeoutMillis = 5_000) { entered.get() }
                runOnIdle { visible.value = false }
                waitUntil(timeoutMillis = 5_000) { cancelled.get() }
                gate.complete(Unit)
                waitForIdle()
                assertNull(clipboard.getContents(null))
                onNodeWithTag("sensitive_field_large").assertDoesNotExist()
            }
        } finally { delayed.close() }
    }

    private fun ComposeUiTest.openLargeAndCopySelection() {
        onNodeWithTag("sensitive_field_value").performClick()
        onNodeWithText("Show in large text").performClick()
        awaitTag("sensitive_large_text")
        onNode(isDialog()).capturePageDesign("sensitive-large-text")
        onNodeWithTag("sensitive_large_text").performMouseInput { doubleClick(center) }
        onNodeWithTag("sensitive_large_text").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
    }

    private fun ComposeUiTest.awaitTag(tag: String) {
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.decodedPreview(tag: String): String {
        val bitmap = onNodeWithTag(tag).captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val bytes = ByteArrayOutputStream().use { ImageIO.write(image, "png", it); it.toByteArray() }
        return try { assertNotNull(decodeBarcodeImage(bytes)).rawValue } finally { bytes.fill(0) }
    }

    private object ForbiddenSystemClipboard : ComposeClipboard {
        override suspend fun getClipEntry(): ClipEntry? = null
        override suspend fun setClipEntry(clipEntry: ClipEntry?) = error("Selection bypassed the sensitive clipboard")
        override val nativeClipboard: NativeClipboard get() = error("Selection requested a system clipboard")
    }
}
