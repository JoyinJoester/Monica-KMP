package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.decodeBarcodeImage
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import kotlinx.coroutines.CompletableDeferred
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class BoardingPassCodeInteractionTest {
    @Test fun realCodeButtonOpensOriginalPayloadLabelsRegardlessOfEditedItinerary() = runDesktopComposeUiTest(width = 480, height = 960) {
        val code = VaultBoardingPassBarcode(payload(), "QR_CODE")
        val edited = VaultDocumentData(VaultDocumentType.OTHER, "Edited booking", "Edited passenger", walletTemplate = "TRAVEL",
            walletFields = mapOf("origin" to "AAA", "destination" to "BBB", "serviceNumber" to "ZZ999"), boardingPassBarcode = code)
        setPage { WalletPassCode(edited) }
        onNodeWithTag("boarding_pass_show_code").assertTextContains("Show boarding code").assertTextContains("Original boarding code saved").performClick()
        awaitBarcode()
        onNodeWithTag("boarding_pass_original_route").assertTextEquals("YUL → FRA")
        onNodeWithTag("boarding_pass_original_passenger").assertTextEquals("AC834 · DESMARAIS/LUC")
        assertEquals(code.rawValue, decodePreview())
        onNodeWithTag("boarding_pass_code_close").performClick()
        onNodeWithTag("boarding_pass_code_page").assertDoesNotExist()
    }

    @Test fun portraitExpansionHidesDetailsUsesLargerViewportAndReturnsToOriginalLayout() = runDesktopComposeUiTest(width = 480, height = 960) {
        val code = VaultBoardingPassBarcode(payload(), "PDF_417")
        setPage { BoardingPassCodeContent(code, {}) }
        awaitBarcode()
        val normal = onNodeWithTag("boarding_pass_code_viewport").fetchSemanticsNode().boundsInRoot
        assertEquals(code.rawValue, decodePreview())
        onNodeWithTag("boarding_pass_code_expand").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("boarding_pass_original_route").fetchSemanticsNodes().isEmpty() && onAllNodesWithTag("boarding_pass_barcode").fetchSemanticsNodes().isNotEmpty() }
        val expanded = onNodeWithTag("boarding_pass_code_viewport").fetchSemanticsNode().boundsInRoot
        assertTrue(expanded.height > normal.height)
        onNodeWithTag("boarding_pass_code_expand").assertTextContains("Show pass details")
        assertEquals(code.rawValue, decodePreview())
        onNodeWithTag("boarding_pass_code_expand").performClick()
        awaitBarcode()
        onNodeWithTag("boarding_pass_original_route").assertIsDisplayed()
        assertEquals(normal, onNodeWithTag("boarding_pass_code_viewport").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun resizingTheSamePageBetweenPortraitAndLandscapeRendersWithoutStretching() = runDesktopComposeUiTest(width = 1100, height = 960) {
        var wide by mutableStateOf(false)
        val code = VaultBoardingPassBarcode(payload(), "DATA_MATRIX")
        setPage {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.size(if (wide) 1000.dp else 480.dp, if (wide) 420.dp else 900.dp)) { BoardingPassCodeContent(code, {}) }
            }
        }
        awaitBarcode()
        assertEquals(code.rawValue, decodePreview())
        runOnIdle { wide = true }
        awaitBarcode()
        val label = onNodeWithTag("boarding_pass_original_route").fetchSemanticsNode().boundsInRoot
        val viewport = onNodeWithTag("boarding_pass_code_viewport").fetchSemanticsNode().boundsInRoot
        assertTrue(label.right <= viewport.left, "Landscape places original labels beside the code")
        assertEquals(code.rawValue, decodePreview())
        runOnIdle { wide = false }
        awaitBarcode()
        val restoredLabel = onNodeWithTag("boarding_pass_original_route").fetchSemanticsNode().boundsInRoot
        val restoredViewport = onNodeWithTag("boarding_pass_code_viewport").fetchSemanticsNode().boundsInRoot
        assertTrue(restoredLabel.bottom < restoredViewport.top)
        assertEquals(code.rawValue, decodePreview())
    }

    @Test fun largeFontAndInvalidStoredCodeKeepCloseExpandAndErrorReachable() = runDesktopComposeUiTest(width = 480, height = 800) {
        var closed = false
        setPage(fontScale = 1.5f) { BoardingPassCodeContent(VaultBoardingPassBarcode(payload(), "CODE_128"), { closed = true }) }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("boarding_pass_code_error").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("boarding_pass_code_expand").assertIsDisplayed().performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("boarding_pass_code_error").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("boarding_pass_code_close").assertIsDisplayed().performClick()
        assertTrue(closed)
        onNodeWithTag("boarding_pass_barcode").assertDoesNotExist()
    }

    @Test fun scanActionRejectsRepeatLaunchCancellationKeepsDraftAndSuccessRetainsRawCode() = runDesktopComposeUiTest(width = 480, height = 960) {
        var draft by mutableStateOf<VaultBoardingPassBarcode?>(VaultBoardingPassBarcode(payload(), "QR_CODE"))
        var request = CompletableDeferred<VaultBoardingPassBarcode?>()
        var calls = 0
        var changes = 0
        setPage {
            Column {
                BoardingPassScanButton(draft != null, onRemove = { draft = null; changes++ }, scan = { calls++; request.await() },
                    onScanned = { draft = it; changes++ })
            }
        }
        onNodeWithTag("wallet_pass_scan_boarding_pass").assertTextContains("Scan again").assertTextContains("Save the pass to keep code changes").performClick()
        onNodeWithTag("wallet_pass_scan_boarding_pass").assertIsNotEnabled().performClick()
        onNodeWithTag("boarding_pass_remove_code").assertIsNotEnabled()
        waitUntil { calls == 1 }
        assertEquals(1, calls)
        runOnIdle { request.complete(null) }
        waitUntil { onAllNodes(hasTestTag("wallet_pass_scan_boarding_pass") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, changes)
        val newCode = VaultBoardingPassBarcode(payload() + "\r\n", "AZTEC")
        runOnIdle { request = CompletableDeferred() }
        onNodeWithTag("wallet_pass_scan_boarding_pass").performClick()
        runOnIdle { request.complete(newCode) }
        waitUntil { changes == 1 }
        assertEquals(newCode, draft)
        onNodeWithTag("boarding_pass_remove_code").performClick()
        waitUntil { draft == null }
        onNodeWithTag("wallet_pass_scan_boarding_pass").assertTextContains("Scan boarding pass")
        onNodeWithTag("boarding_pass_remove_code").assertDoesNotExist()
    }

    @Test fun missingCodeActionInvokesEditorAndMembershipUsesSharedGenericPreview() = runDesktopComposeUiTest(width = 480, height = 960) {
        var added = 0
        setPage {
            Column {
                WalletPassCode(VaultDocumentData(VaultDocumentType.OTHER, "", "", walletTemplate = "TRAVEL"), onAddCode = { added++ })
                WalletPassCode(VaultDocumentData(VaultDocumentType.OTHER, "MEMBER-42", "", walletTemplate = "MEMBERSHIP"))
            }
        }
        onNodeWithTag("boarding_pass_show_code").assertTextContains("No boarding code saved for this pass").performClick()
        assertEquals(1, added)
        onNodeWithTag("boarding_pass_code_page").assertDoesNotExist()
        onNodeWithTag("wallet_pass_show_code").assertTextContains("View membership code").assertTextContains("QR code or barcode · Tap to show").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("field_barcode_preview_QR_CODE").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("field_barcode_format_CODE_128").assertExists()
        onNode(isDialog()).capturePageDesign("wallet-membership-code")
    }

    private fun ComposeUiTest.setPage(fontScale: Float = 1f, content: @Composable () -> Unit) = setContent {
        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { Surface(Modifier.fillMaxSize()) { content() } }
        } }
    }
    private fun ComposeUiTest.awaitBarcode() {
        waitForIdle()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("boarding_pass_barcode").fetchSemanticsNodes().isNotEmpty() }
    }
    private fun ComposeUiTest.decodePreview(): String {
        val bitmap = onNodeWithTag("boarding_pass_barcode").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val bytes = ByteArrayOutputStream().use { ImageIO.write(image, "png", it); it.toByteArray() }
        return try { assertNotNull(decodeBarcodeImage(bytes)).rawValue } finally { bytes.fill(0); pixels.fill(0); image.flush() }
    }
    private fun payload() = "M1" + "DESMARAIS/LUC".padEnd(20) + "E" +
        "ABC123".padEnd(7) + "YUL" + "FRA" + "AC".padEnd(3) + "00834" + "326" + "J" + "001A" + "00025" + "1" + "00"
}
