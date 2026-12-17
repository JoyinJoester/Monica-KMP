// Inspect the pinned Compose desktop loader's native result, including applied font axes.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.monicapass.kmp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.loadTypeface
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.ui.password.PasswordUsernameActions
import com.monicapass.kmp.ui.secondary.AuthenticatorQrDialog
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.*

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class DesktopOverlayInteractionTest {
    private val desktopBack = DesktopBackTestInput()
    @Test fun revokingSensitiveDialogOwnerRemovesEveryRenderedPixelImmediately() = runDesktopComposeUiTest(width = 700, height = 500) {
        var open by mutableStateOf(false)
        setContent { theme {
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Blue) }
            if (open) AlertDialog(
                onDismissRequest = { open = false },
                text = { Text("Synthetic sensitive value") },
                confirmButton = { TextButton({ open = false }) { Text("Close") } },
            )
        } }
        val host = this as SkikoComposeUiTest
        val before = pixels(host.captureToImage())
        runOnIdle { open = true }
        onNodeWithText("Synthetic sensitive value").assertIsDisplayed()
        assertFalse(before.contentEquals(pixels(host.captureToImage())))
        mainClock.autoAdvance = false
        runOnIdle { open = false }
        repeat(16) { frame ->
            mainClock.advanceTimeByFrame()
            onNodeWithText("Synthetic sensitive value").assertDoesNotExist()
            assertContentEquals(before, pixels(host.captureToImage()), "No retired dialog snapshot may remain at frame $frame")
        }
        mainClock.autoAdvance = true
    }

    @Test fun narrowDesktopNeverUsesMobileDragHandleOrSheetPresentation() = runDesktopComposeUiTest(width = 420, height = 360) {
        val open = mutableStateOf(true)
        setContent { theme {
            if (open.value) AdaptiveModalPanel({ open.value = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                dragHandle = { Text("Mobile handle", Modifier.testTag("mobile-sheet-handle")) }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    repeat(20) { Text("Choice $it", Modifier.padding(8.dp)) }
                    Text("Last choice", Modifier.testTag("last-choice"))
                }
            }
        } }
        onNodeWithTag("mobile-sheet-handle").assertDoesNotExist()
        onNode(isDialog()).assertExists()
        onNodeWithTag("desktop-modal-close").assertIsDisplayed()
        onNodeWithTag("last-choice").performScrollTo().assertIsDisplayed()
        save(onNodeWithTag("desktop-modal-panel").captureToImage(), "narrow-desktop-dialog")
        desktopBack.pressEscape(this)
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
    }

    @Test fun modalBlursWorkspaceAndRestoresPixelsAfterNestedPanelsOrOwnerDisposal() = runDesktopComposeUiTest(width = 1000, height = 800) {
        val open = mutableStateOf(false)
        val nested = mutableStateOf(false)
        val alive = mutableStateOf(true)
        setContent { theme {
            ModalWorkspace { backdrop ->
                Box(Modifier.fillMaxSize().then(backdrop).testTag("backdrop")) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(Color.White)
                        for (x in 0..200 step 8) drawRect(Color.Black, Offset(x.toFloat(), 20f), Size(4f, 160f))
                    }
                    Button({ open.value = true }, Modifier.align(Alignment.Center).testTag("open")) { Text("Open") }
                    if (alive.value && open.value) AdaptiveModalPanel({ open.value = false }) {
                        Text("Clear dialog text · 清晰文字", Modifier.padding(24.dp).testTag("modal-text"))
                        TextButton({ nested.value = true }, Modifier.testTag("nested-open")) { Text("Nested") }
                        if (nested.value) AdaptiveModalPanel({ nested.value = false }) { Text("Nested panel", Modifier.padding(24.dp)) }
                    }
                }
            }
        } }
        val before = onNodeWithTag("backdrop").captureToImage()
        onNodeWithTag("open").performClick()
        onNodeWithTag("modal-text").assertIsDisplayed()
        val blurred = onNodeWithTag("backdrop").captureToImage()
        assertTrue(edgeContrast(blurred) < edgeContrast(before) * .25, "The rendered background must actually blur")
        save(blurred, "blurred-workspace")
        save(onNodeWithTag("desktop-modal-panel").captureToImage(), "clear-modal")
        onNodeWithTag("nested-open").performClick()
        desktopBack.pressEscape(this)
        onNodeWithText("Nested panel").assertDoesNotExist()
        assertTrue(edgeContrast(onNodeWithTag("backdrop").captureToImage()) < edgeContrast(before) * .25)
        onNodeWithTag("desktop-modal-close").performClick()
        assertPatternRestored(before, onNodeWithTag("backdrop").captureToImage())
        onNodeWithTag("open").performClick()
        runOnIdle { alive.value = false }
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
        assertPatternRestored(before, onNodeWithTag("backdrop").captureToImage())
    }

    @Test fun centeredFloatingQrDialogBlursWorkspaceAndRestoresPixelsOnDismiss() = runDesktopComposeUiTest(width = 1000, height = 800) {
        val open = mutableStateOf(false)
        val item = VaultSecureItem(
            id = "synthetic-overlay-qr",
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = "Example Authenticator",
            authenticator = VaultAuthenticatorData(secret = "JBSWY3DPEHPK3PXP", issuer = "Example", accountName = "user@example.invalid"),
        )
        setContent { theme {
            ModalWorkspace { backdrop ->
                Box(Modifier.fillMaxSize().then(backdrop).testTag("backdrop")) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(Color.White)
                        for (x in 0..200 step 8) drawRect(Color.Black, Offset(x.toFloat(), 20f), Size(4f, 160f))
                    }
                    Button({ open.value = true }, Modifier.align(Alignment.Center).testTag("open-qr")) { Text("Open QR") }
                    if (open.value) AuthenticatorQrDialog(item, onDismiss = { open.value = false }, onSave = {})
                }
            }
        } }
        val before = onNodeWithTag("backdrop").captureToImage()
        onNodeWithTag("open-qr").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithContentDescription("Show QR code").fetchSemanticsNodes().isNotEmpty() }
        val blurred = onNodeWithTag("backdrop").captureToImage()
        assertTrue(edgeContrast(blurred) < edgeContrast(before) * .25, "Centered floating QR dialog must blur the workspace backdrop")
        save(onNode(isDialog()).captureToImage(), "authenticator-qr-dialog")
        onNodeWithText("Close").performClick()
        onNode(isDialog()).assertDoesNotExist()
        assertPatternRestored(before, onNodeWithTag("backdrop").captureToImage())
    }

    @Test fun desktopPanelIsCenteredScrollableAtLargeFontAndRespectsBusyDismissal() = runDesktopComposeUiTest(width = 720, height = 520) {
        val open = mutableStateOf(true)
        val busy = mutableStateOf(true)
        setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) { theme(dark = true) {
            if (open.value) AdaptiveModalPanel({ if (!busy.value) open.value = false }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    repeat(30) { Text("Option $it · 示例", Modifier.padding(8.dp)) }
                    TextButton({ busy.value = false }, Modifier.testTag("finish")) { Text("Finish") }
                }
            }
        } } }
        val panel = onNodeWithTag("desktop-modal-panel").getUnclippedBoundsInRoot()
        assertTrue(panel.right - panel.left <= 520.dp && panel.bottom - panel.top <= 496.dp)
        onNodeWithTag("desktop-modal-close").performClick()
        onNodeWithTag("desktop-modal-panel").assertIsDisplayed()
        onNodeWithTag("finish").performScrollTo().assertIsDisplayed().performClick()
        save(onNodeWithTag("desktop-modal-panel").captureToImage(), "dark-large-scroll")
        onNodeWithTag("desktop-modal-close").performClick()
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
    }

    @Test fun usernamePopupEditsOnlyOnConfirmationAndSupportsKeyboard() = runDesktopComposeUiTest(width = 900, height = 700) {
        val value = mutableStateOf("original")
        var generation = 0
        setContent { theme {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.TopEnd).padding(80.dp)) {
                    PasswordUsernameActions(value.value, emptyList(), { "candidate-${++generation}" }, { value.value = it })
                }
            }
        } }
        onNodeWithTag("username-picker-anchor").performClick()
        onNodeWithTag("username-picker-value").assertIsFocused().assertTextContains("candidate-1")
        desktopBack.pressEscape(this)
        onNodeWithTag("username-picker").assertDoesNotExist()
        assertEquals("original", value.value)
        onNodeWithTag("username-picker-anchor").performClick()
        onNodeWithTag("username-picker-generate").performClick()
        onNodeWithTag("username-picker-value").assertTextContains("candidate-3").performTextReplacement("chosen@example.invalid")
        save(onNodeWithTag("username-picker").captureToImage(), "username-popup")
        onNodeWithTag("username-picker-value").performKeyInput { pressKey(Key.Enter) }
        assertEquals("chosen@example.invalid", value.value)
        onNodeWithTag("username-picker").assertDoesNotExist()
        onNodeWithTag("username-picker-anchor").performClick()
        onNodeWithTag("username-picker-value").performTextReplacement("")
        onNodeWithTag("username-picker-confirm").assertIsNotEnabled()
        onNodeWithTag("username-picker-close").performClick()
        assertEquals("chosen@example.invalid", value.value)
    }

    @Test fun popupNearBottomFitsSmallWindow() = runDesktopComposeUiTest(width = 380, height = 480) {
        setContent { theme {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.BottomEnd)) { PasswordUsernameActions("", emptyList(), { "sample" }, {}) }
            }
        } }
        onNodeWithTag("username-picker-anchor").performClick()
        onNodeWithTag("username-picker-confirm").assertIsDisplayed()
        onNodeWithTag("username-picker-close").assertIsDisplayed()
        val panel = onNodeWithTag("username-picker").getUnclippedBoundsInRoot()
        assertTrue(panel.right - panel.left <= 380.dp)
        onNodeWithTag("username-picker-confirm").performClick()
        onNodeWithTag("username-picker").assertDoesNotExist()
    }

    @Test fun bundledFontLoadsRealVariableAxesAndLicenseOffline() {
        val loader = javaClass.classLoader
        assertNotNull(loader.getResource(GOOGLE_SANS_FLEX_RESOURCE))
        assertTrue(loader.getResourceAsStream("fonts/google-sans-flex/OFL.txt")!!.bufferedReader().use { it.readText() }.contains("SIL OPEN FONT LICENSE"))
        for ((weight, style, roundness, optical) in listOf(
            FontCase(FontWeight.Normal, FontStyle.Normal, 15f, 16f),
            FontCase(FontWeight.Bold, FontStyle.Italic, 40f, 36f),
        )) {
            loadTypeface(googleSansFlexFont(weight, style, roundness, optical)).use { typeface ->
                // New Skia reports the optical-size named family from this same font.
                assertTrue(typeface.familyName in setOf("Google Sans Flex", "Google Sans Flex ${optical.toInt()}pt"))
                val axes = assertNotNull(typeface.variations).associate { it.tag to it.value }
                assertEquals(weight.weight.toFloat(), axes["wght"])
                assertEquals(roundness, axes["ROND"])
                assertEquals(optical, axes["opsz"])
                assertEquals(100f, axes["wdth"])
                assertEquals(if (style == FontStyle.Italic) -10f else 0f, axes["slnt"])
                assertTrue(typeface.getStringGlyphs("Monica 0123").all { it.toInt() != 0 })
            }
        }
    }

    private data class FontCase(val weight: FontWeight, val style: FontStyle, val roundness: Float, val optical: Float)
    @Composable private fun theme(dark: Boolean = false, content: @Composable () -> Unit) {
        desktopBack.Install()
        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT, content = content) }
    }
    private fun pixels(bitmap: ImageBitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
    private fun assertPatternRestored(before: ImageBitmap, after: ImageBitmap) {
        val expected = pixels(before)
        val actual = pixels(after)
        // Compare the static pattern; the open button legitimately gains a hover/ripple after clicking.
        assertTrue((30 until 170).all { y -> (30 until 170).all { x ->
            expected[y * before.width + x] == actual[y * after.width + x]
        } }, "Closing the modal must restore every pixel of the unblurred background pattern")
    }
    private fun edgeContrast(bitmap: ImageBitmap): Double {
        val data = pixels(bitmap)
        return (40 until 160).map { x -> abs((data[80 * bitmap.width + x] and 255) - (data[80 * bitmap.width + x - 1] and 255)) }.average()
    }
    private fun save(bitmap: ImageBitmap, name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels(bitmap), 0, bitmap.width)
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }
}
