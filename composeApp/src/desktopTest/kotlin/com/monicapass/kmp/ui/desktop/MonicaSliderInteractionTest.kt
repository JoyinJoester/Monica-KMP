package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.generator.GeneratorIntegerSlider
import java.io.File
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MonicaSliderInteractionTest {
    @Test fun mouseDragWorksBothWaysAndCommitsOnlyOnRelease() = withSlider { controls ->
        val slider = onNodeWithTag("wheel")
        // The official handle stays 44 dp; its centered slot keeps input at 48 dp.
        slider.assertTouchHeightIsEqualTo(48.dp)
        slider.performMouseInput { moveTo(center); press(); moveTo(Offset(width * .8f, center.y), delayMillis = 160) }
        runOnIdle { assertTrue(controls.value > 70f); assertEquals(0, controls.finished) }
        slider.performMouseInput { moveTo(Offset(width * .2f, center.y), delayMillis = 160) }
        runOnIdle { assertTrue(controls.value < 30f); assertEquals(0, controls.finished) }
        slider.performMouseInput { release() }
        runOnIdle { assertEquals(1, controls.finished) }
        capture("mouse-drag")
    }

    @Test fun keyboardRetainsFocusStepsAndEndpoints() = withSlider { controls ->
        val slider = onNodeWithTag("wheel")
        slider.performSemanticsAction(SemanticsActions.RequestFocus)
        slider.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        runOnIdle { assertEquals(51f, controls.value); assertEquals(1, controls.finished) }
        slider.performKeyInput { pressKey(Key.MoveHome) }
        runOnIdle { assertEquals(0f, controls.value) }
        slider.performKeyInput { pressKey(Key.MoveEnd) }
        runOnIdle { assertEquals(100f, controls.value); assertEquals(3, controls.finished) }
        capture("keyboard-focused")
    }

    @Test fun disabledAndExternalUpdatesDoNotInvokeChangeOrCommit() = withSlider { controls ->
        runOnIdle { controls.value = 20f }
        onNodeWithTag("wheel").assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(20f, 0f..100f, 99))
        runOnIdle { assertEquals(0, controls.changes); assertEquals(0, controls.finished); controls.enabled = false }
        onNodeWithTag("wheel").assertIsNotEnabled().performMouseInput { click(centerRight) }
        runOnIdle { assertEquals(20f, controls.value); assertEquals(0, controls.changes); assertEquals(0, controls.finished) }
        capture("disabled")
    }

    @Test fun rtlMouseAndAccessibilityRetainRangeAtLargeText() = withSlider(rtl = true, dark = true, fontScale = 1.5f) { controls ->
        val slider = onNodeWithTag("wheel")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(75f)) }
        runOnIdle { assertEquals(75f, controls.value); assertEquals(1, controls.finished) }
        slider.assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(75f, 0f..100f, 99))
        slider.performMouseInput { click(Offset(width * .1f, center.y)) }
        runOnIdle { assertTrue(controls.value > 80f) }
        // The official handle stays 44 dp; its centered slot keeps input at 48 dp.
        slider.assertTouchHeightIsEqualTo(48.dp)
        capture("rtl-dark-large")
    }

    @Test fun mouseClicksAtBothVerticalEdgesReachTheOfficialSlider() = withSlider { controls ->
        val slider = onNodeWithTag("wheel")
        slider.assertHeightIsAtLeast(48.dp).assertTouchHeightIsEqualTo(48.dp)
        slider.performMouseInput { click(Offset(width * .8f, 1f)) }
        runOnIdle { assertTrue(controls.value > 70f); assertEquals(1, controls.finished) }
        slider.performMouseInput { click(Offset(width * .2f, height - 1f)) }
        runOnIdle { assertTrue(controls.value < 30f); assertEquals(2, controls.finished) }
    }

    @Test fun rangeChangesAndDenseTicksKeepEveryAccessibleStep() = withSlider { controls ->
        runOnIdle { controls.range = 0f..128f; controls.steps = 127; controls.value = 64f }
        val slider = onNodeWithTag("wheel")
        slider.assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(64f, 0f..128f, 127))
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(127f)) }
        runOnIdle { assertEquals(127f, controls.value) }
        runOnIdle { controls.range = 0f..1f; controls.steps = 0; controls.value = .25f }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(.73f)) }
        runOnIdle { assertEquals(.73f, controls.value, .001f) }
        capture("continuous")
    }

    @Test fun externalUpdatesSettleWithoutDecorativeRotationOrCallbacks() = withSlider { controls ->
        val slider = onNodeWithTag("wheel")
        for (motion in listOf(true, false)) {
            runOnIdle { controls.motion = motion; controls.value = 65f }
            waitForIdle()
            mainClock.autoAdvance = false
            try {
                val first = slider.captureToImage()
                val before = IntArray(first.width * first.height).also { first.readPixels(it) }
                mainClock.advanceTimeBy(1_000)
                val last = slider.captureToImage()
                assertContentEquals(before, IntArray(last.width * last.height).also { last.readPixels(it) })
            } finally { mainClock.autoAdvance = true }
            runOnIdle { assertEquals(0, controls.changes); assertEquals(0, controls.finished) }
        }
        capture("reduced-motion")
    }

    @Test fun generatorIntegerControlRetainsExactValueEditingAndKeyboardStep() {
        runDesktopComposeUiTest(width = 540, height = 240) {
            var value by mutableIntStateOf(48)
            setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                Surface { Column(Modifier.fillMaxWidth().padding(24.dp).testTag("slider-example")) {
                    GeneratorIntegerSlider("Length: $value", value, { value = it }, 8..128)
                } }
            } } }
            onNodeWithText("48").performClick()
            onNode(hasSetTextAction()).performTextReplacement("96")
            onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
            runOnIdle { assertEquals(96, value) }
            val slider = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            slider.performSemanticsAction(SemanticsActions.RequestFocus)
            slider.performKeyInput { pressKey(Key.DirectionLeft) }
            runOnIdle { assertEquals(95, value) }
            capture("generator-exact-value")
        }
    }

    private class Controls {
        var value by mutableFloatStateOf(50f)
        var enabled by mutableStateOf(true)
        var motion by mutableStateOf(true)
        var range by mutableStateOf(0f..100f)
        var steps by mutableIntStateOf(99)
        var changes = 0
        var finished = 0
    }

    private fun withSlider(rtl: Boolean = false, dark: Boolean = false, fontScale: Float = 1f,
        block: ComposeUiTest.(Controls) -> Unit) = runDesktopComposeUiTest(width = 540, height = 240) {
        val controls = Controls()
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MonicaResourceProvider(if (rtl) VaultLanguage.ARABIC else VaultLanguage.ENGLISH) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT, reduceAnimations = !controls.motion) {
                    Surface { Column(Modifier.fillMaxWidth().padding(24.dp).testTag("slider-example")) {
                        Text("Length: ${controls.value.toInt()}")
                        MonicaSlider(controls.value, { controls.value = it; controls.changes++ },
                            Modifier.fillMaxWidth().testTag("wheel"), enabled = controls.enabled, valueRange = controls.range,
                            steps = controls.steps, onValueChangeFinished = { controls.finished++ })
                    } }
                } }
            }
        }
        block(controls)
    }

    private fun ComposeUiTest.capture(name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val bitmap = onNodeWithTag("slider-example").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", File(dir, "slider-$name.png")))
    }
}
