package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.AdaptiveModalPanel
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class DesktopMotionInteractionTest {
    @Test fun pageMovesThroughRenderedFramesWithoutFadingOrKeepingOldContent() = withPage { controls ->
        assertEquals(0, topOfBlue())
        mainClock.autoAdvance = false
        runOnIdle { controls.route = "new" }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        onNodeWithTag("old").assertDoesNotExist()
        assertTrue("old" in controls.disposed)
        val start = topOfBlue()
        assertTrue(start > 0)
        save(onNodeWithTag("host").captureToImage(), "page-start")
        mainClock.advanceTimeBy(64)
        waitForIdle()
        val middle = topOfBlue()
        assertTrue(middle in 1 until start, "Content must move through intermediate pixels: $start -> $middle")
        val center = onNodeWithTag("host").captureToImage().toPixelMap()[80, 30]
        assertTrue(center.blue > .99f && center.red < .01f, "Current page must stay fully opaque")
        save(onNodeWithTag("host").captureToImage(), "page-middle")
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertEquals(0, topOfBlue())
        save(onNodeWithTag("host").captureToImage(), "page-end")
        runOnIdle { controls.caption = "draft update" }
        mainClock.advanceTimeByFrame()
        assertEquals(0, topOfBlue(), "Ordinary editing must not replay entrance")
        onNodeWithText("draft update").assertExists()
    }

    @Test fun directionalEntranceMirrorsInRtlAndCannotReverseOnRecomposition() = withPage { controls ->
        fun edges(): Pair<Int, Int> {
            val image = onNodeWithTag("host").captureToImage().toPixelMap()
            val blue = (0 until image.width).filter { image[it, 30].blue > .5f }
            return blue.first() to image.width - 1 - blue.last()
        }
        mainClock.autoAdvance = false
        runOnIdle { controls.rtl = true; controls.direction = 1; controls.route = "detail" }
        mainClock.advanceTimeByFrame()
        val start = edges()
        assertTrue(start.first == 0 && start.second > 0, "RTL entry: $start")
        runOnIdle { controls.direction = -1 }
        mainClock.advanceTimeBy(64)
        val middle = edges()
        assertTrue(middle.first == 0 && middle.second in 1 until start.second, "RTL progress: $middle")
        runOnIdle { controls.route = "back" }
        mainClock.advanceTimeByFrame()
        onNodeWithTag("detail").assertDoesNotExist()
        val back = edges()
        assertTrue(back.first > 0 && back.second == 0, "RTL return: $back")
        runOnIdle { controls.motion = false }
        mainClock.advanceTimeByFrame()
        assertEquals(0 to 0, edges())
    }

    @Test fun reducedMotionSettlesMidTransitionAndDoesNotReplayWhenReenabled() = withPage { controls ->
        mainClock.autoAdvance = false
        runOnIdle { controls.route = "new" }
        mainClock.advanceTimeByFrame()
        assertTrue(topOfBlue() > 0)
        runOnIdle { controls.motion = false }
        mainClock.advanceTimeByFrame()
        assertEquals(0, topOfBlue())
        runOnIdle { controls.route = "third" }
        mainClock.advanceTimeByFrame()
        assertEquals(0, topOfBlue())
        runOnIdle { controls.motion = true }
        mainClock.advanceTimeByFrame()
        assertEquals(0, topOfBlue())
    }

    @Test fun rapidReplacementAndLockDisposeCurrentPageImmediately() = withPage { controls ->
        mainClock.autoAdvance = false
        for (route in listOf("second", "third", "fourth")) {
            val previous = controls.route
            runOnIdle { controls.route = route }
            mainClock.advanceTimeByFrame()
            onNodeWithTag(previous).assertDoesNotExist()
            onNodeWithTag(route).assertExists()
            assertTrue(previous in controls.disposed)
        }
        runOnIdle { controls.unlocked = false }
        mainClock.advanceTimeByFrame()
        onNodeWithTag("fourth").assertDoesNotExist()
        assertTrue("fourth" in controls.disposed)
        val image = onNodeWithTag("host").captureToImage().toPixelMap()
        assertTrue((0 until image.height).all { image[80, it].blue < .01f })
    }

    @Test fun realModalScalesIntoPlaceAndCanCloseDuringEntrance() = runDesktopComposeUiTest(width = 700, height = 500) {
        var open by mutableStateOf(false)
        setContent { theme {
            if (open) AdaptiveModalPanel({ open = false }) { Text("Synthetic modal", Modifier.padding(24.dp)) }
        } }
        waitForIdle()
        mainClock.autoAdvance = false
        runOnIdle { open = true }
        mainClock.advanceTimeByFrame()
        val first = modalPixels(onNode(isDialog()).captureToImage())
        mainClock.advanceTimeBy(64)
        val middle = modalPixels(onNode(isDialog()).captureToImage())
        save(onNode(isDialog()).captureToImage(), "modal-middle")
        mainClock.advanceTimeBy(1000)
        val last = modalPixels(onNode(isDialog()).captureToImage())
        assertTrue(first.first < middle.first && middle.first < last.first, "Rendered widths: $first -> $middle -> $last")
        assertTrue(first.second > middle.second && middle.second > last.second, "Rendered top edge: $first -> $middle -> $last")
        runOnIdle { open = false }
        mainClock.advanceTimeByFrame()
        runOnIdle { open = true }
        mainClock.advanceTimeByFrame()
        onNodeWithTag("desktop-modal-close").performClick()
        mainClock.advanceTimeByFrame()
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
    }

    @Test fun splitHandleHighlightsWithoutChangingItsTargetAndDragStillUpdatesWidth() = runDesktopComposeUiTest(width = 240, height = 240) {
        var width by mutableStateOf(300.dp)
        setContent { theme { Row(Modifier.fillMaxSize()) { DesktopSplitHandle(width, 900.dp, { width = it }) } } }
        val handle = onNodeWithTag("desktop_split_handle")
        val bounds = handle.getUnclippedBoundsInRoot()
        val idle = handle.captureToImage().toPixelMap()[5, 100]
        mainClock.autoAdvance = false
        handle.performMouseInput { enter(center) }
        mainClock.advanceTimeBy(48)
        val middle = handle.captureToImage().toPixelMap()[5, 100]
        mainClock.advanceTimeBy(200)
        val hovered = handle.captureToImage().toPixelMap()[5, 100]
        assertNotEquals(idle, middle)
        assertNotEquals(middle, hovered)
        assertEquals(bounds, handle.getUnclippedBoundsInRoot())
        handle.performMouseInput { press(); moveBy(androidx.compose.ui.geometry.Offset(50f, 0f)); release() }
        runOnIdle { assertTrue(width > 300.dp) }
        mainClock.autoAdvance = true
    }

    @Test fun rowHoverFadesButKeyboardFocusAndReducedMotionAreImmediate() = runDesktopComposeUiTest(width = 240, height = 120) {
        var motion by mutableStateOf(true)
        setContent { CompositionLocalProvider(LocalDesktopMotionEnabled provides motion) { theme {
            Box(Modifier.size(200.dp, 80.dp).background(Color.White).testTag("row").rowAction {})
        } } }
        val row = onNodeWithTag("row")
        val idle = row.captureToImage().toPixelMap()[3, 40]
        mainClock.autoAdvance = false
        row.performMouseInput { enter(center) }
        mainClock.advanceTimeBy(48)
        val middle = row.captureToImage().toPixelMap()[3, 40]
        mainClock.advanceTimeBy(200)
        val hovered = row.captureToImage().toPixelMap()[3, 40]
        assertNotEquals(idle, middle)
        assertNotEquals(middle, hovered)
        row.performMouseInput { exit() }
        mainClock.advanceTimeBy(1000)
        row.requestFocus()
        mainClock.advanceTimeByFrame()
        row.assertIsFocused()
        assertNotEquals(idle, row.captureToImage().toPixelMap()[3, 30])
        runOnIdle { motion = false }
        mainClock.advanceTimeByFrame()
        val focused = row.captureToImage()
        mainClock.advanceTimeBy(1000)
        assertContentEquals(pixels(focused), pixels(row.captureToImage()))
    }

    @Test fun reducedMotionRevealsAndHidesLongProtectedFieldsWithoutIntermediateSizes() = runDesktopComposeUiTest(width = 300, height = 600) {
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT, reduceAnimations = true) {
            com.monicapass.kmp.ui.components.SensitiveDetailField("Synthetic secret", "long protected value ".repeat(16),
                hidden = true, modifier = Modifier.testTag("secret-field"))
        } } }
        val field = onNodeWithTag("secret-field")
        val maskedHeight = field.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        mainClock.autoAdvance = false
        onNodeWithContentDescription("Show").performClick()
        mainClock.advanceTimeByFrame()
        val shownHeight = field.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        assertTrue(shownHeight > maskedHeight)
        mainClock.advanceTimeBy(500)
        assertEquals(shownHeight, field.getUnclippedBoundsInRoot().let { it.bottom - it.top })
        onNodeWithContentDescription("Hide").performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(maskedHeight, field.getUnclippedBoundsInRoot().let { it.bottom - it.top })
        mainClock.autoAdvance = true
    }

    private class Controls {
        var direction by mutableIntStateOf(0)
        var rtl by mutableStateOf(false)
        var route by mutableStateOf("old")
        var caption by mutableStateOf("synthetic draft")
        var motion by mutableStateOf(true)
        var unlocked by mutableStateOf(true)
        val disposed = mutableListOf<String>()
    }

    private fun withPage(block: ComposeUiTest.(Controls) -> Unit) = runDesktopComposeUiTest(width = 240, height = 160) {
        val controls = Controls()
        setContent { CompositionLocalProvider(LocalDesktopMotionEnabled provides controls.motion) { theme {
            Box(Modifier.fillMaxSize().background(Color.Black).testTag("host")) {
                if (controls.unlocked) CompositionLocalProvider(
                    LocalLayoutDirection provides if (controls.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    val motion = rememberCurrentPageMotion(controls.route, direction = controls.direction)
                    key(controls.route) {
                        DisposableEffect(Unit) {
                            val route = controls.route
                            onDispose { controls.disposed += route }
                        }
                        Column(Modifier.fillMaxWidth().then(motion).testTag(controls.route)) {
                            Box(Modifier.fillMaxWidth().height(60.dp).background(Color.Blue))
                            Text(controls.caption)
                        }
                    }
                }
            }
        } } }
        waitForIdle()
        try { block(controls) } finally { mainClock.autoAdvance = true }
    }

    private fun ComposeUiTest.topOfBlue(): Int {
        val image = onNodeWithTag("host").captureToImage().toPixelMap()
        return (0 until image.height).first { image[80, it].blue > .95f }
    }

    @Composable private fun theme(content: @Composable () -> Unit) {
        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT, content = content) }
    }
    private fun pixels(bitmap: ImageBitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
    private fun modalPixels(bitmap: ImageBitmap): Pair<Int, Int> {
        val pixels = bitmap.toPixelMap()
        var left = bitmap.width
        var right = 0
        var top = bitmap.height
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val color = pixels[x, y]
            if (color.red > .8f && color.green > .8f && color.blue > .8f) {
                left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y)
            }
        }
        return right - left + 1 to top
    }
    private fun save(bitmap: ImageBitmap, name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels(bitmap), 0, bitmap.width)
        ImageIO.write(image, "png", File(dir, "motion-$name.png"))
    }
}
