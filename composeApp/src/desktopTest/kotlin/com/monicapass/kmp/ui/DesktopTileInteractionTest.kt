package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopTileInteractionTest {
    @Test fun copyShowsFeedbackAndOnlyMultiselectChangesTheTileFill() = fixture(false) { f ->
        val a = card(false, "a")
        val b = card(false, "b")
        fun fill(node: SemanticsNodeInteraction) = node.captureToImage().toPixelMap().let { it[it.width - 12, it.height - 12] }
        val original = fill(a)
        a.performMouseInput { moveTo(center) }
        val hovering = fill(a)
        a.performMouseInput { click() }
        onNodeWithText("Verification code copied").assertIsDisplayed()
        assertEquals(1, f.copies.size)
        assertEquals(hovering, fill(a), "Copy feedback does not change the existing hover color")
        onRoot().performMouseInput { moveTo(Offset(4f, 4f)) }
        assertEquals(original, fill(a))
        onNodeWithTag("authenticator_selection_count").assertDoesNotExist()
        capture("authenticator-copy-feedback")
        onNodeWithTag("authenticator_item_actions_a").performClick()
        onNodeWithText("Select").performClick()
        onNodeWithTag("authenticator_select_a").assertIsOn()
        assertNotEquals(original, fill(a))
        assertEquals(original, fill(b))
        b.performMouseInput { click() }
        onNodeWithTag("authenticator_select_b").assertIsOn()
        assertEquals(1, f.copies.size)
        onNodeWithTag("authenticator_selection_exit").performClick()
        onRoot().performMouseInput { moveTo(Offset(4f, 4f)) }
        assertEquals(original, fill(a))
        assertEquals(original, fill(b))
    }

    @Test fun failedClipboardWriteDoesNotShowSuccess() = fixture(false) { f ->
        f.rejectCopy = true
        card(false, "a").performMouseInput { click() }
        onNodeWithText("Couldn’t copy the verification code").assertIsDisplayed()
        onNodeWithText("Verification code copied").assertDoesNotExist()
        assertTrue(f.copies.isEmpty())
    }
    @Test fun compactAuthenticatorGridKeepsLongCodesReadableAtBothFontScales() {
        for (scale in listOf(1f, 1.5f)) fixture(false, count = 8, width = 1060, fontScale = scale, dark = true, longCode = true) { _ ->
            val cards = ('a'..'h').map { card(false, it.toString()).fetchSemanticsNode().boundsInRoot }
            val first = cards.first()
            val columns = cards.takeWhile { it.top == first.top }.size
            assertEquals(if (scale == 1f) 5 else 3, columns)
            if (scale == 1f) assertEquals(142f, first.height, 1f)
            assertTrue(cards[columns].top > first.bottom)
            val code = SemanticsMatcher("ten-digit code") { node ->
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text.matches(Regex("[0-9]{10}")) }
            }
            val lines = onAllNodes(code and hasAnyAncestor(hasTestTag("authenticator_card_h")), useUnmergedTree = true)
            lines.assertCountEquals(2)
            for (i in 0..1) lines[i].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get ->
                val layouts = mutableListOf<TextLayoutResult>()
                assertTrue(get(layouts))
                val layout = layouts.single()
                assertEquals(1, layout.lineCount)
                assertEquals(10, layout.getLineEnd(0, visibleEnd = true))
                assertTrue(layout.getBoundingBox(9).right <= layout.size.width + 1f, "Last digit clipped at scale=$scale")
            }
        }
    }

    @Test fun ordinaryAuthenticatorTilesUseSixDigits() = fixture(false, count = 8, width = 1060, dark = true) { _ ->
        val code = SemanticsMatcher("grouped six-digit code") { node ->
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text.matches(Regex("[0-9]{3} [0-9]{3}")) }
        }
        onAllNodes(code, useUnmergedTree = true).assertCountEquals(16)
        capture("authenticator-six-digit-grid")
    }

    @Test fun authenticatorSearchStaysCenteredOnWideScreensAndEditableBesideTheEditor() = fixture(false) { _ ->
        fun openSearch() {
            onNodeWithTag("topbar-search-input").performClick()
            waitForIdle()
            onNodeWithTag("topbar-search-input").assertIsFocused()
        }
        fun pill() = onNodeWithTag("topbar-action-pill", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        fun grid() = onNodeWithTag("authenticator_grid").fetchSemanticsNode().boundsInRoot

        openSearch()
        val wide = grid()
        assertEquals(wide.center.x, pill().center.x, 1f)
        assertTrue(onNodeWithText("Authenticator").fetchSemanticsNode().boundsInRoot.right < pill().left)
        onNodeWithTag("topbar-search-input").performTextInput("Beta")
        card(false, "b").assertIsDisplayed()
        card(false, "a").assertDoesNotExist()
        capture("authenticator-wide-search", onNode(isRoot() and hasAnyDescendant(hasTestTag("authenticator_grid"))))
        onNodeWithTag("topbar-search-clear").performClick()
        card(false, "a").assertIsDisplayed().performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit", useUnmergedTree = true).performClick()
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        openSearch()
        val narrow = grid()
        assertTrue(narrow.width < wide.width / 2)
        assertTrue(pill().width >= 150f)
        onNodeWithTag("topbar-search-input").performTextReplacement("Alpha")
        card(false, "a").assertIsDisplayed()
        card(false, "b").assertDoesNotExist()
        assertEquals(wide.center.x, pill().center.x, 1f)
        assertTrue(pill().right > narrow.right)
    }

    @Test fun authenticatorUsesWholeWidthCopiesOnClickAndSplitsOnlyWhenEditing() = fixture(false) { f ->
        onNodeWithTag("desktop_master_detail").assertDoesNotExist()
        val grid = onNodeWithTag("authenticator_grid").fetchSemanticsNode().boundsInRoot
        assertTrue(grid.width > 1100)
        val a = card(false, "a").fetchSemanticsNode().boundsInRoot
        val b = card(false, "b").fetchSemanticsNode().boundsInRoot
        assertEquals(a.top, b.top)
        card(false, "a").performMouseInput { click() }
        waitUntil { f.copies.isNotEmpty() }
        assertTrue(f.copies.single().matches(Regex("[0-9]{6}")))
        assertFalse(f.state.isSecondaryEditorOpen)
        assertNull(f.state.secondaryDetailItemId)
        card(false, "a").performMouseInput { doubleClick() }
        waitForIdle()
        assertFalse(f.state.isSecondaryEditorOpen)
        capture("authenticator-full-grid")
        card(false, "a").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit", useUnmergedTree = true).performClick()
        waitUntil { f.state.isSecondaryEditorOpen }
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        assertEquals("a", f.state.secondaryEditorItemId)
        capture("authenticator-edit-split")
        onNodeWithContentDescription("Back").performClick()
        onNodeWithTag("desktop_master_detail").assertDoesNotExist()
        card(false, "a").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit", useUnmergedTree = true).performClick()
        onNodeWithContentDescription("Save").performClick()
        waitUntil(timeoutMillis = 15_000) { !f.state.isSecondaryEditorOpen && !f.state.editorSaveBusy }
        onNodeWithTag("desktop_master_detail").assertDoesNotExist()
        assertEquals(grid.width, onNodeWithTag("authenticator_grid").fetchSemanticsNode().boundsInRoot.width)
    }

    @Test fun bothPagesDragImmediatelyWithoutSelectionAndPersistAfterRelease() {
        for (notes in listOf(false, true)) fixture(notes) { f ->
            val before = f.fixture.vaultFile.readBytes()
            heldDrag(notes) {
                assertEquals(listOf("a", "b", "c"), f.order())
                assertContentEquals(before, f.fixture.vaultFile.readBytes())
                assertTrue(f.copies.isEmpty(), "Drag must not copy an OTP")
                onRoot().performMouseInput { release() }
            }
            waitUntil(timeoutMillis = 15_000) { f.order() == listOf("b", "a", "c") }
            waitUntil(timeoutMillis = 15_000) { f.persistedOrder() == listOf("b", "a", "c") }
            assertEquals(listOf("b", "a", "c"), f.coldOrder())
            assertFalse(f.state.isSecondaryEditorOpen)
            assertNull(f.state.secondaryDetailItemId)
            assertTrue(f.copies.isEmpty())
            capture(if (notes) "notes-reordered" else "authenticator-reordered")
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun cancelAndBackgroundDiscardHeldPreviewWithoutWritingOrOpeningItems() {
        for (notes in listOf(false, true)) for (background in listOf(false, true)) fixture(notes) { f ->
            val before = f.fixture.vaultFile.readBytes()
            heldDrag(notes) {
                if (background) {
                    runOnIdle { f.resumed.value = false }
                    mainClock.advanceTimeByFrame()
                    waitForIdle()
                }
                else runOnUiThread { (this as SkikoComposeUiTest).scene.cancelPointerInput() }
                onRoot().performMouseInput { release() }
            }
            runOnIdle { f.resumed.value = true }
            waitForIdle()
            assertEquals(listOf("a", "b", "c"), f.order(), "notes=$notes background=$background")
            assertContentEquals(before, f.fixture.vaultFile.readBytes())
            assertTrue(f.copies.isEmpty())
            assertNull(f.state.secondaryDetailItemId)
        }
    }

    @Test fun filteringDuringDragRejectsStaleOrderForBothPages() {
        for (notes in listOf(false, true)) for (query in listOf("Alpha", "Beta")) fixture(notes) { f ->
            // Alpha retains the dragged tile; Beta removes it during the gesture.
            // Both must restore all cards when the filter is cleared.
            val before = f.fixture.vaultFile.readBytes()
            heldDrag(notes) {
                runOnIdle { f.state.searchQuery = query }
                onRoot().performMouseInput { release() }
            }
            runOnIdle { f.state.searchQuery = "" }
            waitForIdle()
            assertEquals(listOf("a", "b", "c"), f.order(), "notes=$notes")
            waitUntil(timeoutMillis = 15_000) {
                onAllNodesWithTag(if (notes) "note_card_b" else "authenticator_card_b", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            card(notes, "b").assertIsDisplayed()
            assertContentEquals(before, f.fixture.vaultFile.readBytes())
        }
    }

    @Test fun noteTileReordersFromTitleBodyAndBottomEdgeWithoutParkingOnTarget() =
        verifyWholeNoteDrag(tiles = true)

    @Test fun noteRowReordersFromTitleBodyAndBottomEdgeWithoutParkingOnTarget() =
        verifyWholeNoteDrag(tiles = false)

    private fun verifyWholeNoteDrag(tiles: Boolean) = fixture(true, count = 2) { f ->
        runOnIdle { f.state.updateNoteGridMode(tiles) }
        waitForIdle()
        for ((index, fraction) in listOf(Offset(.22f, .15f), Offset(.26f, .44f), Offset(.96f, .93f)).withIndex()) {
            val firstId = if (index % 2 == 0) "a" else "b"
            val secondId = if (firstId == "a") "b" else "a"
            fun bounds(id: String) = onNode(hasText(if (id == "a") "Alpha" else "Beta") and hasClickAction())
                .fetchSemanticsNode().boundsInRoot
            val a = bounds(firstId)
            val b = bounds(secondId)
            val from = a.topLeft + Offset(a.width * fraction.x, a.height * fraction.y)
            // One continuous ordinary gesture; no pause or extra moves while hovering over the second note.
            onRoot().performMouseInput {
                moveTo(from); press()
                moveTo(from + (b.center - from) * .18f, delayMillis = 12)
                moveTo(b.center, delayMillis = 20)
                release()
            }
            waitForIdle()
            assertEquals(listOf(secondId, firstId), f.order(), "layout tiles=$tiles, start fraction=$fraction")
            waitUntil(timeoutMillis = 15_000) { f.persistedOrder() == f.order() }
            assertNull(f.state.secondaryDetailItemId)
            assertFalse(f.state.isSecondaryEditorOpen)
        }
        assertEquals(listOf("b", "a"), f.coldOrder())
    }

    private fun ComposeUiTest.card(notes: Boolean, id: String) =
        onNodeWithTag(if (notes) "note_card_$id" else "authenticator_card_$id", useUnmergedTree = true)

    private fun ComposeUiTest.heldDrag(notes: Boolean, finish: ComposeUiTest.() -> Unit) {
        val a = card(notes, "a").fetchSemanticsNode().boundsInRoot
        val b = card(notes, "b").fetchSemanticsNode().boundsInRoot
        val from = a.center
        val target = b.center
        val auto = mainClock.autoAdvance
        mainClock.autoAdvance = false
        try {
            onRoot().performMouseInput { moveTo(from); press(); moveBy(Offset(24f, 0f), delayMillis = 16) }
            repeat(3) { mainClock.advanceTimeByFrame(); waitForIdle() }
            onRoot().performMouseInput { moveTo(target, delayMillis = 64) }
            repeat(10) { i ->
                mainClock.advanceTimeByFrame(); waitForIdle()
                if (card(notes, "b").fetchSemanticsNode().boundsInRoot.left >= b.left)
                    onRoot().performMouseInput { moveTo(target + Offset(if (i % 2 == 0) 2f else -2f, 0f), delayMillis = 8) }
            }
            assertTrue(card(notes, "b").fetchSemanticsNode().boundsInRoot.left < b.left, "Second tile must move while pointer is held")
            finish()
        } finally { mainClock.autoAdvance = auto }
        waitForIdle()
    }

    private class Fixture(val fixture: MigrationInteractionFixture, val notes: Boolean) {
        lateinit var state: VaultAppState
        val resumed = mutableStateOf(true)
        val copies = mutableListOf<String>()
        var rejectCopy = false
        val clipboard = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { copies += text }
            override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
                if (!current() || rejectCopy) return false
                copies += text
                return true
            }
            override fun clearOwned() = Unit
            override fun close() = Unit
        }
        fun order() = if (notes) state.noteTileOrder else state.secureItems.sortedBy { it.sortOrder }.map { it.id }
        fun persistedOrder(): List<String> = runBlocking {
            if (notes) fixture.service.getUiPreferences().noteTileOrder else fixture.service.getSecureItems().sortedBy { it.sortOrder }.map { it.id }
        }
        fun coldOrder(): List<String> {
            val cold = fixture.newService()
            try { return runBlocking {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                if (notes) cold.getUiPreferences().noteTileOrder else cold.getSecureItems().sortedBy { it.sortOrder }.map { it.id }
            } } finally { cold.close() }
        }
    }

    private fun fixture(notes: Boolean, count: Int = 3, width: Int = 1180, fontScale: Float = 1f, dark: Boolean = false, longCode: Boolean = false,
        body: ComposeUiTest.(Fixture) -> Unit) = MigrationInteractionFixture().use { storage ->
        runBlocking {
            assertIs<VaultCreateResult.Success>(storage.service.create(MASTER))
            val titles = listOf("Alpha", "Beta", "Gamma", "Studio", "Calendar", "Workbench", "Notebook", "Mail")
            titles.take(count).forEachIndexed { index, title ->
                val id = ('a' + index).toString()
                val item = if (notes) VaultSecureItem(id, VaultSecureItemType.NOTE, title,
                    note = VaultNoteData("Synthetic note body"), sortOrder = index)
                else VaultSecureItem(id, VaultSecureItemType.AUTHENTICATOR, title,
                    authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PX" + ('A' + index), issuer = "Synthetic", accountName = "example",
                        digits = if (longCode && id == "h") 10 else 6), sortOrder = index)
                storage.service.saveSecureItem(item, 1)
            }
            storage.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, language = "en", quickSetupCompleted = true,
                reduceAnimations = true, noteGridMode = true, noteTileOrder = listOf("a", "b", "c").take(count), authenticatorLayoutMode = "LIST"))
            storage.service.lock()
        }
        val f = Fixture(storage, notes)
        runDesktopComposeUiTest(width = width, height = 850) {
            setContent {
                f.state = storage.rememberState()
                LaunchedEffect(f.state.isInitialized) { if (f.state.isInitialized) f.state.unlock(MASTER) }
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme(colorScheme = if (dark) darkColorScheme() else MaterialTheme.colorScheme) {
                    CompositionLocalProvider(LocalAppResumed provides f.resumed.value, LocalSensitiveClipboard provides f.clipboard,
                        LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        if (f.state.isUnlocked) {
                            if (notes) NoteVaultScreen(f.state, Modifier.fillMaxSize())
                            else AuthenticatorVaultScreen(f.state, Modifier.fillMaxSize())
                        }
                    }
                } }
            }
            waitUntil(timeoutMillis = 15_000) { f.state.isInitialized && f.state.isUnlocked }
            runOnIdle { f.state.selectDestination(if (notes) VaultDestination.NOTES else VaultDestination.AUTHENTICATOR) }
            waitForIdle()
            body(f)
        }
    }

    private fun ComposeUiTest.capture(name: String, content: SemanticsNodeInteraction = onRoot()) {
        val bitmap = content.captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val dir = File(System.getProperty("monica.kmp.uiEvidenceDir") ?: "docs/design/20261129-grid-drag/compose").apply { mkdirs() }
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }

    private companion object { const val MASTER = "Synthetic-Tile-Interaction!" }
}
