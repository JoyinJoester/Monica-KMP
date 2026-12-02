package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopHorizontalWheelTest {
    @Test fun regularRowPreservesHorizontalWheelTouchClicksAndRapidWheelInput() = checkStrip(lazy = false)
    @Test fun lazyRowPreservesHorizontalWheelTouchClicksAndRapidWheelInput() = checkStrip(lazy = true)

    private fun checkStrip(lazy: Boolean) = runDesktopComposeUiTest(width = 500, height = 300) {
        var clicked = -1
        setContent { MaterialTheme {
            val scroll = rememberScrollState()
            val lazyScroll = rememberLazyListState()
            val modifier = Modifier.width(300.dp).height(72.dp).testTag("strip")
            if (lazy) LazyRow(modifier.desktopHorizontalWheel(lazyScroll), state = lazyScroll) {
                items(20) { index -> Text("Item $index", Modifier.width(100.dp).fillMaxHeight().clickable { clicked = index }.testTag("item-$index")) }
            } else Row(modifier.desktopHorizontalWheel(scroll).horizontalScroll(scroll)) {
                repeat(20) { index -> Text("Item $index", Modifier.width(100.dp).fillMaxHeight().clickable { clicked = index }.testTag("item-$index")) }
            }
        } }
        val strip = onNodeWithTag("strip")
        fun position() = strip.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()
        strip.performMouseInput { moveTo(center); repeat(5) { scroll(1f) } }
        waitUntil { position() > 0f }
        assertEquals(-1, clicked)
        strip.performMouseInput { scroll(-100f) }
        waitUntil { position() == 0f }
        strip.performMouseInput { scroll(8f, ScrollWheel.Horizontal) }
        waitUntil { position() > 0f }
        strip.performMouseInput { scroll(-100f) }
        waitUntil { position() == 0f }
        strip.performKeyInput { keyDown(Key.CtrlLeft) }
        strip.performMouseInput { scroll(2f) }
        strip.performKeyInput { keyUp(Key.CtrlLeft) }
        assertEquals(0f, position())
        strip.performTouchInput { swipeLeft() }
        waitUntil { position() > 0f }
        strip.performMouseInput { scroll(-100f) }
        waitUntil { position() == 0f }
        onNodeWithTag("item-0").performClick()
        assertEquals(0, clicked)
    }

    @Test fun stripWithoutOverflowLeavesVerticalWheelToItsParent() = runDesktopComposeUiTest(width = 500, height = 300) {
        lateinit var parent: ScrollState
        setContent { MaterialTheme {
            parent = rememberScrollState()
            val strip = rememberScrollState()
            Column(Modifier.width(300.dp).height(250.dp).verticalScroll(parent)) {
                Row(Modifier.fillMaxWidth().height(72.dp).testTag("strip").desktopHorizontalWheel(strip).horizontalScroll(strip)) {
                    Text("Only item", Modifier.width(100.dp))
                }
                Spacer(Modifier.height(1000.dp))
            }
        } }
        onNodeWithTag("strip").performMouseInput { moveTo(center); scroll(4f) }
        waitUntil { parent.value > 0 }
    }
}
