package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real Compose frame clock and rendered outgoing/incoming layers, not timing constants. */
@OptIn(ExperimentalTestApi::class)
class NoteEditorMotionFrameTest {
    @Test fun enteringFullscreenStartsAtTheOutgoingFrameAndRendersIntermediateLayers() = assertTransition(false)
    @Test fun leavingFullscreenStartsAtTheOutgoingFrameAndRendersIntermediateLayers() = assertTransition(true)

    private fun assertTransition(initialFullscreen: Boolean) = runDesktopComposeUiTest(width = 240, height = 240) {
        val fullscreen = mutableStateOf(initialFullscreen)
        val observations = mutableListOf<NoteEditorMotion>()
        setContent {
            val motion = rememberNoteEditorMotion(fullscreen.value, enabled = true)
            SideEffect { observations += motion }
            Box(Modifier.fillMaxSize().background(Color.Black).testTag("motion-host")) {
                NoteEditorModeLayers(motion, Modifier.fillMaxSize()) { shownFullscreen ->
                    Box(Modifier.fillMaxSize().background(if (shownFullscreen) Color.Blue else Color.Red))
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        runOnIdle { observations.clear(); fullscreen.value = !initialFullscreen }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        val first = runOnIdle { observations.first { it.toFullScreen != initialFullscreen } }
        assertTrue(first.running)
        assertEquals(0f, first.progress, "First composition must not reuse the previous completed animation")
        val starting = onNodeWithTag("motion-host").captureToImage().toPixelMap()[120, 120]
        assertTrue(if (initialFullscreen) starting.blue > .95f && starting.red < .05f else starting.red > .95f && starting.blue < .05f)

        mainClock.advanceTimeBy(96)
        waitForIdle()
        val middle = runOnIdle { observations.last() }
        assertTrue(middle.running)
        assertTrue(middle.progress > 0f && middle.progress < 1f)
        val blended = onNodeWithTag("motion-host").captureToImage().toPixelMap()[120, 120]
        assertTrue(blended.red > .01f && blended.blue > .01f, "Both actual rendered layers must contribute at an intermediate frame")
        val seen = runOnIdle { observations.filter { it.running }.map { it.progress } }
        assertTrue(seen.zipWithNext().all { (before, after) -> before <= after }, "Transition must not flash complete then restart")

        mainClock.advanceTimeBy(400)
        waitForIdle()
        assertFalse(runOnIdle { observations.last().running })
        val finished = onNodeWithTag("motion-host").captureToImage().toPixelMap()[120, 120]
        assertTrue(if (initialFullscreen) finished.red > .95f && finished.blue < .05f else finished.blue > .95f && finished.red < .05f)
    }
}
