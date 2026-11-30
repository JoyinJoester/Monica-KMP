package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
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
    @Test fun authenticatorSearchUsesHalfTheWideBarAndAllOfTheNarrowEditorPane() = fixture(false) { _ ->
        fun openSearch() {
            onNodeWithTag("secondary_search_action").performClick()
            waitForIdle()
            onNodeWithTag("topbar-search-input").assertIsFocused()
        }
        fun pill() = onNodeWithTag("topbar-action-pill", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        fun grid() = onNodeWithTag("authenticator_grid").fetchSemanticsNode().boundsInRoot

        openSearch()
        val wide = grid()
        assertEquals(wide.center.x, pill().left, 1f)
        assertTrue(onNodeWithText("Authenticator").fetchSemanticsNode().boundsInRoot.right < pill().left)
        onNodeWithTag("topbar-search-input").performTextInput("Beta")
        card(false, "b").assertIsDisplayed()
        card(false, "a").assertDoesNotExist()
        capture("authenticator-wide-search", onNode(isRoot() and hasAnyDescendant(hasTestTag("authenticator_grid"))))
        onNodeWithContentDescription("Close search").performClick()
        card(false, "a").assertIsDisplayed().performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit", useUnmergedTree = true).performClick()
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        openSearch()
        val narrow = grid()
        assertTrue(narrow.width < wide.width / 2)
        assertTrue(pill().width > narrow.width * .85f)
        assertTrue(pill().right <= narrow.right)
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
        val clipboard = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { copies += text }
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

    private fun fixture(notes: Boolean, count: Int = 3, body: ComposeUiTest.(Fixture) -> Unit) = MigrationInteractionFixture().use { storage ->
        runBlocking {
            assertIs<VaultCreateResult.Success>(storage.service.create(MASTER))
            listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma").take(count).forEachIndexed { index, (id, title) ->
                val item = if (notes) VaultSecureItem(id, VaultSecureItemType.NOTE, title,
                    note = VaultNoteData("Synthetic note body"), sortOrder = index)
                else VaultSecureItem(id, VaultSecureItemType.AUTHENTICATOR, title,
                    authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", issuer = "Synthetic", accountName = "example"), sortOrder = index)
                storage.service.saveSecureItem(item, 1)
            }
            storage.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, language = "en", quickSetupCompleted = true,
                reduceAnimations = true, noteGridMode = true, noteTileOrder = listOf("a", "b", "c").take(count), authenticatorLayoutMode = "LIST"))
            storage.service.lock()
        }
        val f = Fixture(storage, notes)
        runDesktopComposeUiTest(width = 1180, height = 850) {
            setContent {
                f.state = storage.rememberState()
                LaunchedEffect(f.state.isInitialized) { if (f.state.isInitialized) f.state.unlock(MASTER) }
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
                    CompositionLocalProvider(LocalAppResumed provides f.resumed.value, LocalSensitiveClipboard provides f.clipboard) {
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
