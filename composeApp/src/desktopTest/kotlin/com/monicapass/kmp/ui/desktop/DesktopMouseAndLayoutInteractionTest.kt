package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.MigrationInteractionFixture
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.password.PasswordStackCard
import com.monicapass.kmp.ui.password.authenticatorCardCode
import com.monicapass.kmp.ui.secondary.formatAuthenticatorCode
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.ui.secondary.MigratedNoteList
import com.monicapass.kmp.ui.secondary.NoteVaultScreen
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Real desktop pointer/key events, production components and independent encrypted fixtures. */
@OptIn(ExperimentalTestApi::class)
class DesktopMouseAndLayoutInteractionTest {
    @Test fun realNoteOpensAndReturnsAsAFullPageDocument() = withUi(
        secure = listOf(note("a", "Synthetic pane note")), width = 1180, directNotes = true,
    ) { state, _ ->
        await(hasText("Synthetic pane note") and hasClickAction())
        onNode(hasText("Synthetic pane note") and hasClickAction()).performMouseInput { click() }
        await(hasContentDescription("Back to notes"))
        onNodeWithTag("desktop_master_list").assertDoesNotExist()
        onNodeWithTag("note_detail_title").assertTextEquals("Synthetic pane note")
        onNodeWithContentDescription("Back to notes").performClick()
        waitUntil(timeoutMillis = 15_000) { state.secondaryDetailItemId == null && !state.isSecondaryEditorOpen }
        await(hasText("Synthetic pane note") and hasClickAction())
    }

    @Test fun realWalletDetailPaneResizesAndReturnsThroughCompactNavigation() =
        checkRealPageResizableDetail(VaultDestination.WALLET, wallet("a", "Synthetic pane wallet"))

    @Test fun realAuthenticatorEditorPaneResizesAndReturnsThroughCompactNavigation() =
        checkRealPageResizableDetail(VaultDestination.AUTHENTICATOR, authenticator("a", "Synthetic pane OTP"))

    @Test fun controlAndShiftClicksDoNotAlsoRunThePrimaryClickAndDoubleClickUsesItsOwnAction() = runComposeUiTest {
        val events = mutableListOf<String>()
        setContent {
            Box(Modifier.size(200.dp).testTag("mouse_target").desktopItemClickable(
                onClick = { events += "single" }, onDoubleClick = { events += "double" },
                onModifiedClick = { control, shift -> events += "modified:$control:$shift" }))
        }
        val target = onNodeWithTag("mouse_target")
        target.performMultiModalInput { key { keyDown(Key.CtrlLeft) }; mouse { click() }; key { keyUp(Key.CtrlLeft) } }
        waitForIdle()
        assertEquals(listOf("modified:true:false"), events)
        target.performMultiModalInput { key { keyDown(Key.ShiftLeft) }; mouse { click() }; key { keyUp(Key.ShiftLeft) } }
        waitForIdle()
        assertEquals(listOf("modified:true:false", "modified:false:true"), events)
        target.performMouseInput { doubleClick() }
        waitForIdle()
        assertEquals(listOf("modified:true:false", "modified:false:true", "double"), events)
    }

    @Test fun passwordResultCountAndFilterResetStayVisibleWhileScrolling() = withUi(
        passwords = (1..24).map { index ->
            password("entry-$index", "Example $index").copy(
                website = "https://site-$index.example.invalid",
                username = "user-$index@example.invalid",
                isFavorite = index % 3 != 0,
            )
        },
    ) { state, _ ->
        runOnIdle { state.favoriteOnly = true }
        await(hasText("16 items"))
        onNodeWithTag("password_list_pane").capturePageDesign("password-results-filtered")
        onNodeWithTag("password_list").performScrollToIndex(15)
        onNodeWithText("16 items").assertIsDisplayed()
        onNodeWithText("Clear filters").assertIsDisplayed().performClick()
        await(hasText("24 items"))
        assertFalse(state.favoriteOnly)
    }

    @Test fun compactStackKeepsCodeAndCoverActionsReachableAtLargeFontScale() =
        runDesktopComposeUiTest(width = 280, height = 720) {
            val cover = password("cover", "GitHub").copy(
                username = "private-account", website = "https://github.com", isGroupCover = true,
                hasAuthenticator = true, authenticatorKey = "JBSWY3DPEHPK3PXP",
            )
            val other = password("other", "Secondary").copy(username = "4111 1111 1111 1111")
            val code = formatAuthenticatorCode(checkNotNull(cover.authenticatorCardCode(28L)))
            val prefs = UiCustomizationPreferences(passwordCardShowAuthenticator = true,
                passwordCardHideOtherContentWhenAuthenticator = true)
            var expanded by mutableStateOf(false)
            var opened: String? = null
            var newCover: String? = null
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                        PasswordStackCard(listOf(cover, other), expanded, alwaysExpanded = false,
                            onToggleExpand = { expanded = !expanded }, selectedIds = emptySet(), detailId = null,
                            onSelect = { opened = it }, onLongClick = {}, onFavorite = {}, onCover = { newCover = it },
                            customization = prefs, nowSeconds = 28L, reduceAnimations = true,
                            modifier = Modifier.padding(start = 16.dp, end = 26.dp).testTag("compact_stack"))
                    } }
                }
            }
            onNodeWithText("private-account").assertDoesNotExist()
            onNodeWithText("Secondary").assertDoesNotExist()
            onNodeWithText("GitHub").performClick()
            onNodeWithText(code, useUnmergedTree = true).assertIsDisplayed()
            onNodeWithText("2s", useUnmergedTree = true).assertIsDisplayed()
            onNodeWithText("•••• 1111").assertIsDisplayed()
            onNodeWithText(other.username).assertDoesNotExist()
            onNodeWithTag("compact_stack").capturePageDesign("password-stack-dark-large")
            onAllNodesWithContentDescription("Use as stack cover")[1].assertIsDisplayed().performClick()
            assertEquals("other", newCover)
            onNodeWithText("Secondary", useUnmergedTree = true).performMouseInput { click() }
            runOnIdle { assertEquals("other", opened) }
            onNodeWithText("Collapse").performClick()
            onNodeWithText("Secondary").assertDoesNotExist()
        }

    @Test fun passwordRangeSelectionAndFilteringOnlyFavoriteTheRemainingVisibleProject() = withUi(
        passwords = listOf(password("a", "Record Alpha"), password("b", "Record Beta"), password("c", "Record Gamma")),
    ) { state, fixture ->
        await(hasText("Record Alpha") and hasClickAction())
        modifiedClick(hasText("Record Alpha") and hasClickAction(), Key.CtrlLeft)
        modifiedClick(hasText("Record Gamma") and hasClickAction(), Key.ShiftLeft)
        await(hasText("3 items selected"))
        runOnIdle { state.searchQuery = "Beta" }
        await(hasText("1 items selected"))
        onNodeWithContentDescription("Favorite").performClick()
        waitUntil(timeoutMillis = 15_000) { state.entries.single { it.id == "b" }.isFavorite }
        runBlocking {
            val cold = fixture.newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                assertEquals(setOf("b"), cold.getAll().filter { it.isFavorite }.map { it.id }.toSet())
            } finally { cold.close() }
        }
    }

    @Test fun passwordRightClickDeleteKeepsVaultBytesUntilTheExistingConfirmationIsAccepted() = withUi(
        passwords = listOf(password("a", "Context record")),
    ) { state, fixture ->
        await(hasText("Context record") and hasClickAction())
        val original = fixture.vaultFile.readBytes()
        onNode(hasText("Context record") and hasClickAction()).performMouseInput { click(button = MouseButton.Secondary) }
        await(hasText("Delete") and hasAnyAncestor(isPopup()))
        onNode(hasText("Delete") and hasAnyAncestor(isPopup())).performClick()
        await(hasText("Cancel") and hasClickAction())
        assertFalse(state.entries.single().isDeleted)
        assertContentEquals(original, fixture.vaultFile.readBytes())
        onNode(hasText("Cancel") and hasClickAction()).performClick()
        assertFalse(state.entries.single().isDeleted)
        assertContentEquals(original, fixture.vaultFile.readBytes())
    }

    @Test fun desktopEditorActivationRespectsEachLocalPageInteraction() {
        val entries = listOf(password("p", "Synthetic password"))
        val items = listOf(note("n", "Synthetic note"), wallet("w", "Synthetic wallet"), authenticator("a", "Synthetic authenticator"))
        listOf(VaultDestination.PASSWORDS to "Synthetic password", VaultDestination.NOTES to "Synthetic note",
            VaultDestination.WALLET to "Synthetic wallet", VaultDestination.AUTHENTICATOR to "Synthetic authenticator").forEach { (destination, title) ->
            withUi(entries, items) { state, _ ->
                runOnIdle { state.selectDestination(destination) }
                await(hasText(title) and hasClickAction())
                // The first click replaces the list. Keep physical coordinates rooted in
                // the stable page rather than resolving the removed row for click two.
                val position = onNode(hasText(title) and hasClickAction()).fetchSemanticsNode().boundsInRoot.center
                onRoot().performMouseInput { doubleClick(position) }
                if (destination == VaultDestination.AUTHENTICATOR) {
                    waitForIdle()
                    assertFalse(state.isSecondaryEditorOpen)
                    onRoot().performMouseInput { click(position, button = MouseButton.Secondary) }
                    onNode(hasText("Edit") and hasAnyAncestor(isPopup())).performClick()
                }
                waitUntil(timeoutMillis = 15_000) { if (destination == VaultDestination.PASSWORDS) state.isAddDialogOpen else state.isSecondaryEditorOpen }
                if (destination == VaultDestination.PASSWORDS) {
                    onNodeWithTag("password_editor_save").assertExists()
                } else assertEquals(items.single { it.title == title }.id, state.secondaryEditorItemId)
            }
        }
    }

    @Test fun noteRightClickFavoriteUsesTheControlAndShiftSelectedVisibleRange() = withUi(
        secure = listOf(note("a", "Note Alpha"), note("b", "Note Beta"), note("c", "Note Gamma")),
    ) { state, _ ->
        runOnIdle { state.selectDestination(VaultDestination.NOTES); state.updateNoteGridMode(false) }
        await(hasText("Note Alpha") and hasClickAction())
        modifiedClick(hasText("Note Alpha") and hasClickAction(), Key.CtrlLeft)
        modifiedClick(hasText("Note Gamma") and hasClickAction(), Key.ShiftLeft)
        onNode(hasText("Note Beta") and hasClickAction()).performMouseInput { click(button = MouseButton.Secondary) }
        await(hasText("Favorite") and hasAnyAncestor(isPopup()))
        onNode(hasText("Favorite") and hasAnyAncestor(isPopup())).performClick()
        waitUntil(timeoutMillis = 15_000) { state.secureItems.all { it.isFavorite } }
        assertFalse(state.isSecondaryEditorOpen)
        assertNull(state.secondaryDetailItemId)
    }

    @Test fun noteGridRangeAfterFilteringNeverReselectsHiddenItems() = withUi(
        secure = listOf(note("a", "Scope keep alpha"), note("b", "Scope hidden"), note("c", "Scope keep gamma")),
        directNotes = true,
    ) { state, fixture ->
        runOnIdle { state.updateNoteGridMode(true) }
        await(hasText("Scope keep alpha") and hasClickAction())
        val original = fixture.vaultFile.readBytes()
        modifiedClick(hasText("Scope keep alpha") and hasClickAction(), Key.CtrlLeft)
        modifiedClick(hasText("Scope keep gamma") and hasClickAction(), Key.ShiftLeft)
        onNode(hasText("Scope keep gamma") and hasClickAction()).performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithTag("desktop_menu_scope").assertTextEquals("3 items selected")
        onNode(hasText("Select item") and hasAnyAncestor(isPopup())).performKeyInput { pressKey(Key.Escape) }
        runOnIdle { state.searchQuery = "keep" }
        onNodeWithText("Scope hidden").assertDoesNotExist()
        modifiedClick(hasText("Scope keep alpha") and hasClickAction(), Key.CtrlLeft)
        modifiedClick(hasText("Scope keep gamma") and hasClickAction(), Key.ShiftLeft)
        onNode(hasText("Scope keep gamma") and hasClickAction()).performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithTag("desktop_menu_scope").assertTextEquals("2 items selected")
        onNode(hasText("Edit") and hasAnyAncestor(isPopup())).assertIsNotEnabled()
        onNode(hasText("Favorite") and hasAnyAncestor(isPopup())).performClick()
        waitUntil(timeoutMillis = 15_000) { state.secureItems.filter { it.isFavorite }.map { it.id }.toSet() == setOf("a", "c") }
        assertFalse(state.isSecondaryEditorOpen)
        assertNull(state.secondaryDetailItemId)
        assertFalse(original.contentEquals(fixture.vaultFile.readBytes()))
        runBlocking {
            val cold = fixture.newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                assertEquals(setOf("a", "c"), cold.getSecureItems().filter { it.isFavorite }.map { it.id }.toSet())
            } finally { cold.close() }
        }
    }

    @Test fun authenticatorModifiedMouseSelectionDoesNotOpenDetailsAndSelectsVisibleRange() = withUi(
        secure = listOf(authenticator("a", "OTP Alpha"), authenticator("b", "OTP Beta"), authenticator("c", "OTP Gamma")),
    ) { state, _ ->
        runOnIdle { state.selectDestination(VaultDestination.AUTHENTICATOR) }
        await(hasTestTag("authenticator_card_a"))
        modifiedClick(hasTestTag("authenticator_card_a"), Key.CtrlLeft)
        modifiedClick(hasTestTag("authenticator_card_c"), Key.ShiftLeft)
        onNodeWithTag("authenticator_selection_count").assertTextEquals("3 items selected")
        assertFalse(state.isSecondaryEditorOpen)
        assertNull(state.secondaryDetailItemId)
        onNodeWithTag("authenticator_selection_favorite").performClick()
        waitUntil(timeoutMillis = 15_000) { state.secureItems.all { it.isFavorite } }
    }

    @Test fun noteGridUsesWideSpaceAndOpensTheDocumentWithoutTheList() = withUi(
        secure = (0..5).map { note("n$it", "Grid note $it") }, width = 1180, directNotes = true,
    ) { state, _ ->
        runOnIdle { state.updateNoteGridMode(true) }
        await(hasText("Grid note 3"))
        val tops = (0..3).map { onNodeWithText("Grid note $it").fetchSemanticsNode().boundsInRoot.top }
        assertTrue(tops.max() - tops.min() < 2f, "Wide grid must lay out four cards in the first row")
        onNode(hasText("Grid note 0") and hasClickAction()).performClick()
        await(hasContentDescription("Back to notes"))
        onNodeWithText("Grid note 1").assertDoesNotExist()
        onNodeWithTag("desktop_master_list").assertDoesNotExist()
        assertEquals("n0", state.secondaryDetailItemId)
        onNodeWithContentDescription("Back to notes").performClick()
        waitUntil(timeoutMillis = 15_000) { state.secondaryDetailItemId == null }
        onNodeWithText("Grid note 3").assertIsDisplayed()
    }

    @Test fun desktopNoteCardReordersWithoutWaitingForALongPress() = withUi(
        secure = listOf(note("a", "Drag Alpha"), note("b", "Drag Beta"), note("c", "Drag Gamma")), width = 1180, directNotes = true,
    ) { state, fixture ->
        runOnIdle { state.updateNoteGridMode(true) }
        await(hasText("Drag Alpha") and hasClickAction())
        val start = onNodeWithTag("note_card_a").fetchSemanticsNode().boundsInRoot.center
        val target = onNodeWithTag("note_card_b").fetchSemanticsNode().boundsInRoot.center
        val betaBefore = onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.left
        val orderBefore = state.noteTileOrder.toList()
        val notesRoot = onNode(isRoot() and hasAnyDescendant(hasTestTag("desktop_mouse_main_content")))
        val autoAdvance = mainClock.autoAdvance
        mainClock.autoAdvance = false
        val startedAt = mainClock.currentTime
        // The first move crosses touch slop and starts the reorder library's coroutine.
        // Give that start a frame before moving the item; releasing in the same input batch
        // can otherwise precede both onDragStart and the queued onMove callback.
        // Automatic idling can advance tooltip timers, which is unrelated to this short
        // pointer gesture. Advance a bounded number of frames while the mouse stays held.
        try {
            val betaWhileDragging = dragNoteToSecondSlotWhileHeld(notesRoot, start, target, betaBefore)
            assertTrue(betaWhileDragging < betaBefore, "The second card must visibly move to the first slot while held: $betaBefore -> $betaWhileDragging")
            assertEquals(orderBefore, state.noteTileOrder, "The order must not be committed before the drop")
            notesRoot.performMouseInput { release() }
            assertTrue(mainClock.currentTime - startedAt < 500, "The explicit handle must reorder without waiting for a long press")
        } finally { mainClock.autoAdvance = autoAdvance }
        waitUntil(timeoutMillis = 15_000) { state.noteTileOrder.take(2) == listOf("b", "a") }
        assertEquals(listOf("b", "a", "c"), state.noteTileOrder)
        waitUntil(timeoutMillis = 15_000) { runBlocking { fixture.service.getUiPreferences().noteTileOrder == listOf("b", "a", "c") } }
        runBlocking {
            val cold = fixture.newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                assertEquals(listOf("b", "a", "c"), cold.getUiPreferences().noteTileOrder)
                assertEquals(setOf("a", "b", "c"), cold.getSecureItems().map { it.id }.toSet())
            } finally { cold.close() }
        }
    }

    @Test fun changingVisibleNotesDuringAnActiveCardDragDiscardsThePendingOrder() = withUi(
        secure = listOf(note("a", "Drag Alpha"), note("b", "Drag Beta"), note("c", "Drag Gamma")), width = 1180, directNotes = true,
    ) { state, fixture ->
        runOnIdle { state.updateNoteGridMode(true) }
        await(hasText("Drag Alpha") and hasClickAction())
        val start = onNodeWithTag("note_card_a").fetchSemanticsNode().boundsInRoot.center
        val target = onNodeWithTag("note_card_b").fetchSemanticsNode().boundsInRoot.center
        val betaBefore = onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.left
        val orderBefore = state.noteTileOrder.toList()
        val notesRoot = onNode(isRoot() and hasAnyDescendant(hasTestTag("desktop_mouse_main_content")))
        val autoAdvance = mainClock.autoAdvance
        mainClock.autoAdvance = false
        val startedAt = mainClock.currentTime
        try {
            assertTrue(dragNoteToSecondSlotWhileHeld(notesRoot, start, target, betaBefore) < betaBefore)
            runOnIdle { state.searchQuery = "Alpha" }
            mainClock.advanceTimeByFrame()
            notesRoot.performMouseInput { release() }
            assertTrue(mainClock.currentTime - startedAt < 500, "Filter invalidation must be checked during the same short drag")
        } finally { mainClock.autoAdvance = autoAdvance }
        waitForIdle()
        assertEquals(orderBefore, state.noteTileOrder)
        runOnIdle { state.searchQuery = "" }
        await(hasText("Drag Gamma"))
        assertEquals(orderBefore, state.noteTileOrder)
        assertEquals(orderBefore, runBlocking { fixture.service.getUiPreferences().noteTileOrder })
    }

    @Test fun nativeDesktopScrollbarsDragBothListAndGridDeepIntoLargeCollections() {
        listOf(false, true).forEach { grid ->
            runDesktopComposeUiTest(width = 600, height = 600) {
                var index = 0
                setContent {
                    MaterialTheme {
                        val listState = rememberLazyListState()
                        val gridState = rememberLazyGridState()
                        val currentIndex = if (grid) gridState.firstVisibleItemIndex else listState.firstVisibleItemIndex
                        SideEffect { index = currentIndex }
                        Box(Modifier.fillMaxSize()) {
                            if (grid) {
                                LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), state = gridState) {
                                    items(200) { Text("Grid record $it", Modifier.height(72.dp)) }
                                }
                                DesktopGridScrollbar(gridState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                            } else {
                                LazyColumn(Modifier.fillMaxSize(), state = listState) { items(200) { Text("List record $it", Modifier.height(72.dp)) } }
                                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                            }
                        }
                    }
                }
                val bar = onNodeWithTag(if (grid) "desktop_grid_scrollbar" else "desktop_list_scrollbar")
                bar.performMouseInput { moveTo(Offset(centerX, 6f)); press(); moveTo(Offset(centerX, height * .75f), delayMillis = 200); release() }
                waitUntil(timeoutMillis = 5_000) { index > 50 }
                assertTrue(index > 50, "Dragging the actual thumb must scroll beyond record 50")
            }
        }
    }

    @Test fun splitTracksAllMouseEventsBetweenFramesAndReversesAtTheLimit() = runDesktopComposeUiTest(width = 1000, height = 600) {
        setContent {
            MaterialTheme {
                DesktopMasterDetail(list = {}, detail = {}, preferredListWidth = 340.dp)
            }
        }
        val handle = onNodeWithTag("desktop_split_handle")
        val list = onNodeWithTag("desktop_master_list")
        list.assertWidthIsEqualTo(340.dp)
        handle.performMouseInput {
            moveTo(center)
            press()
            repeat(12) { moveBy(Offset(10f, 0f), delayMillis = 1) }
            release()
        }
        val width = list.getUnclippedBoundsInRoot().right
        assertTrue(width in 450.dp..460.dp, "Lost mouse deltas, width=$width")
        handle.performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(250f, 0f))
            moveBy(Offset(-40f, 0f))
            release()
        }
        list.assertWidthIsEqualTo(580.dp)
    }

    @Test fun desktopSplitPointerDragResizesAndKeepsMinimumDetailSpace() = runDesktopComposeUiTest(width = 1000, height = 600) {
        val width = mutableStateOf(340.dp)
        setContent {
            MaterialTheme { Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(width.value).fillMaxHeight().testTag("split_list"))
                DesktopSplitHandle(width.value, 1000.dp, { width.value = it })
                Box(Modifier.weight(1f).fillMaxHeight().testTag("split_detail"))
            } }
        }
        onNodeWithTag("desktop_split_handle").performMouseInput { moveTo(center); press(); moveBy(Offset(160f, 0f), delayMillis = 200); release() }
        waitForIdle()
        assertTrue(width.value > 340.dp)
        val detail = onNodeWithTag("split_detail").fetchSemanticsNode().boundsInRoot.width
        assertTrue(detail >= 360f)
        onNodeWithTag("desktop_split_handle").performMouseInput { moveTo(center); press(); moveBy(Offset(400f, 0f), delayMillis = 200); release() }
        waitForIdle()
        assertEquals(620.dp, width.value)
    }

    private fun ComposeUiTest.modifiedClick(matcher: SemanticsMatcher, pressedKey: Key) {
        onNode(matcher).performMultiModalInput { key { keyDown(pressedKey) }; mouse { click() }; key { keyUp(pressedKey) } }
        waitForIdle()
    }
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun checkRealPageResizableDetail(destination: VaultDestination, item: VaultSecureItem) {
        val contentWidth = mutableStateOf(1100.dp)
        withUi(secure = listOf(item), directDestination = destination, contentWidth = contentWidth) { state, fixture ->
            runOnIdle { state.selectDestination(destination) }
            val original = fixture.vaultFile.readBytes()
            fun openActualDetail() {
                if (destination == VaultDestination.AUTHENTICATOR) {
                    await(hasTestTag("authenticator_card_${item.id}"))
                    onNodeWithTag("authenticator_card_${item.id}").performMouseInput { click(button = MouseButton.Secondary) }
                    await(hasText("Edit") and hasAnyAncestor(isPopup()))
                    onNode(hasText("Edit") and hasAnyAncestor(isPopup())).performClick()
                } else {
                    await(hasText(item.title) and hasClickAction())
                    onNode(hasText(item.title) and hasClickAction()).performClick()
                }
                waitUntil(timeoutMillis = 15_000) { (if (destination == VaultDestination.AUTHENTICATOR) state.secondaryEditorItemId else state.secondaryDetailItemId) == item.id }
                await(hasTestTag("desktop_split_handle"))
                waitForIdle()
            }
            openActualDetail()
            val before = onNodeWithTag("desktop_master_list").fetchSemanticsNode().boundsInRoot.width
            onNodeWithTag("desktop_split_handle").performMouseInput {
                moveTo(center); press(); moveBy(Offset(120f, 0f), delayMillis = 160); release()
            }
            waitForIdle()
            val resized = onNodeWithTag("desktop_master_list").fetchSemanticsNode().boundsInRoot.width
            assertTrue(resized > before + 40f, "$destination list must resize through its real split handle")
            assertTrue(onNodeWithTag("desktop_master_detail").fetchSemanticsNode().boundsInRoot.width >= 360f)
            assertEquals(item.id, if (destination == VaultDestination.AUTHENTICATOR) state.secondaryEditorItemId else state.secondaryDetailItemId)
            runOnIdle { contentWidth.value = if (destination == VaultDestination.AUTHENTICATOR) 840.dp else 900.dp }
            waitForIdle()
            onNodeWithTag("desktop_split_handle").assertIsDisplayed()
            val limitedWidth = onNodeWithTag("desktop_master_list").fetchSemanticsNode().boundsInRoot.width
            assertTrue(limitedWidth in 280f..620f)
            assertTrue(onNodeWithTag("desktop_master_detail").fetchSemanticsNode().boundsInRoot.width >= 360f,
                "The real pane must reserve 360px for detail plus its 10px handle at the wide threshold")
            runOnIdle { contentWidth.value = 700.dp }
            waitForIdle()
            onNodeWithTag("desktop_split_handle").assertDoesNotExist()
            onNodeWithTag("desktop_master_list").assertDoesNotExist()
            onNodeWithTag("desktop_master_detail").assertIsDisplayed()
            assertEquals(item.id, if (destination == VaultDestination.AUTHENTICATOR) state.secondaryEditorItemId else state.secondaryDetailItemId)
            onNodeWithContentDescription("Back").performClick()
            waitUntil(timeoutMillis = 15_000) { state.secondaryDetailItemId == null && !state.isSecondaryEditorOpen }
            onNodeWithTag("desktop_split_handle").assertDoesNotExist()
            onNodeWithText(item.title).assertIsDisplayed()
            runOnIdle { contentWidth.value = 1100.dp }
            openActualDetail()
            val restored = onNodeWithTag("desktop_master_list").fetchSemanticsNode().boundsInRoot.width
            assertTrue(kotlin.math.abs(restored - resized) < 2f, "$destination pane width must survive compact/detail navigation")
            assertContentEquals(original, fixture.vaultFile.readBytes())
        }
    }

    private fun ComposeUiTest.dragNoteToSecondSlotWhileHeld(root: SemanticsNodeInteraction, start: Offset,
        target: Offset, betaBefore: Float): Float {
        fun phase() = "baseline=" + onAllNodesWithTag("note_drag_session_active").fetchSemanticsNodes().isNotEmpty() +
            ",library=" + onAllNodesWithTag("note_grid_drag_active").fetchSemanticsNodes().isNotEmpty()
        println("Synthetic note drag stage=before start=$start target=$target betaLeft=$betaBefore ${phase()}")
        root.performMouseInput { moveTo(start); press(); moveBy(Offset(24f, 0f), delayMillis = 16) }
        var warmFrames = 0
        while (warmFrames < 4 && onAllNodesWithTag("note_grid_drag_active").fetchSemanticsNodes().isEmpty()) {
            mainClock.advanceTimeByFrame(); waitForIdle(); warmFrames++
        }
        println("Synthetic note drag stage=slop warmFrames=$warmFrames ${phase()}")
        assertTrue(onAllNodesWithTag("note_grid_drag_active").fetchSemanticsNodes().isNotEmpty(), "The immediate handle must start dragging after crossing slop")
        root.performMouseInput { moveTo(target, delayMillis = 64) }
        mainClock.advanceTimeByFrame(); waitForIdle()
        var betaAfter = onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.left
        var moveFrames = 0
        // Real mice deliver multiple move events. Continue a few pixels around the target
        // while queued collection layout/move work completes, staying below 500ms.
        while (betaAfter >= betaBefore && moveFrames < 12) {
            val nudge = if (moveFrames % 2 == 0) 2f else -2f
            root.performMouseInput { moveTo(target + Offset(nudge, 0f), delayMillis = 8) }
            mainClock.advanceTimeByFrame(); waitForIdle(); moveFrames++
            betaAfter = onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.left
        }
        println("Synthetic note drag stage=target moveFrames=$moveFrames betaLeft=$betaAfter ${phase()}")
        return betaAfter
    }

    private fun withUi(passwords: List<VaultEntry> = emptyList(), secure: List<VaultSecureItem> = emptyList(),
        width: Int = 1180, directNotes: Boolean = false, directDestination: VaultDestination? = null,
        contentWidth: State<Dp>? = null, block: ComposeUiTest.(VaultAppState, MigrationInteractionFixture) -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(PASSWORD))
                passwords.forEach { fixture.service.upsert(it) }
                secure.forEach { fixture.service.saveSecureItem(it, 1) }
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = width, height = 1100) {
                lateinit var state: VaultAppState
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
                    MaterialTheme { Box(Modifier.fillMaxSize().testTag("desktop_mouse_main_content")) {
                        Box(Modifier.then(contentWidth?.let { Modifier.width(it.value) } ?: Modifier.fillMaxWidth()).fillMaxHeight()) {
                            if (state.isUnlocked) when {
                                directNotes || directDestination == VaultDestination.NOTES -> NoteVaultScreen(state)
                                directDestination == VaultDestination.WALLET -> WalletVaultScreen(state)
                                directDestination == VaultDestination.AUTHENTICATOR -> AuthenticatorVaultScreen(state)
                                else -> PasswordVaultScreen(state)
                            }
                        }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { state.isInitialized && state.isUnlocked }
                try { block(state, fixture) }
                catch (failure: Throwable) { println(onAllNodes(isRoot(), useUnmergedTree = true).printToString()); throw failure }
            }
        }
    }
    private fun password(id: String, title: String) = VaultEntry(id, title, "synthetic-account", "synthetic-password").copy(sortOrder = id.first().code)
    private fun note(id: String, title: String) = VaultSecureItem(id, VaultSecureItemType.NOTE, title, note = VaultNoteData("Body of $title"), sortOrder = id.last().code)
    private fun wallet(id: String, title: String) = VaultSecureItem(id, VaultSecureItemType.BANK_CARD, title,
        bankCard = VaultBankCardData("4111111111111111", "Synthetic holder", "12", "2030"))
    private fun authenticator(id: String, title: String) = VaultSecureItem(id, VaultSecureItemType.AUTHENTICATOR, title,
        authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", issuer = "Synthetic", accountName = "account-$id"), sortOrder = id.first().code)
    companion object { const val PASSWORD = "Desktop-Mouse-Layout-Synthetic-Password!" }
}
