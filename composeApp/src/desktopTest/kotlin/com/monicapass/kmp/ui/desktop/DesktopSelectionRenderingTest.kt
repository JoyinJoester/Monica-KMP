package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.MigrationInteractionFixture
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion
import com.monicapass.kmp.ui.secondary.NoteVaultScreen
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Rendered frames and actual focus/pointer events; no timing constant or modifier introspection. */
@OptIn(ExperimentalTestApi::class)
class DesktopSelectionRenderingTest {
    @Test fun changingTheCurrentDesktopPageDrawsItsIncomingContentOnEveryFrame() = runDesktopComposeUiTest(width = 420, height = 280) {
        val route = mutableStateOf("detail-a")
        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black).testTag("frame_host")) {
                Box(Modifier.fillMaxSize().then(rememberCurrentPageMotion(route.value))
                    .background(if (route.value == "detail-a") Color.Red else Color.Blue))
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        for (next in listOf("detail-b", "detail-a", "detail-b")) {
            runOnIdle { route.value = next }
            repeat(13) {
                mainClock.advanceTimeByFrame()
                waitForIdle()
                val pixels = onNodeWithTag("frame_host").captureToImage().toPixelMap()
                val color = if (next == "detail-a") Color.Red else Color.Blue
                // The desktop entrance translates the page down by at most 7 dp.
                // Sample inside its bounds; the exposed top gutter belongs to the host.
                for ((x,y) in listOf(1 to 12, pixels.width/2 to pixels.height/2, pixels.width-2 to pixels.height-2)) {
                    assertEquals(color.toArgb(), pixels[x,y].toArgb(), "$next frame $it at $x,$y must remain opaque within the incoming page")
                }
            }
        }
    }

    @Test fun aFocusedListHasNoOuterStrokeAndStillNavigatesAndOpensTheActiveItem() = runDesktopComposeUiTest(width = 240, height = 180) {
        val active = mutableStateOf<String?>("one")
        val opened = mutableListOf<String>()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color.Blue)) {
                val focus = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().background(Color.White).testTag("list_host").focusRequester(focus)
                    .desktopListKeyboardNavigation(listOf("one","two"), active.value, { active.value = it }, { opened += it }))
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        }
        val list = onNodeWithTag("list_host")
        list.assertIsFocused()
        val pixels = list.captureToImage().toPixelMap()
        for ((x,y) in listOf(0 to pixels.height/2, pixels.width-1 to pixels.height/2, pixels.width/2 to 0, pixels.width/2 to pixels.height-1)) {
            assertEquals(Color.White.toArgb(), pixels[x,y].toArgb(), "List focus must not paint an outer stroke")
        }
        list.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.Enter) }
        assertEquals("two", active.value)
        assertEquals(listOf("two"), opened)
    }

    @Test fun aDesktopItemPressDoesNotPaintAMobileRippleAndReleaseStillClicksOnce() = runDesktopComposeUiTest(width = 240, height = 180) {
        var clicks = 0
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color.White).testTag("item_host").desktopItemClickable(onClick = { clicks++ }))
            }
        }
        val item = onNodeWithTag("item_host")
        waitForIdle()
        mainClock.autoAdvance = false
        item.performMouseInput { moveTo(center); press() }
        try {
            mainClock.advanceTimeBy(96)
            waitForIdle()
            val pixels = item.captureToImage().toPixelMap()
            assertEquals(Color.White.toArgb(), pixels[pixels.width/2,pixels.height/2].toArgb(), "Desktop press must not draw a ripple")
        } finally { item.performMouseInput { release() } }
        mainClock.advanceTimeBy(300)
        waitForIdle()
        assertEquals(1, clicks)
    }

    @Test fun selectingARealNoteOpensTheFullPageAndKeepsItsTitleOpaque() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                listOf("one" to "Selection Alpha", "two" to "Selection Beta").forEach { (id,title) ->
                    fixture.service.saveSecureItem(VaultSecureItem(id, VaultSecureItemType.NOTE, title,
                        note = VaultNoteData("Synthetic body for $title")),1)
                }
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = 1100, height = 900) {
                lateinit var state: VaultAppState
                setContent {
                    state = fixture.rememberState()
                    state.desktopWorkspace.enabled = true
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        if (state.isUnlocked) NoteVaultScreen(state)
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && !state.isBusy }
                runOnIdle { state.selectDestination(VaultDestination.NOTES) }
                waitForIdle()
                val original = runBlocking { fixture.service.getSecureItems() }
                mainClock.autoAdvance = false
                onNodeWithText("Selection Beta").performMouseInput { click() }
                var selectionFrames = 0
                var elapsedFrames = 0
                var before: IntArray? = null
                // Wait for the actual single-click decision, then inspect the visible incoming title.
                while (selectionFrames < 13 && elapsedFrames < 90) {
                    mainClock.advanceTimeByFrame()
                    waitForIdle()
                    elapsedFrames++
                    if (state.secondaryDetailItemId == "two" && onAllNodesWithTag("note_detail_title").fetchSemanticsNodes().isNotEmpty()) {
                        val pixels = onNodeWithTag("note_detail_title").captureToImage().pixels()
                        if (before == null) before = pixels else assertContentEquals(before, pixels, "The title must remain stable on selection frame $selectionFrames")
                        onNodeWithText("All").assertDoesNotExist()
                        onNodeWithTag("desktop_master_list").assertDoesNotExist()
                        selectionFrames++
                    }
                }
                assertEquals(13, selectionFrames, "The real note click must change the detail and provide 13 stable frames")
                onNodeWithTag("note_detail_title").assertTextEquals("Selection Beta")
                assertEquals(original, runBlocking { fixture.service.getSecureItems() })
            }
        }
    }

    private fun ImageBitmap.pixels(): IntArray = IntArray(width*height).also { readPixels(it) }
    companion object { private const val MASTER = "Synthetic-Desktop-Selection-Master!" }
}
