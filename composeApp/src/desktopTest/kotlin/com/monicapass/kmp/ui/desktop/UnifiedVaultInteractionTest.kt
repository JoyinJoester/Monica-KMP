@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.ui.password.LocalApiKeyLauncher
import java.net.URI
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.send.*
import com.monicapass.kmp.vault.*
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class UnifiedVaultInteractionTest {
    @Test fun chineseTitlesShowUnderPinyinInitialsAfterFiltering() = withUi(chineseTitles = true) { app, _ ->
        runOnIdle {
            app.unifiedVaultQuery = "示例"
            app.selectDestination(VaultDestination.VAULT_V2)
        }
        val list = hasAnyAncestor(hasTestTag("unified-vault-list"))
        val first = hasText("蒋 示例") and list
        val second = hasText("汪 示例") and list
        waitUntil(timeoutMillis = 15_000) { onAllNodes(first).fetchSemanticsNodes().isNotEmpty() }
        onNode(first).assertIsDisplayed()
        onNode(second).assertIsDisplayed()
        onNode(hasText("J") and list).assertIsDisplayed()
        onNode(hasText("W") and list).assertIsDisplayed()
        onNode(hasText("蒋") and list).assertDoesNotExist()
        onNode(hasText("汪") and list).assertDoesNotExist()
        capture("pinyin-initials")
        runOnIdle { app.unifiedVaultQuery = "jsl" }
        onNode(first).assertIsDisplayed()
        onNode(second).assertDoesNotExist()
    }

    @Test fun desktopFilterSearchAndSelectionRolesKeepAggregateConditionsIndependent() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.favoriteOnly = true }
        onNodeWithTag("vault-filter-open").performClick()
        onNodeWithTag("vault-filter-menu-sections").assertIsDisplayed()
        onNodeWithTag("vault-filter-menu-columns").assertDoesNotExist()
        onNodeWithTag("vault-new-category").assertDoesNotExist()
        onNodeWithTag("vault-edit-categories").assertDoesNotExist()
        val favBounds = onNodeWithTag("vault-menu-quick-FAVORITE").getUnclippedBoundsInRoot()
        val uncBounds = onNodeWithTag("vault-menu-quick-UNCATEGORIZED").getUnclippedBoundsInRoot()
        assertEquals(favBounds.top, uncBounds.top, "Desktop quick chips must share the available row instead of collapsing into a narrow strip")
        assertTrue(favBounds.right <= uncBounds.left)
        onNodeWithTag("vault-menu-quick-FAVORITE")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).performClick().assertIsOn()
        onNodeWithTag("vault-kind-PASSWORD")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).performClick()
        onNodeWithTag("vault-filter-section-folders").performClick()
        onNodeWithTag("vault-new-category").assertIsDisplayed()
        onNodeWithTag("vault-category-work-more").assertIsDisplayed()
        val search = onNodeWithTag("vault-filter-menu-search")
        search.performTextInput("wOrK")
        onNodeWithTag("vault-category-all").assertDoesNotExist()
        onNodeWithTag("vault-category-work").assertIsDisplayed().performClick().assertIsSelected()
        onNodeWithTag("vault-category-work").performClick().assertIsSelected()
        search.performTextReplacement("missing folder")
        onNodeWithText("No results found").assertIsDisplayed()
        assertEquals("work", app.vaultV2Preferences.categoryId)
        onNodeWithTag("vault-filter-menu-search-clear").performClick()
        onNodeWithTag("vault-category-work").assertIsSelected()
        onNodeWithTag("vault-filter-section-databases").assertDoesNotExist()
        assertNull(app.unifiedVaultSource)
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE); app.updateThemeMode(VaultThemeMode.DARK) }
        capture("desktop-search-dark-zh", "vault-filter-menu")
        onNodeWithTag("vault-filter-section-quick").performClick()
        onNodeWithTag("vault-menu-quick-FAVORITE").assertIsOn()
        onNodeWithTag("vault-kind-PASSWORD").assertIsSelected()
        capture("desktop-quick-dark-zh", "vault-filter-menu")
        capture("centered-workspace-dark-zh", scene = true)
        onNodeWithTag("vault-clear-filters").performClick()
        assertNull(app.unifiedVaultSource)
        assertNull(app.vaultV2Preferences.categoryId)
        assertTrue(app.favoriteOnly)
    }

    @Test fun ordinaryWheelScrollsAggregateQuickAndFolderStripsWithoutMovingTheList() = withUi(width = 390, wheelFolders = true) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        val list = onNodeWithTag("unified-vault-list")
        val listBefore = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val filtersBefore = app.vaultV2Preferences
        for (tag in listOf("vault-quick-shortcuts", "vault-folder-shortcuts")) {
            val row = onNodeWithTag(tag)
            fun position() = row.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()
            val before = position()
            row.performMouseInput { moveTo(center); scroll(4f) }
            waitUntil { position() > before }
            assertEquals(listBefore, list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value())
            capture("wheel-$tag")
            row.performMouseInput { scroll(-100f) }
            waitUntil { position() == 0f }
        }
        assertEquals(filtersBefore, app.vaultV2Preferences)
        onNodeWithTag("vault-quick-FAVORITE").assertIsDisplayed().performClick().assertIsSelected()
    }

    @Test fun dockOpensAggregateIndependentOfOtherPageFiltersAndShowsAllKinds() = withUi { app, _ ->
        runOnIdle { app.searchQuery = "no other page matches"; app.favoriteOnly = true; app.selectedCategory = "elsewhere" }
        onNodeWithTag("dock_item_VAULT_V2").performClick()
        onNodeWithTag("unified-vault").assertIsDisplayed()
        listOf("Alpha login", "Bravo note", "Charlie code", "Delta card", "Echo passkey", "Foxtrot WiFi").forEach {
            onNodeWithTag("unified-vault-list").performScrollToNode(hasText(it))
            onNodeWithText(it).assertIsDisplayed()
        }
        onNodeWithText("Deleted login").assertDoesNotExist()
        onNodeWithTag("unified-vault-list").performScrollToIndex(0)
        capture("wide")
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        waitUntil { onAllNodesWithText("全部项目").fetchSemanticsNodes().isNotEmpty() }
        capture("wide-zh")
    }

    @Test fun narrowWindowOpensSpecialLoginAndReturnsWithSearchIntact() = withUi(width = 390, fontScale = 1.5f) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("unified-vault-list").performScrollToIndex(0)
        capture("compact-large")
        onNodeWithTag("compact-navigation-all").performClick()
        onNodeWithTag("compact-navigation-NOTES").performScrollTo().performClick()
        waitUntil { app.currentDestination == VaultDestination.NOTES }
        onNodeWithTag("compact-navigation-all").performClick()
        onNodeWithTag("compact-navigation-VAULT_V2").performScrollTo().performClick()
        waitUntil { app.currentDestination == VaultDestination.VAULT_V2 }
        runOnIdle { app.unifiedVaultQuery = "Foxtrot" }
        onNodeWithText("Foxtrot WiFi").performClick()
        waitUntil { app.currentDestination == VaultDestination.PASSWORDS && app.selectedEntryId == "wifi" }
        onNodeWithTag("return-to-unified-vault").assertIsDisplayed().performClick()
        onNodeWithTag("unified-vault").assertIsDisplayed()
        assertEquals("Foxtrot", app.unifiedVaultQuery)
        onNodeWithText("Foxtrot WiFi").assertIsDisplayed()
        onNodeWithText("Alpha login").assertDoesNotExist()
    }

    @Test fun folderAndKindFiltersSurviveDetailReturnAndResize() = withUi { app, width ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("vault-folder-work").performClick()
        onNodeWithTag("vault-folder-work").assertIsSelected()
        onNodeWithText("Alpha login").assertIsDisplayed()
        onNodeWithText("Bravo note").assertIsDisplayed()
        runOnIdle { app.updateVaultV2Preferences(app.vaultV2Preferences.copy(filter = "NOTE")); width.value = 620 }
        onNodeWithText("Alpha login").assertDoesNotExist()
        onNodeWithText("Bravo note").performClick()
        waitUntil { app.secondaryDetailItemId == "note" }
        onNodeWithTag("return-to-unified-vault").performClick()
        assertEquals("work", app.vaultV2Preferences.categoryId)
        assertEquals("NOTE", app.vaultV2Preferences.filter)
        onNodeWithText("Bravo note").assertIsDisplayed()
        runOnIdle { width.value = 1180 }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNodeWithTag("vault-folder-work").performClick().assertIsNotSelected()
        assertNull(app.vaultV2Preferences.categoryId)
    }

    @Test fun authenticatorWalletAndPasskeyOpenTheirOriginalDetailsAndLockRevokesOverview() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.unifiedVaultQuery = "Charlie" }
        onNodeWithTag("vault-inline-otp", useUnmergedTree = true).assertIsDisplayed()
        runOnIdle { app.updateUiCustomizationPreferences(app.uiCustomizationPreferences.copy(authenticatorCardHideCodeByDefault = true)) }
        onNodeWithTag("vault-inline-otp", useUnmergedTree = true).assertTextEquals("••• •••")
        onNodeWithTag("vault-otp-copy").assertIsDisplayed().performClick()
        assertEquals(VaultDestination.VAULT_V2, app.currentDestination)
        onNodeWithTag("vault-inline-otp", useUnmergedTree = true).assertTextEquals("••• •••")
        for ((title, target) in listOf("Charlie code" to VaultDestination.AUTHENTICATOR, "Delta card" to VaultDestination.WALLET, "Echo passkey" to VaultDestination.PASSKEY)) {
            runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.unifiedVaultQuery = title }
            onNode(hasText(title) and hasAnyAncestor(hasTestTag("unified-vault-list"))).performClick()
            waitUntil { app.currentDestination == target }
            assertFalse(app.isSecondaryEditorOpen)
            onNodeWithTag("return-to-unified-vault").performClick()
            onNodeWithTag("unified-vault").assertIsDisplayed()
        }
        runOnIdle { app.lock() }
        onNodeWithTag("unified-vault").assertDoesNotExist()
        assertEquals("", app.unifiedVaultQuery)
        assertFalse(app.returnToUnifiedVault)
    }

    @Test fun pinnedSearchAndCreateMenuKeepLocalAndExternalTargetsDistinct() = withUi(withSourceTile = true) { app, _ ->
        val tile = app.providers.sourceTiles().single()
        runOnIdle {
            app.selectPasswordDatabase(tile.key, PasswordSourceFilter.KEEPASS)
            app.selectDestination(VaultDestination.VAULT_V2)
        }
        onNodeWithTag("workspace-status-host").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        onNodeWithTag("topbar-search-input").assertIsFocused().performTextInput("Bravo")
        onNodeWithText("Bravo note").assertIsDisplayed()
        onNodeWithText("Alpha login").assertDoesNotExist()
        onNodeWithTag("vault-search-clear", useUnmergedTree = true).performClick()
        onNodeWithTag("topbar-search-input").assertIsFocused().performTextInput("Alpha")
        onNodeWithTag("topbar-search-input").performKeyInput { pressKey(Key.Escape) }
        assertEquals("", app.unifiedVaultQuery)
        onNodeWithText("Bravo note").assertIsDisplayed()
        onNodeWithTag("topbar-search-input").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.N) } }
        listOf("NOTE", "AUTHENTICATOR", "WALLET").forEach { onNodeWithTag("vault-create-$it").assertIsDisplayed() }
        onNodeWithTag("vault-create-PASSWORD").performClick()
        onNodeWithText("Open Synthetic external vault").assertIsDisplayed()
        assertEquals(tile.key, app.selectedPasswordSourceKey)
        onNodeWithTag("vault-create-local").performClick()
        waitUntil { app.isAddDialogOpen }
        assertNull(app.selectedPasswordSourceKey)
        onNode(hasText("Title *") and hasSetTextAction()).assertExists()
    }

    @Test fun emptyDetailCreatesALocalNote() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("vault-empty-new").performClick()
        onNodeWithTag("vault-create-NOTE").performClick()
        waitUntil { app.currentDestination == VaultDestination.NOTES && app.isSecondaryEditorOpen }
        assertEquals("local", app.secondarySourceKey(VaultDestination.NOTES))
    }

    @Test fun compactToolbarSeparatesSearchAndCreationFromListFilters() = withUi(width = 390) { app, size ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.updateLanguage(VaultLanguage.CHINESE) }
        waitForIdle()
        val toolbar = onNodeWithTag("vault-toolbar").getUnclippedBoundsInRoot()
        val quick = onNodeWithTag("vault-quick-shortcuts").getUnclippedBoundsInRoot()
        val folders = onNodeWithTag("vault-folder-shortcuts").getUnclippedBoundsInRoot()
        val list = onNodeWithTag("unified-vault-list").getUnclippedBoundsInRoot()
        assertTrue(toolbar.bottom <= quick.top && quick.bottom <= folders.top && folders.bottom <= list.top)
        val search = onNodeWithTag("topbar-search-input").getUnclippedBoundsInRoot()
        val create = onNodeWithTag("vault-new").getUnclippedBoundsInRoot()
        val filter = onNodeWithTag("vault-filter-open").getUnclippedBoundsInRoot()
        assertTrue(search.right <= create.left && search.right - search.left >= 200.dp)
        assertTrue(filter.top >= toolbar.bottom && filter.left >= quick.right)
        listOf("vault-filter-open", "topbar-search-input", "vault-new", "vault-more-open").forEach { onNodeWithTag(it).assertIsDisplayed() }
        onNodeWithTag("workspace-status-compact").assertDoesNotExist()
        onNodeWithTag("workspace-status-wide").assertDoesNotExist()
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertDoesNotExist()
        capture("compact-zh")
        onNodeWithTag("vault-folder-work").performClick().assertIsSelected()
        onNodeWithTag("vault-folder-work").performClick().assertIsNotSelected()
        assertEquals(VaultDestination.VAULT_V2, app.currentDestination)
        assertNull(app.vaultV2Preferences.categoryId)
        runOnIdle { size.value = 1180 }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNodeWithTag("workspace-status-compact").assertDoesNotExist()
    }

    @Test fun filterButtonAndShortcutsShareOnlyAggregateState() = withUi(width = 390) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.favoriteOnly = true; app.searchQuery = "untouched" }
        onNodeWithTag("vault-filter-open").performClick()
        listOf("databases", "folders", "quick").forEach { onNodeWithTag("vault-filter-section-$it").assertExists() }
        capture("menu-compact", "vault-filter-menu")
        onNodeWithTag("vault-menu-quick-FAVORITE").performScrollTo().performClick().assertIsSelected()
        onNodeWithTag("vault-filter-section-databases").performClick()
        onNodeWithTag("vault-source-local").performScrollTo().performClick()
        onNodeWithTag("vault-filter-section-folders").performClick()
        onNodeWithTag("vault-category-work").performScrollTo().performClick()
        onNodeWithTag("vault-filter-done").performClick()
        onNodeWithTag("vault-quick-FAVORITE").assertIsSelected()
        onNodeWithText("Alpha login").assertIsDisplayed()
        onNodeWithText("Alpha backup").assertDoesNotExist()
        onNodeWithTag("vault-filter-open").performClick()
        onNodeWithTag("vault-clear-filters").performClick()
        onNodeWithTag("vault-kind-NOTE").performScrollTo().performClick()
        onNodeWithTag("vault-filter-done").performClick()
        onNodeWithTag("vault-quick-NOTE").assertIsSelected()
        onNodeWithText("Bravo note").assertIsDisplayed()
        onNodeWithText("Alpha login").assertDoesNotExist()
        onNodeWithTag("vault-quick-NOTE").performClick().assertIsNotSelected()
        assertEquals("ALL", app.vaultV2Preferences.filter)
        assertTrue(app.favoriteOnly)
        assertEquals("untouched", app.searchQuery)
        onNodeWithTag("vault-more-open").performClick()
        onNodeWithText("Lock vault").assertIsDisplayed()
    }

    @Test fun largeFontMenuKeepsFooterReachableAndLockDisposesIt() = withUi(width = 390, fontScale = 1.5f) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.updateLanguage(VaultLanguage.CHINESE) }
        onNodeWithTag("vault-filter-open").performClick()
        onNodeWithTag("vault-new-category").assertDoesNotExist()
        onNodeWithTag("vault-clear-filters").assertIsDisplayed()
        onNodeWithTag("vault-clear-filters-done").assertIsDisplayed()
        onNodeWithTag("vault-filter-done").assertIsDisplayed()
        onNodeWithTag("vault-kind-PASSKEY").performScrollTo().performClick()
        assertEquals("PASSKEY", app.vaultV2Preferences.filter)
        onNodeWithTag("vault-filter-section-folders").performClick()
        onNodeWithTag("vault-new-category").assertIsDisplayed()
        capture("menu-large-zh", "vault-filter-menu")
        runOnIdle { app.lock() }
        onNodeWithTag("vault-filter-menu").assertDoesNotExist()
        onNodeWithTag("workspace-status-compact").assertDoesNotExist()
    }

    @Test fun categoryEditorInVaultMenuUsesActualCategoryMutation() = withUi(width = 390) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("vault-filter-open").performClick()
        onNodeWithTag("vault-new-category").assertDoesNotExist()
        onNodeWithTag("vault-edit-categories").assertDoesNotExist()
        onNodeWithTag("vault-filter-section-folders").performClick()
        onNodeWithTag("vault-new-category").performClick()
        onNodeWithTag("filter_category_name").performTextInput("Personal")
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10_000) { app.categoryRecords.any { it.name == "Personal" } }
        onNodeWithTag("vault-category-work-more").performScrollTo().performClick()
        onNodeWithText("Rename").performClick()
        assertNull(app.vaultV2Preferences.categoryId)
        onNodeWithTag("filter_category_name").performTextReplacement("personal")
        onNodeWithText("A folder already exists at this path.").assertIsDisplayed()
        onNodeWithTag("filter_category_save").assertIsNotEnabled()
        onNodeWithTag("filter_category_name").performTextReplacement("Office")
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10_000) { app.categoryRecords.any { it.id == "work" && it.name == "Office" } }
        onNodeWithTag("vault-filter-done").performClick()
        onNodeWithTag("vault-folder-work").assertTextEquals("Office")
        assertEquals(4, app.entries.size)
    }

    @Test fun folderActionsKeepSelectionSeparateAndMoveTheWholeBranch() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("vault-filter-open").performClick()
        onNodeWithTag("vault-filter-section-folders").performClick()
        val work = onNodeWithTag("vault-category-work")
        work.performMouseInput { click(button = MouseButton.Secondary) }
        onNode(hasText("New subfolder") and hasAnyAncestor(hasTestTag("desktop_item_context_menu"))).performClick()
        onNodeWithTag("filter_category_name").performTextInput("Sites")
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10000) { app.categoryRecords.any { it.name == "Work/Sites" } }
        val childId = app.categoryRecords.single { it.name == "Work/Sites" }.id
        val child = onNodeWithTag("vault-category-$childId")
        child.assertTextContains("Sites").performClick().assertIsSelected()
        onNodeWithTag("vault-category-work-toggle").performClick()
        child.assertDoesNotExist()
        val search = onNodeWithTag("vault-filter-menu-search")
        search.performTextInput("sites")
        child.assertTextContains("Work/Sites").assertIsSelected()
        search.performTextReplacement("")
        child.assertDoesNotExist()
        onNodeWithTag("vault-category-work-toggle").performClick()
        onNodeWithTag("vault-new-category").performClick()
        onNodeWithTag("filter_category_name").performTextInput("Personal")
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10000) { app.categoryRecords.any { it.name == "Personal" } }
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        search.performMouseInput { moveTo(center) }
        capture("folder-tree", "vault-filter-menu")
        runOnIdle { app.updateLanguage(VaultLanguage.ENGLISH) }
        search.performTextReplacement("Work")
        onNodeWithTag("vault-category-work-more").performClick()
        onNodeWithText("Move Folder").performClick()
        onNodeWithTag("filter_category_save").assertIsNotEnabled()
        onNodeWithTag("folder-target-item-work").assertDoesNotExist()
        onNodeWithTag("folder-target-item-$childId").assertDoesNotExist()
        val personalId = app.categoryRecords.single { it.name == "Personal" }.id
        onNodeWithTag("folder-target-item-$personalId").performClick()
        onNodeWithTag("filter_category_destination").assertTextEquals("Personal/Work")
        capture("move-folder", scene = true)
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10000) { app.categoryRecords.any { it.name == "Personal/Work/Sites" } }
        search.performTextReplacement("")
        child.assertIsSelected()
        runOnIdle { app.createPasswordCategory(app.categoryRecords, "Personal/Archive", {}) }
        waitUntil(timeoutMillis = 10000) { app.categoryRecords.any { it.name == "Personal/Archive" } }
        val archiveId = app.categoryRecords.single { it.name == "Personal/Archive" }.id
        val archive = onNodeWithTag("vault-category-$archiveId")
        val personal = onNodeWithTag("vault-category-$personalId")
        assertTrue(personal.getUnclippedBoundsInRoot().left < work.getUnclippedBoundsInRoot().left)
        assertTrue(work.getUnclippedBoundsInRoot().left < child.getUnclippedBoundsInRoot().left)
        assertEquals(work.getUnclippedBoundsInRoot().left, archive.getUnclippedBoundsInRoot().left)
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        search.performMouseInput { moveTo(center) }
        capture("folder-branches", "vault-filter-menu")
        runOnIdle { app.updateLanguage(VaultLanguage.ENGLISH) }
        onNodeWithTag("vault-category-work-toggle").performClick()
        child.assertDoesNotExist()
        archive.assertIsDisplayed().assertIsNotSelected()
        onNodeWithTag("vault-category-work-toggle").performClick()
        child.assertIsSelected()
        onNodeWithTag("vault-category-work-more").performClick()
        onNodeWithText("Delete").performClick()
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10000) { app.categoryRecords.none { it.id == childId } && app.vaultV2Preferences.categoryId == null }
        onNodeWithTag("vault-category-all").assertIsSelected()
        assertEquals(4, app.entries.size)
    }

    @Test fun detailToolbarStaysClearOfScrolledFieldsAndTheTitleAppearsOnce() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        openAggregateRow("Alpha login")
        val pane = hasTestTag("vault-detail-pane")
        onAllNodes(hasText("Alpha login") and hasAnyAncestor(pane)).assertCountEquals(1)
        onNode(hasText("Work") and hasAnyAncestor(pane)).assertIsDisplayed()
        val list = onNodeWithTag("password_detail_list")
        val toolbar = onNodeWithTag("password-detail-toolbar")
        // Both the first and last visible records must sit above the fixed controls.
        list.performScrollToIndex(0)
        assertTrue(list.getUnclippedBoundsInRoot().bottom <= toolbar.getUnclippedBoundsInRoot().top)
        onNode(hasContentDescription("Edit") and hasAnyAncestor(hasTestTag("password-detail-toolbar"))).assertIsDisplayed()
        runOnIdle { app.updateThemeMode(VaultThemeMode.LIGHT); app.updateLanguage(VaultLanguage.CHINESE) }
        waitUntil { onAllNodesWithText("编辑").fetchSemanticsNodes().isNotEmpty() }
        capture("detail-light-zh")
        list.performTouchInput { swipeUp() }
        assertTrue(list.getUnclippedBoundsInRoot().bottom <= toolbar.getUnclippedBoundsInRoot().top)
    }

    @Test fun switchingRowsPositionsTheNewDetailOnItsFirstFrame() = withUi(reduceAnimations = false) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        openAggregateRow("Alpha login")
        val pane = hasTestTag("vault-detail-pane")
        val originalDetail = onNode(hasText("Alpha login") and hasAnyAncestor(pane))

        for ((title, detailMarker) in listOf(
            "Alpha backup" to hasTestTag("password-detail-toolbar"),
            "Delta card" to hasText("Card Details", ignoreCase = true),
        )) {
            val list = hasTestTag("unified-vault-list")
            onNode(list).performScrollToNode(hasText(title))
            val master = onNode(list).getUnclippedBoundsInRoot()
            try {
                mainClock.autoAdvance = false
                onNode(hasText(title) and hasAnyAncestor(list)).performClick()
                mainClock.advanceTimeByFrame()
                originalDetail.assertDoesNotExist()
                val detail = onNode(detailMarker and hasAnyAncestor(pane))
                detail.assertIsDisplayed()
                val firstFrame = detail.getUnclippedBoundsInRoot()
                mainClock.advanceTimeBy(80)
                assertEquals(firstFrame, detail.getUnclippedBoundsInRoot(), title)
                mainClock.advanceTimeBy(600)
                assertEquals(firstFrame, detail.getUnclippedBoundsInRoot(), title)
                assertEquals(master, onNode(list).getUnclippedBoundsInRoot(), title)
            } finally {
                mainClock.autoAdvance = true
            }
        }
    }

    @Test fun landscapeKeepsAggregateListBesideEveryLocalDetailKind() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("vault-empty-detail").assertIsDisplayed()
        val master = onNodeWithTag("vault-master-pane").getUnclippedBoundsInRoot()
        val detail = onNodeWithTag("vault-detail-pane").getUnclippedBoundsInRoot()
        assertTrue((master.right - master.left) in 280.dp..620.dp && detail.right - detail.left >= 370.dp && master.right <= detail.left)
        val toolbar = onNodeWithTag("vault-toolbar").getUnclippedBoundsInRoot()
        val search = onNodeWithTag("topbar-search-input").getUnclippedBoundsInRoot()
        assertEquals(master.left, toolbar.left)
        assertEquals(detail.right, toolbar.right)
        assertTrue(toolbar.bottom <= master.top && toolbar.bottom <= detail.top)
        assertTrue(search.left < master.right && search.right > detail.left)
        onNodeWithTag("vault-new").assertTextContains("New item")
        capture("landscape-empty")
        for ((title, destination) in listOf("Alpha login" to VaultDestination.PASSWORDS, "Bravo note" to VaultDestination.NOTES,
            "Charlie code" to VaultDestination.AUTHENTICATOR, "Delta card" to VaultDestination.WALLET, "Echo passkey" to VaultDestination.PASSKEY)) {
            openAggregateRow(title)
            waitUntil(timeoutMillis = 10_000) { app.currentDestination == destination }
            onNodeWithTag("vault-master-pane").assertIsDisplayed()
            onNodeWithTag("vault-detail-pane").assertIsDisplayed()
            onNodeWithTag("dock_icon_VAULT_V2").assertIsSelected()
            onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Monica")
            onNodeWithTag("vault-empty-detail").assertDoesNotExist()
            onNode(hasText(title) and hasAnyAncestor(hasTestTag("unified-vault-list"))).assertIsSelected()
            onAllNodesWithTag("desktop_split_handle").assertCountEquals(1)
            if (destination == VaultDestination.WALLET) {
                val detailPane = hasAnyAncestor(hasTestTag("vault-detail-pane"))
                onNode(hasText("**** **** **** 1111") and detailPane, useUnmergedTree = true).assertIsDisplayed()
                onNode(hasText("4111 1111 1111 1111") and detailPane, useUnmergedTree = true).assertDoesNotExist()
            }
            capture("landscape-" + destination.name.lowercase())
        }
        onNodeWithTag("workspace-lock").performClick()
        waitUntil { !app.isUnlocked }
        onNodeWithTag("vault-master-pane").assertDoesNotExist()
        onNodeWithTag("vault-detail-pane").assertDoesNotExist()
    }

    @Test fun aggregateSplitResizesAndNeverAddsNestedListsOnUltrawideWindows() = withUi(width = 1660) { app, size ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        val searchBefore = onNodeWithTag("topbar-search-input").getUnclippedBoundsInRoot()
        val before = onNodeWithTag("vault-master-pane").getUnclippedBoundsInRoot().let { it.right - it.left }
        onNodeWithTag("desktop_split_handle").performMouseInput {
            moveTo(center); press(); moveBy(Offset(140f, 0f), delayMillis = 200); release()
        }
        val after = onNodeWithTag("vault-master-pane").getUnclippedBoundsInRoot().let { it.right - it.left }
        assertTrue(after > before && after <= 620.dp)
        assertEquals(searchBefore, onNodeWithTag("topbar-search-input").getUnclippedBoundsInRoot())
        openAggregateRow("Delta card")
        onAllNodesWithTag("desktop_split_handle").assertCountEquals(1)
        capture("ultrawide-wallet")
        runOnIdle { size.value = 620 }
        onNodeWithTag("vault-master-pane").assertDoesNotExist()
        onNodeWithTag("return-to-unified-vault").performClick()
        onNodeWithTag("unified-vault").assertIsDisplayed()
        runOnIdle { size.value = 1660 }
        assertEquals(after, onNodeWithTag("vault-master-pane").getUnclippedBoundsInRoot().let { it.right - it.left })
        onNodeWithTag("vault-empty-detail").assertIsDisplayed()
        runOnIdle { size.value = 900 }
        onNodeWithTag("desktop_split_handle").performMouseInput {
            moveTo(center); press(); moveBy(Offset(400f, 0f), delayMillis = 200); release()
        }
        val detail = onNodeWithTag("vault-detail-pane").getUnclippedBoundsInRoot()
        assertTrue(detail.right - detail.left >= 370.dp)
    }

    @Test fun aggregatePasswordDraftSurvivesResizeAndCancelledItemSwitch() = withUi { app, size ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        openAggregateRow("Alpha login")
        onNodeWithContentDescription("Edit").performClick()
        onNode(hasText("Title *") and hasSetTextAction()).performTextReplacement("Unsaved aggregate draft")
        waitUntil { app.desktopWorkspace.hasUnsavedChanges }
        runOnIdle { size.value = 620 }
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Unsaved aggregate draft")
        runOnIdle { size.value = 1180 }
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Unsaved aggregate draft")
        openAggregateRow("Bravo note")
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Unsaved aggregate draft")
        assertEquals(VaultDestination.PASSWORDS, app.currentDestination)
        openAggregateRow("Bravo note")
        onNodeWithText("Discard and continue").performClick()
        waitUntil { app.secondaryDetailItemId == "note" }
        assertEquals("Alpha login", app.entries.single { it.id == "login" }.title)
        assertFalse(app.isAddDialogOpen)
        onNodeWithTag("vault-master-pane").assertIsDisplayed()
    }

    @Test fun aggregateSelectionPreservesSearchFolderAndScrollAcrossDetailNavigation() = withUi { app, size ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("unified-vault-list").performScrollToNode(hasText("Foxtrot WiFi"))
        val row = hasText("Foxtrot WiFi") and hasAnyAncestor(hasTestTag("unified-vault-list"))
        val top = onNode(row).getUnclippedBoundsInRoot().top
        val scroll = onNodeWithTag("unified-vault-list").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        onNode(row).performClick()
        assertEquals(top, onNode(row).getUnclippedBoundsInRoot().top)
        runOnIdle { size.value = 620 }
        onNodeWithTag("return-to-unified-vault").performClick()
        capture("scroll-return-compact")
        assertEquals(scroll, onNodeWithTag("unified-vault-list").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value())
        runOnIdle { size.value = 1180 }
        onNode(row).assertIsDisplayed()
        assertEquals(top, onNode(row).getUnclippedBoundsInRoot().top)
        runOnIdle { app.unifiedVaultQuery = "Bravo" }
        onNodeWithTag("vault-folder-work").performClick()
        openAggregateRow("Bravo note")
        assertEquals("Bravo", app.unifiedVaultQuery)
        assertEquals("work", app.vaultV2Preferences.categoryId)
        onNodeWithTag("return-to-unified-vault").performClick()
        assertEquals("Bravo", app.unifiedVaultQuery)
        assertEquals("work", app.vaultV2Preferences.categoryId)
        onNodeWithTag("vault-empty-detail").assertIsDisplayed()
    }

    @Test fun keyboardPageNavigationUsesAggregateDockPositionWhileDetailIsOpen() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        openAggregateRow("Bravo note")
        val destinations = com.monicapass.kmp.ui.navigation.localDestinationItems(app.visibleDestinations)
        val index = destinations.indexOfFirst { it.destination == VaultDestination.VAULT_V2 }
        onNodeWithTag("workspace-status-host").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Tab) } }
        assertEquals(destinations[(index + 1).mod(destinations.size)].destination, app.currentDestination)
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        openAggregateRow("Charlie code")
        onNodeWithTag("workspace-status-host").performKeyInput {
            withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        }
        assertEquals(destinations[(index - 1).mod(destinations.size)].destination, app.currentDestination)
        assertFalse(app.returnToUnifiedVault)
    }

    @Test fun categoryPathTracksTheCurrentCategoryAndAggregateDetailsHaveOneHeading() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        openAggregateRow("Alpha login")
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Work", substring = true)
        onNode(hasText("Work") and hasAnyAncestor(hasTestTag("vault-detail-pane"))).assertExists()
        runOnIdle { app.changePasswordCategory(app.categoryRecords, "work", "Projects", {}) }
        waitUntil(timeoutMillis = 15_000) { app.categoryRecords.any { it.id == "work" && it.name == "Projects" } }
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Projects", substring = true)
        onNode(hasText("Projects") and hasAnyAncestor(hasTestTag("vault-detail-pane"))).assertExists()
        capture("refined-category-path")
        onNodeWithTag("return-to-unified-vault").performClick()
        openAggregateRow("Charlie code")
        onAllNodes(hasText("Charlie code") and hasAnyAncestor(hasTestTag("vault-detail-pane"))).assertCountEquals(1)
        onAllNodesWithContentDescription("Back").assertCountEquals(0)
        onNodeWithTag("return-to-unified-vault").assertIsDisplayed()
        onNodeWithContentDescription("Edit").assertIsDisplayed().performClick()
        waitUntil { app.isSecondaryEditorOpen }
        onNodeWithTag("return-to-unified-vault").performClick()
        waitUntil { app.currentDestination == VaultDestination.VAULT_V2 }
        openAggregateRow("Alpha backup")
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Uncategorized", substring = true)
        onNodeWithTag("return-to-unified-vault").performClick()
        openAggregateRow("Echo passkey")
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Echo passkey", substring = true)
        onNodeWithContentDescription("Edit remark").assertIsDisplayed()
    }

    private fun ComposeUiTest.openAggregateRow(title: String) {
        onNodeWithTag("unified-vault-list").performScrollToNode(hasText(title))
        onNode(hasText(title) and hasAnyAncestor(hasTestTag("unified-vault-list"))).performClick()
    }

    @Test fun aggregateSourceTileAndSettingsKeepDirtyEditorUntilConfirmed() = withUi(withSourceTile = true) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        openAggregateRow("Alpha login")
        onNodeWithContentDescription("Edit").performClick()
        onNode(hasText("Title *") and hasSetTextAction()).performTextReplacement("Draft before source change")
        waitUntil { app.desktopWorkspace.hasUnsavedChanges }
        onNodeWithTag("vault-more-open").performClick()
        onNodeWithText("Open databases & backup").performClick()
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(VaultDestination.PASSWORDS, app.currentDestination)
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Draft before source change")
        onNodeWithTag("unified-vault-list").performScrollToIndex(0)
        onNode(hasText("Synthetic external vault") and hasAnyAncestor(hasTestTag("unified-vault-list"))).assertDoesNotExist()
        onNodeWithTag("sidebar-database").performClick()
        capture("database-menu", scene = true)
        onNodeWithTag("sidebar-source-keepass:synthetic").performClick()
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        assertFalse(app.providers.visible)
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Draft before source change")
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-keepass:synthetic").performClick()
        onNodeWithText("Discard and continue").performClick()
        onNode(hasText("KeePass") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        assertFalse(app.providers.visible)
        assertFalse(app.isAddDialogOpen)
        assertFalse(app.desktopWorkspace.hasUnsavedChanges)
        assertEquals("Alpha login", app.entries.single { it.id == "login" }.title)
    }

    @Test fun filteredNewLoginNamesTheTargetAndCancelPreservesTheFilter() = withUi(withSourceTile = true) { app, _ ->
        val tile = app.providers.sourceTiles().single()
        runOnIdle { app.selectPasswordDatabase(tile.key, PasswordSourceFilter.KEEPASS) }
        onNodeWithContentDescription("Add Password").performClick()
        onNodeWithText("Open Synthetic external vault").assertIsDisplayed()
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(tile.key, app.selectedPasswordSourceKey)
        assertFalse(app.isAddDialogOpen)
        onNodeWithContentDescription("Add Password").performClick()
        onNodeWithText("Monica (local vault)").performClick()
        waitUntil { app.isAddDialogOpen }
        assertNull(app.selectedPasswordSourceKey)
        onNode(hasText("Title *") and hasSetTextAction()).assertExists()
    }

    @Test fun compactBindingLinksOpenExactDetailsInBothDirections() = withUi(width = 420, linked = true) { app, _ ->
        runOnIdle {
            app.authenticatorOnly = true
            assertEquals(listOf("login"), app.visibleEntries.map { it.id })
            app.authenticatorOnly = false
            app.openLinkedPassword("login")
        }
        onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag("password_passkey_key"))
        capture("linked-password")
        onNodeWithTag("password_passkey_key").assertIsDisplayed().performClick()
        assertEquals("key", app.passkeyDetailItemId)
        onNodeWithTag("passkey-binding").performScrollTo().performClick()
        assertEquals("login", app.selectedEntryId)
        onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag("password_authenticator_otp"))
        onNodeWithTag("password_authenticator_otp").performClick()
        assertEquals("otp", app.secondaryDetailItemId)
        onNodeWithText("https://example.invalid").performScrollTo().assertIsDisplayed()
        onNodeWithText("example.synthetic").performScrollTo().assertIsDisplayed()
        onNodeWithTag("authenticator_open_password").performScrollTo()
        capture("linked-authenticator")
        onNodeWithTag("authenticator_open_password").performClick()
        onNodeWithTag("password_detail_list").assertIsDisplayed()
        assertEquals("login", app.selectedEntryId)
        runOnIdle { app.openLinkedPassword("backup") }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("password_passkey_status").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Available Passkeys · accounts.google.com").assertExists()
        onNodeWithTag("password_bound_passkeys").assertDoesNotExist()
        capture("linked-password-status")
    }

    @Test fun noteCreatesEditableSendWithoutSubmittingOrKeepingTheDraftAfterLock() = withUi(linked = true) { app, _ ->
        runOnIdle {
            app.selectDestination(VaultDestination.NOTES)
            app.openSecondaryDetail("note")
        }
        onNodeWithTag("note_create_send").performClick()
        onNodeWithTag("send-create-title").assertTextContains("Bravo note")
        onNodeWithTag("send-create-body").assertTextContains("Synthetic note body").performTextReplacement("Edited draft")
        capture("send-from-note")
        assertNull(app.requestedSendNoteId)
        assertTrue(app.bitwardenSends.isEmpty())
        assertNull(app.bitwardenSendPreferences.pendingOperation)
        assertEquals("Synthetic note body", app.secureItems.single { it.id == "note" }.note?.content)
        runOnIdle { app.lock() }
        onNodeWithText("Edited draft").assertDoesNotExist()
        assertFalse(app.desktopWorkspace.hasUnsavedChanges)
        assertNull(app.requestedSendNoteId)
    }

    @Test fun cancellingSendLoginDropsPendingNoteAndLeavesNoDraft() = withUi(linked = true, connected = false) { app, _ ->
        runOnIdle {
            app.selectDestination(VaultDestination.NOTES)
            app.openSecondaryDetail("note")
        }
        onNodeWithTag("note_create_send").performClick()
        onNode(isDialog()).assertExists()
        assertEquals("note", app.requestedSendNoteId)
        onNodeWithText("Cancel").performClick()
        onNode(isDialog()).assertDoesNotExist()
        assertNull(app.requestedSendNoteId)
        assertFalse(app.desktopWorkspace.hasUnsavedChanges)
        onNodeWithTag("send-create-body").assertDoesNotExist()
        runOnIdle {
            app.selectDestination(VaultDestination.NOTES)
            app.startNoteSend(app.secureItems.single { it.id == "note" })
            assertEquals("note", app.requestedSendNoteId)
            app.selectDestination(VaultDestination.PASSWORDS)
            assertNull(app.requestedSendNoteId)
        }
    }

    @Test fun apiKeyImportOpensOnlyAfterConfirmationAndIsRevokedOnLock() {
        val requests = mutableListOf<URI>()
        withUi(width = 420, windowWidth = 420, apiLauncher = { requests.add(it) }) { app, _ ->
            runOnIdle {
                app.updateLanguage(VaultLanguage.CHINESE)
                app.openLinkedPassword("relay")
            }
            val list = onNodeWithTag("password_detail_list")
            list.performScrollToNode(hasTestTag("api_import_CC_SWITCH"))
            onNodeWithText("API_KEY").assertDoesNotExist()
            capture("api-key")
            onNodeWithTag("api_import_CC_SWITCH").performClick()
            onNodeWithTag("api_import_base").assertTextContains("https://relay.example/v1")
            onNodeWithTag("api_protocol_ANTHROPIC").performClick()
            onNodeWithTag("api_import_base").assertTextContains("https://relay.example")
            onNodeWithTag("api_protocol_CHAT").assertDoesNotExist()
            onNodeWithTag("api_protocol_ANTHROPIC").assertIsSelected()
            capture("api-cc-switch", scene = true)
            onNodeWithTag("api_import_cancel").performClick()
            assertTrue(requests.isEmpty())
            list.performScrollToNode(hasTestTag("api_import_MAGPIE"))
            onNodeWithTag("api_import_MAGPIE").performClick()
            onNodeWithTag("api_protocol_CHAT").performClick()
            onNodeWithTag("api_protocol_CHAT").assertIsSelected()
            onNodeWithTag("api_import_model").performScrollTo().performTextInput("example-model")
            onNodeWithText("synthetic-import-key", substring = true, useUnmergedTree = true).assertDoesNotExist()
            capture("api-import", scene = true)
            onNodeWithTag("api_import_confirm").performClick()
            assertEquals("magpie", requests.single().scheme)
            assertEquals("name=Relay&chat=https://relay.example/v1&key=synthetic-import-key&models=example-model", requests.single().query)
            onNodeWithTag("api_import_confirm").assertDoesNotExist()
            onNodeWithTag("api_import_MAGPIE").performClick()
            runOnIdle { app.lock() }
            onNodeWithTag("api_import_confirm").assertDoesNotExist()
            assertEquals(1, requests.size)
        }
    }

    @Test fun apiKeyImportKeepsEditedAddressWhenChangingProtocolWithKeyboard() {
        withUi(apiLauncher = { error("Unexpected handoff") }) { app, _ ->
            runOnIdle {
                app.updateLanguage(VaultLanguage.CHINESE)
                app.openLinkedPassword("relay")
            }
            onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag("api_import_MAGPIE"))
            capture("api-key-wide")
            onNodeWithTag("api_import_MAGPIE").performClick()
            onNodeWithTag("api_import_base").performTextReplacement("https://edited.example/v1")
            onNodeWithTag("api_protocol_RESPONSES").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            onNodeWithTag("api_protocol_RESPONSES").performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionRight) }
            onNodeWithTag("api_protocol_CHAT").assertIsSelected()
            onNodeWithTag("api_import_base").assertTextContains("https://edited.example/v1")
            capture("api-import-wide", scene = true)
            onNodeWithTag("api_import_cancel").performClick()
        }
    }

    private fun withUi(width: Int = 1180, fontScale: Float = 1f, withSourceTile: Boolean = false, wheelFolders: Boolean = false,
        chineseTitles: Boolean = false, reduceAnimations: Boolean = true, linked: Boolean = false, connected: Boolean = linked,
        apiLauncher: ((URI) -> Boolean)? = null,
        windowWidth: Int = maxOf(1180, width),
        block: ComposeUiTest.(VaultAppState, MutableState<Int>) -> Unit) {
        val locale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            if (withSourceTile) service.saveProviderConnections(ProviderConnections(localKeePass = listOf(
                SavedKeePassConnection("synthetic", "Synthetic external vault", "synthetic-unused.kdbx"))),
                service.sessionGeneration, ProviderConnections())
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, language = "en", quickSetupCompleted = true, reduceAnimations = reduceAnimations))
            service.upsertCategory(VaultCategory("work", "Work"))
            if (apiLauncher != null) {
                service.upsert(VaultEntry("relay", "Relay", "", "synthetic-import-key", loginType = "API_KEY",
                    customFields = listOf(VaultCustomField("url", "monica_api_key_url", "https://relay.example/v1/responses"))))
            }
            if (chineseTitles) {
                service.upsert(VaultEntry("wang", "汪 示例", "synthetic", "secret"))
                service.upsert(VaultEntry("jiang", "蒋 示例", "synthetic", "secret"))
            }
            if (wheelFolders) repeat(12) {
                service.upsertCategory(VaultCategory("wheel-$it", "Wheel folder $it"))
                service.upsert(VaultEntry("wheel-$it", "Wheel entry $it", "synthetic", "secret", categoryId = "wheel-$it"))
            }
            service.upsert(VaultEntry("login", "Alpha login", "alice", "synthetic-secret", categoryId = "work", isFavorite = true))
            service.upsert(VaultEntry("backup", "Alpha backup", "alice", "synthetic-backup",
                website = if (linked) "https://accounts.google.com/login" else ""))
            service.upsert(VaultEntry("wifi", "Foxtrot WiFi", "network", "synthetic-wifi", loginType = VaultEntry.LOGIN_TYPE_WIFI))
            service.upsert(VaultEntry("trash", "Deleted login", "user", "secret", isDeleted = true))
            service.saveSecureItem(VaultSecureItem("note", VaultSecureItemType.NOTE, "Bravo note", categoryId = "work", note = VaultNoteData("Synthetic note body")), 1L)
            service.saveSecureItem(VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "Charlie code", authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", "Example", "alice",
                boundPasswordId = if (linked) "login" else null, link = if (linked) "https://example.invalid" else "",
                associatedApp = if (linked) "example.synthetic" else "")), 1L)
            service.saveSecureItem(VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Delta card", bankCard = VaultBankCardData(cardNumber = "4111111111111111", cardholderName = "SYNTHETIC", expiryMonth = "12", expiryYear = "2030")), 1L)
            service.savePasskey(VaultPasskey("key", "credential", "example.invalid", "Echo passkey", "uid", "alice", "Echo passkey", publicKey = "public", privateKeyReference = "reference", boundPasswordId = if (linked) "login" else null), 1L)
            if (connected) service.saveSendPreferences(BitwardenSendPreferences(connection = BitwardenSendConnection(
                "https://vault.invalid", "https://identity.invalid", "https://api.invalid", "alice@example.invalid",
                "device", "synthetic-token", vaultKeyBase64 = "synthetic-key")), service.sessionGeneration)
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = windowWidth, height = 820) {
                var app: VaultAppState? = null
                val size = mutableStateOf(width)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale),
                        LocalApiKeyLauncher provides apiLauncher) {
                        Box(Modifier.width(size.value.dp).fillMaxHeight()) {
                            App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                                localKeePassGateway = if (!withSourceTile) UnavailableLocalKeePassGateway else object : LocalKeePassGateway {
                                    override val available = true
                                    override suspend fun choose(create: Boolean): LocalKeePassSelection? = null
                                    override fun source(location: String): com.monicapass.kmp.providers.keepass.KeePassSource = error("Fixture must not open a file")
                                },
                                bitwardenSendService = if (linked) object : BitwardenSendService by UnavailableBitwardenSendService {} else UnavailableBitwardenSendService,
                                desktopWorkspaceEnabled = true, onStateReady = { app = it })
                        }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true && onAllNodesWithTag("workspace-status-host").fetchSemanticsNodes().isNotEmpty() }
                block(app!!, size)
            }
        } finally { service.close(); java.util.Locale.setDefault(locale) }
    }

    private fun ComposeUiTest.capture(name: String, tag: String = "workspace-status-host", scene: Boolean = false) {
        val directory = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val bitmap = if (scene) (this as SkikoComposeUiTest).captureToImage() else onNodeWithTag(tag).captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", File(directory, "vault-$name.png")))
    }
    companion object { const val MASTER = "Synthetic-Unified-Vault!" }
}
