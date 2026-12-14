package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Production components and independent encrypted storage; all records are synthetic. */
@OptIn(ExperimentalTestApi::class)
class WindowsLocalUsabilityInteractionTest {
    @Test fun viewingScreenshotProtectionSearchResultDoesNotChangeProtectionOrVaultBytes() = withUi {
        runOnIdle { state.selectDestination(VaultDestination.SETTINGS) }
        await(hasText("Search settings…") and hasSetTextAction())
        val original = fixture.vaultFile.readBytes()
        onNode(hasText("Search settings…") and hasSetTextAction()).performTextInput("screenshot")
        val result = onNode(hasText("Screenshot Protection") and hasClickAction() and !isToggleable())
        result.assertIsDisplayed()
        assertFalse(state.settingsDetailVisible)
        assertTrue(state.screenshotProtectionEnabled)
        assertContentEquals(original, fixture.vaultFile.readBytes())
        result.performClick()
        await(hasText("Enabled - Protecting sensitive information"))
        onNode(hasText("Screenshot Protection") and isToggleable()).assertIsDisplayed().assertIsOn()
        assertTrue(state.settingsDetailVisible)
        assertTrue(state.screenshotProtectionEnabled)
        onNode(hasContentDescription("Back") and hasAnyAncestor(hasTestTag("desktop_master_detail"))).performClick()
        waitUntil(5_000) { !state.settingsDetailVisible }
        onNode(hasText("screenshot") and hasSetTextAction()).assertIsDisplayed()
        assertContentEquals(original, fixture.vaultFile.readBytes())
    }

    @Test fun hiddenPasswordSelectionCannotBeFavoritedAndVisibleSelectionStillWorks() = withUi(
        passwords = listOf(password("a", "Visible Alpha"), password("b", "Visible Beta")),
    ) {
        await(hasText("Visible Alpha") and hasClickAction())
        onNode(hasText("Visible Alpha") and hasClickAction()).performTouchInput { longClick() }
        await(hasContentDescription("Exit selection mode"))
        runOnIdle { state.searchQuery = "Visible Beta" }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasContentDescription("Exit selection mode")).fetchSemanticsNodes().isEmpty() }
        onNode(hasText("Visible Beta") and hasClickAction() and !hasSetTextAction()).performTouchInput { longClick() }
        await(hasContentDescription("Favorite"))
        onNodeWithContentDescription("Favorite").performClick()
        waitUntil(timeoutMillis = 15_000) { state.entries.single { it.id == "b" }.isFavorite }
        runBlocking {
            val cold = fixture.newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                assertFalse(cold.getAll().single { it.id == "a" }.isFavorite)
                assertTrue(cold.getAll().single { it.id == "b" }.isFavorite)
            } finally {
                cold.close()
            }
        }
    }

    @Test fun manualCollapsedStackSelectsAndDeselectsAllDisplayedProjects() = withUi(
        passwords = listOf("a", "b").map { id -> password(id, "Manual $id").copy(customFields = listOf(
            VaultCustomField(id = "stack-$id", title = VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE, value = "synthetic-stack"),
        )) },
    ) {
        await(hasText("Manual a") and hasClickAction())
        onNode(hasText("Manual a") and hasClickAction()).performTouchInput { longClick() }
        await(hasText("2 items selected"))
        onNodeWithContentDescription("Favorite").performClick()
        waitUntil(timeoutMillis = 15_000) { state.entries.all { it.isFavorite } }
        onNode(hasText("Manual a") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasContentDescription("Exit selection mode")).fetchSemanticsNodes().isEmpty() }
        assertEquals(2, state.entries.size)
    }

    @Test fun walletCategoryReplacesFavoriteFilterAndReturnRetainsCategory() = withUi(
        secure = listOf(card("a", "Favorite X", true, "x"), card("b", "Plain X", false, "x"), card("c", "Plain uncategorized", false, null)),
        category = VaultCategory("x", "Synthetic category"),
    ) {
        runOnIdle { state.selectDestination(VaultDestination.WALLET) }
        applyFilter("wallet", "quick", "starred")
        onNodeWithText("Plain X").assertDoesNotExist()
        applyFilter("wallet", "folders", "category_x")
        await(hasText("Plain X"))
        onNode(hasText("Plain X") and hasClickAction()).performClick()
        await(hasContentDescription("Back"))
        onNodeWithContentDescription("Back").performClick()
        await(hasText("Plain X"))
        onNodeWithText("Plain uncategorized").assertDoesNotExist()
        applyFilter("wallet", "quick", "uncategorized")
        await(hasText("Plain uncategorized"))
        onNodeWithText("Favorite X").assertDoesNotExist()
    }

    @Test fun noteCategoryAndTagSurviveDetailAndReturn() = withUi(
        secure = listOf(note("a", "Travel note", "x", listOf("travel")), note("b", "Unrelated note", null, emptyList())),
        category = VaultCategory("x", "Synthetic category"),
    ) {
        runOnIdle { state.selectDestination(VaultDestination.NOTES) }
        applyFilter("note", "folders", "category_x")
        applyFilter("note", "quick", "tag_travel")
        await(hasText("Travel note") and hasClickAction())
        onNode(hasText("Travel note") and hasClickAction()).performClick()
        await(hasContentDescription("Back to notes"))
        onNodeWithContentDescription("Back to notes").performClick()
        await(hasText("Travel note"))
        onNodeWithText("Unrelated note").assertDoesNotExist()
        applyFilter("note", "folders", "category_all")
        // All categories must not reset the retained tag.
        onNodeWithText("Unrelated note").assertDoesNotExist()
    }

    @Test fun compactPasswordDetailReturnPreservesScrolledAnchor() = withUi(
        passwords = (0..35).map { index -> password("row-$index", "Synthetic record %02d".format(index)).copy(sortOrder = index) },
    ) {
        await(hasText("Synthetic record 00"))
        test.onNodeWithTag("password_list").performScrollToNode(hasText("Synthetic record 28"))
        val before = test.onNodeWithText("Synthetic record 28").fetchSemanticsNode().boundsInRoot.top
        onNode(hasText("Synthetic record 28") and hasClickAction()).performClick()
        await(hasContentDescription("Back"))
        onNodeWithContentDescription("Back").performClick()
        await(hasTestTag("password_list"))
        test.onNodeWithText("Synthetic record 28").assertIsDisplayed()
        val after = test.onNodeWithText("Synthetic record 28").fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(before - after) < 2f, "Returning restores the actual visible anchor and offset")
    }

    @Test fun passwordAndNoteSearchRemainIndependentThroughRealNavigation() = withUi(
        passwords = listOf(password("a", "Password Alpha"), password("b", "Password Beta")),
        secure = listOf(note("n", "Note Travel", null, emptyList())),
    ) {
        await(hasContentDescription("Search"))
        onNodeWithContentDescription("Search").performClick()
        test.onNode(hasSetTextAction()).performTextInput("Alpha")
        onNodeWithText("Password Beta").assertDoesNotExist()
        test.onNodeWithContentDescription("Notes", useUnmergedTree = true).performClick()
        await(hasText("Note Travel"))
        assertEquals("", state.searchQuery)
        test.onNode(hasContentDescription("Search") or hasContentDescription("Search notes")).performClick()
        test.onNode(hasSetTextAction()).performTextInput("Travel")
        test.onNodeWithContentDescription("Passwords", useUnmergedTree = true).performClick()
        await(hasText("Alpha") and hasSetTextAction())
        onNodeWithText("Password Beta").assertDoesNotExist()
        test.onNodeWithContentDescription("Notes", useUnmergedTree = true).performClick()
        await(hasText("Travel") and hasSetTextAction())
    }

    @Test fun noteListAndGridRestoreTheScrolledAnchorAfterDetailReturn() {
        listOf(false, true).forEach { grid ->
            withUi(secure = (0..35).map { index ->
                note("note-$index", "Synthetic note %02d".format(index), null, emptyList()).copy(sortOrder = index)
            }) {
                runOnIdle { state.selectDestination(VaultDestination.NOTES); state.updateNoteGridMode(grid) }
                waitUntil(timeoutMillis = 15_000) { state.noteGridMode == grid }
                await(hasText("Synthetic note 00"))
                test.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Synthetic note 28"))
                val before = test.onNodeWithText("Synthetic note 28").fetchSemanticsNode().boundsInRoot.top
                onNode(hasText("Synthetic note 28") and hasClickAction()).performClick()
                await(hasContentDescription("Back to notes"))
                onNodeWithContentDescription("Back to notes").performClick()
                await(hasScrollToIndexAction())
                test.onNodeWithText("Synthetic note 28").assertIsDisplayed()
                val after = test.onNodeWithText("Synthetic note 28").fetchSemanticsNode().boundsInRoot.top
                assertTrue(kotlin.math.abs(before - after) < 2f, "Note grid=$grid restores its actual visible anchor and offset")
            }
        }
    }

    private class UiScope(val test: ComposeUiTest, val state: VaultAppState, val fixture: MigrationInteractionFixture)
    private fun withUi(passwords: List<VaultEntry> = emptyList(), secure: List<VaultSecureItem> = emptyList(),
                       category: VaultCategory? = null, block: UiScope.() -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(PASSWORD))
                category?.let { fixture.service.upsertCategory(it) }
                passwords.forEach { fixture.service.upsert(it) }
                secure.forEach { fixture.service.saveSecureItem(it, 1) }
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = 700, height = 1000) {
                lateinit var state: VaultAppState
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
                    MaterialTheme { if (state.isUnlocked) PasswordVaultScreen(state) }
                }
                waitUntil(timeoutMillis = 15_000) { state.isInitialized && state.isUnlocked }
                try { UiScope(this, state, fixture).block() }
                catch (failure: Throwable) { println(onAllNodes(isRoot(), useUnmergedTree = true).printToString()); throw failure }
            }
        }
    }
    private fun UiScope.runOnIdle(action: () -> Unit) = test.runOnIdle(action)
    private fun UiScope.await(matcher: SemanticsMatcher) = test.waitUntil(conditionDescription = matcher.description, timeoutMillis = 15_000) { test.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun UiScope.onNode(matcher: SemanticsMatcher) = test.onNode(matcher)
    private fun UiScope.onNodeWithText(value: String) = test.onNodeWithText(value)
    private fun UiScope.onNodeWithContentDescription(value: String) = test.onNodeWithContentDescription(value)
    private fun UiScope.onAllNodes(matcher: SemanticsMatcher) = test.onAllNodes(matcher)
    private fun UiScope.waitUntil(timeoutMillis: Long, condition: () -> Boolean) = test.waitUntil(timeoutMillis = timeoutMillis, condition = condition)
    private fun UiScope.applyFilter(page: String, section: String, option: String) {
        val prefix = "${page}_filter_"
        await(hasTestTag(prefix + "open"))
        test.onNodeWithTag(prefix + "open").performClick()
        test.onNodeWithTag(prefix + "section_" + section).performClick()
        test.onNodeWithTag(prefix + option).performScrollTo().performClick().assertIsSelected()
        test.onNodeWithTag(prefix + "clear-done").performClick()
        test.waitForIdle()
    }
    private fun password(id: String, title: String) = VaultEntry(id = id, title = title, username = "synthetic", password = "synthetic-password")
    private fun card(id: String, title: String, favorite: Boolean, category: String?) = VaultSecureItem(id, VaultSecureItemType.BANK_CARD, title,
        bankCard = VaultBankCardData("4111111111111111", "Synthetic holder", "12", "2030"), isFavorite = favorite, categoryId = category)
    private fun note(id: String, title: String, category: String?, tags: List<String>) = VaultSecureItem(id, VaultSecureItemType.NOTE, title,
        note = VaultNoteData("Synthetic body", tags = tags), categoryId = category)
    companion object { const val PASSWORD = "Windows-Local-Synthetic-Password!" }
}
