package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.components.MonicaLoadingIndicator
import com.monicapass.kmp.ui.generator.GeneratorMode
import com.monicapass.kmp.ui.generator.GeneratorTypeSplitButton
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class OfficialExpressiveInteractionTest {
    @Test fun loadingMorphsThenStopsImmediatelyWhenMotionIsReduced() = runDesktopComposeUiTest(width = 260, height = 160) {
        var reduced by mutableStateOf(false)
        mainClock.autoAdvance = false
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) {
            MonicaTheme(VaultThemeMode.DARK, reduceAnimations = reduced) {
                Surface { Box(Modifier.fillMaxSize().padding(32.dp)) {
                    MonicaLoadingIndicator(Modifier.size(64.dp).testTag("loading"))
                } }
            }
        } }
        val indicator = onNodeWithTag("loading")
        indicator.assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        val frames = (1..8).map {
            mainClock.advanceTimeBy(100)
            pixels(indicator.captureToImage()).contentHashCode()
        }
        assertTrue(frames.distinct().size >= 3, "Official loading shapes must animate")
        save(indicator.captureToImage(), "loading-morph")
        runOnIdle { reduced = true }
        mainClock.advanceTimeByFrame()
        indicator.assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
        val still = pixels(indicator.captureToImage())
        repeat(8) {
            mainClock.advanceTimeBy(100)
            assertContentEquals(still, pixels(indicator.captureToImage()))
        }
        save(indicator.captureToImage(), "loading-reduced")
        mainClock.autoAdvance = true
    }

    @Test fun officialSplitButtonKeepsPrimaryActionSeparateFromTypeSelection() = runDesktopComposeUiTest(width = 560, height = 480) {
        var expanded by mutableStateOf(false)
        var selected by mutableStateOf(GeneratorMode.PASSWORD)
        var generated = 0
        var selections = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
            Surface { Box(Modifier.fillMaxSize().padding(24.dp)) {
                GeneratorTypeSplitButton(selected, expanded, { expanded = it }, { generated++ }, {
                    selected = it; selections++; expanded = false
                })
            } }
        } } }
        onNodeWithTag("generator-type-action").performMouseInput { click() }
        runOnIdle { assertEquals(1, generated); assertFalse(expanded); assertEquals(0, selections) }
        onNodeWithTag("generator-type-menu").performMouseInput { click() }
        onNodeWithTag("generator-type-menu").assertIsOn()
        onNode(hasText("GPG key") and hasAnyAncestor(isPopup())).performClick()
        runOnIdle { assertEquals(GeneratorMode.GPG_KEY, selected); assertEquals(1, selections); assertEquals(1, generated) }
        onNodeWithTag("generator-type-menu").assertIsOff()
        onNodeWithTag("generator-type-action").requestFocus()
        onNodeWithTag("generator-type-action").performKeyInput { pressKey(Key.Enter) }
        runOnIdle { assertEquals(2, generated); assertFalse(expanded) }
        save(onRoot().captureToImage(), "split-button")
    }

    @Test fun officialButtonMorphHonorsReducedMotionWithoutChangingClickBehavior() = runDesktopComposeUiTest(width = 300, height = 180) {
        var reduced by mutableStateOf(false)
        var clicks = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT, reduceAnimations = reduced) {
            Surface { Box(Modifier.fillMaxSize().padding(24.dp)) {
                FilledTonalButton({ clicks++ }, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("action")) { Text("Synthetic action") }
            } }
        } } }
        val button = onNodeWithTag("action")
        mainClock.autoAdvance = false
        button.performMouseInput { moveTo(center); press() }
        val frames = (1..8).map {
            mainClock.advanceTimeBy(16)
            pixels(button.captureToImage()).contentHashCode()
        }
        assertTrue(frames.distinct().size >= 2)
        button.performMouseInput { release() }
        runOnIdle { assertEquals(1, clicks); reduced = true }
        mainClock.advanceTimeBy(1000)
        button.performMouseInput { moveTo(center); press() }
        // Ripple has its own transient lifetime; after it settles the official shape is static.
        mainClock.advanceTimeBy(1000)
        val settled = pixels(button.captureToImage())
        mainClock.advanceTimeBy(1000)
        assertContentEquals(settled, pixels(button.captureToImage()))
        button.performMouseInput { release() }
        runOnIdle { assertEquals(2, clicks) }
        mainClock.autoAdvance = true
    }

    private fun pixels(image: ImageBitmap) = IntArray(image.width * image.height).also { image.readPixels(it) }
    private fun save(bitmap: ImageBitmap, name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels(bitmap), 0, bitmap.width)
        check(ImageIO.write(image, "png", File(dir, "official-$name.png")))
    }
}
