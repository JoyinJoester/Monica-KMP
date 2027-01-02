package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import java.io.File

@OptIn(ExperimentalTestApi::class)
class PasswordFilterMenuInteractionTest {
    private val desktopBack = com.monicapass.kmp.ui.DesktopBackTestInput()
    @Test fun searchableDesktopFoldersPreserveSelectionAndKeyboardNavigation() = withUi { app, _, _ ->
        openMenu()
        onNodeWithTag("password_filter_menu-sections").assertIsDisplayed()
        onNodeWithTag("password_filter_menu-columns").assertDoesNotExist()
        onNodeWithTag("filter_quick_FAVORITE").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .performClick().assertIsOn()
        val folders = onNodeWithTag("filter_section_folders")
        folders.performClick().performSemanticsAction(SemanticsActions.RequestFocus)
        folders.performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.F); keyUp(Key.CtrlLeft) }
        val search = onNodeWithTag("password_filter_menu-search")
        search.assertIsFocused().performTextInput("  wOrK  ")
        val work = onNodeWithTag("filter_category_work")
        work.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        work.performSemanticsAction(SemanticsActions.RequestFocus)
        work.performKeyInput { pressKey(Key.DirectionDown) }
        val sites = onNodeWithTag("filter_category_sites")
        sites.assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        work.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        work.assertIsSelected()
        assertEquals(setOf("work", "sites"), app.passwordFolderFilter!!.ids)
        assertEquals(listOf("alpha"), app.visibleEntries.map { it.id })
        capture("search-folders-light", "password_filter_menu")
        search.performTextReplacement("work/sites")
        work.assertDoesNotExist()
        sites.assertIsDisplayed()
        search.performTextReplacement("No such folder")
        sites.assertDoesNotExist()
        onNodeWithText("No results found").assertIsDisplayed()
        assertEquals("work", app.passwordFolderFilter!!.id)
        capture("search-empty-light", "password_filter_menu")
        onNodeWithTag("password_filter_menu-search-clear").performClick()
        search.assertIsFocused().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        work.assertIsSelected()
        assertEquals(setOf("FAVORITE"), app.passwordFilterOptions.quick)
        desktopBack.pressEscape(this)
        onNodeWithTag("password_filter_menu").assertDoesNotExist()
    }

    @Test fun databaseSearchIsTemporaryAndDoesNotChangeTheActiveSource() = withUi(width = 780) { app, _, _ ->
        openMenu()
        onNodeWithTag("filter_section_databases").performClick()
        val search = onNodeWithTag("password_filter_menu-search")
        search.performTextInput("monica")
        onNodeWithTag("filter_source_all").assertDoesNotExist()
        onNodeWithTag("filter_source_local").assertIsDisplayed().performClick().assertIsSelected()
        search.performTextReplacement("no such source")
        assertEquals("local", app.selectedPasswordSourceKey)
        onNodeWithTag("filter_source_local").assertDoesNotExist()
        onNodeWithTag("filter_section_folders").performClick()
        search.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        onNodeWithTag("filter_category_work").assertIsDisplayed()
        onNodeWithTag("filter_section_databases").performClick()
        onNodeWithTag("filter_source_local").assertIsSelected()
        onNodeWithTag("filter_clear").performClick()
        onNodeWithTag("filter_source_all").assertIsSelected()
        val panel = onNodeWithTag("password_filter_menu").getUnclippedBoundsInRoot()
        capture("short-databases", "password_filter_menu")
        assertTrue(panel.bottom - panel.top < 380.dp, "Short source lists should not leave a tall empty panel")
    }

    @Test fun actualSmallDesktopWindowContainsPopupAndKeepsFooterOutsideScrolling() =
        withUiSized(width = 390, fontScale = 1.5f, extraCategories = 25, windowWidth = 390, windowHeight = 520) { app, _, _, _ ->
            runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
            onNodeWithTag("topbar-search-input").assertIsDisplayed()
            onNodeWithTag("password-new").assertIsDisplayed()
            onNodeWithTag("password-more-open").assertIsDisplayed()
            capture("small-window-toolbar-zh", "workspace-status-host")
            openMenu()
            onNodeWithTag("password_filter_menu-columns").assertDoesNotExist()
            onNodeWithTag("filter_section_folders").performClick()
            onNodeWithTag("filter_category_wheel-24").performScrollTo().assertIsDisplayed()
            onNode(hasTestTag("desktop_content_scrollbar") and hasAnyAncestor(hasTestTag("password_filter_menu"))).assertIsDisplayed()
            onNodeWithTag("filter_new_category").assertIsDisplayed()
            onNodeWithTag("filter_clear").assertIsDisplayed()
            onNodeWithTag("filter_close").assertIsDisplayed()
            val panel = onNodeWithTag("password_filter_menu").getUnclippedBoundsInRoot()
            assertTrue(panel.right - panel.left <= 390.dp && panel.bottom - panel.top <= 520.dp)
            capture("real-small-window-zh", "password_filter_menu")
            onNodeWithTag("password_filter_menu-search").performTextInput("Wheel folder 24")
            onNodeWithTag("filter_category_wheel-24").assertIsDisplayed().performClick()
            assertEquals("wheel-24", app.passwordFolderFilter!!.id)
        }

    @Test fun keyboardSwitchesSectionsWithoutChangingFiltersAndEscapeClosesPanel() = withUi(width = 390) { app, _, _ ->
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE); app.updateThemeMode(VaultThemeMode.DARK) }
        openMenu()
        val quick = onNodeWithTag("filter_section_quick")
        quick.assertIsSelected()
        onNodeWithTag("filter_quick_TWO_FA").performClick()
        capture("desktop-quick-dark", "password_filter_menu")
        quick.performSemanticsAction(SemanticsActions.RequestFocus)
        quick.performKeyInput { pressKey(Key.DirectionLeft) }
        val folders = onNodeWithTag("filter_section_folders")
        folders.assertIsFocused().assertIsSelected()
        onNodeWithTag("filter_category_work").assertIsDisplayed()
        onNodeWithTag("filter_quick_TWO_FA").assertDoesNotExist()
        capture("desktop-folders-dark", "password_filter_menu")
        desktopBack.pressEscape(this)
        onNodeWithTag("password_filter_menu").assertDoesNotExist()
        assertEquals(setOf("TWO_FA"), app.passwordFilterOptions.quick)
    }

    @Test fun ordinaryWheelScrollsQuickAndCategoryStripsWithoutChangingFilters() = withUi(width = 390, extraCategories = 12) { app, _, _ ->
        val list = onNodeWithTag("password_list")
        val listBefore = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        for (tag in listOf("password_quick_shortcuts", "password_category_shortcuts")) {
            val row = onNodeWithTag(tag)
            fun position() = row.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()
            val before = position()
            row.performMouseInput { moveTo(center); scroll(4f) }
            waitUntil { position() > before }
            assertEquals(listBefore, list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value())
            capture("wheel-$tag", "password_list_pane")
            row.performMouseInput { scroll(-100f) }
            waitUntil { position() == 0f }
        }
        assertTrue(app.passwordFilterOptions.quick.isEmpty())
        assertNull(app.passwordFolderFilter)
        onNodeWithTag("shortcut_quick_FAVORITE").assertIsDisplayed().performClick().assertIsSelected()
    }

    @Test fun menuWorksWithToolbarShortcutsDisabledAndCombinesIndependentConditions() = withUi { app, _, _ ->
        runOnIdle { app.updateUiCustomizationPreferences(app.uiCustomizationPreferences.copy(passwordListQuickFiltersEnabled = false)) }
        onNodeWithTag("password_quick_shortcuts").assertDoesNotExist()
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-local").performClick()
        openMenu()
        onNodeWithTag("filter_section_databases").assertDoesNotExist()
        listOf("folders", "quick").forEach { onNodeWithTag("filter_section_$it").assertExists() }
        onNodeWithTag("filter_quick_FAVORITE").performScrollTo().performClick().assertIsSelected()
        assertEquals(setOf("alpha", "beta"), app.visibleEntries.map { it.id }.toSet())
        onNodeWithTag("filter_quick_NOTES").performScrollTo().performClick().assertIsSelected()
        assertEquals(listOf("alpha"), app.visibleEntries.map { it.id })
        onNodeWithTag("password_filter_menu").assertExists()
        capture("combined", "password_filter_menu")
        onNodeWithTag("filter_quick_UNCATEGORIZED").performScrollTo().performClick()
        assertEquals("local", app.selectedPasswordSourceKey)
        assertTrue(app.visibleEntries.isEmpty())
        onNodeWithTag("filter_clear").assertIsDisplayed().performClick()
        assertEquals(4, app.visibleEntries.size)
        assertEquals("local", app.selectedPasswordSourceKey)
        assertTrue(app.passwordFilterOptions.quick.isEmpty())
    }

    @Test fun movePickerPreviewsNestedTargetsAndOnlyWritesOnConfirmation() = withUi { app, _, _ ->
        fun openPicker() {
            onNode(hasText("Gamma") and hasClickAction()).performMouseInput { click(button = MouseButton.Secondary) }
            onNode(hasText("Move to category") and hasAnyAncestor(isPopup())).performClick()
        }
        openPicker()
        val confirm = onNodeWithTag("category-move-confirm")
        confirm.assertIsNotEnabled()
        onNodeWithTag("folder-target-item-work-toggle").performClick()
        val sites = onNodeWithTag("folder-target-item-sites")
        sites.assertDoesNotExist()
        onNodeWithTag("folder-target-search").performTextInput("sites")
        sites.assertTextContains("Work/Sites").performClick()
        onNodeWithTag("category-move-target").assertTextEquals("Work/Sites")
        onNodeWithText("Cancel").performClick()
        assertNull(app.entries.single { it.id == "gamma" }.categoryId)
        openPicker()
        confirm.assertIsNotEnabled()
        sites.assertTextContains("Sites").performClick()
        capture("move-password", "category-move-dialog")
        confirm.performClick()
        waitUntil(timeoutMillis = 10000) { app.entries.single { it.id == "gamma" }.categoryId == "sites" }
        openPicker()
        onNodeWithTag("folder-target-root").performClick()
        confirm.performClick()
        waitUntil(timeoutMillis = 10000) { app.entries.single { it.id == "gamma" }.categoryId == null }
    }

    @Test fun categoriesCanBeCreatedRenamedMovedAndDeletedWithoutLosingItems() = withUi { app, _, service ->
        openMenu()
        onNodeWithTag("filter_new_category").assertDoesNotExist()
        onNodeWithTag("filter_section_folders").performClick()
        onNodeWithTag("filter_new_category").assertIsDisplayed().performClick()
        onNodeWithTag("filter_category_name").performTextInput("New")
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10_000) { app.categoryRecords.any { it.name == "New" } }
        onNodeWithTag("filter_edit").assertIsDisplayed().performClick()
        onNodeWithTag("filter_category_work").performScrollTo().performClick()
        onNodeWithTag("filter_category_name").performTextReplacement("Archive/Work")
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10_000) { app.categoryRecords.any { it.id == "work" && it.name == "Archive/Work" } }
        assertEquals("Archive/Work/Sites", app.entries.single { it.id == "alpha" }.category)
        onNodeWithTag("filter_category_work").performScrollTo().performClick()
        onNodeWithTag("filter_category_delete").performClick()
        onNodeWithTag("filter_category_save").performClick()
        waitUntil(timeoutMillis = 10_000) { app.categoryRecords.none { it.id in setOf("work", "sites") } }
        assertEquals(4, app.entries.count { !it.isDeleted })
        assertNull(app.entries.single { it.id == "alpha" }.categoryId)
        assertEquals("synthetic-secret", runBlocking { service.getAll().single { it.id == "alpha" }.password })
    }

    @Test fun compactLargeTextCanReachActionsAndLockRemovesPopup() = withUiSized(width = 390, fontScale = 1.5f) { app, width, _, _ ->
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        openMenu()
        onNodeWithTag("filter_new_category").assertDoesNotExist()
        onNodeWithTag("filter_edit").assertIsDisplayed()
        onNodeWithTag("filter_clear").assertIsDisplayed()
        onNodeWithTag("filter_clear-done").assertIsDisplayed()
        capture("compact-actions", "password_filter_menu")
        onNodeWithTag("filter_quick_NOTES").performScrollTo().performClick()
        assertEquals(listOf("alpha"), app.visibleEntries.map { it.id })
        onNodeWithTag("filter_section_folders").performClick()
        onNodeWithTag("filter_new_category").assertIsDisplayed()
        onNodeWithTag("filter_close").performClick()
        onNodeWithTag("password_filter_menu").assertDoesNotExist()
        runOnIdle { width.value = 1180 }
        openMenu()
        onNodeWithTag("filter_quick_NOTES").performScrollTo().assertIsSelected()
        onNodeWithTag("filter_section_databases").assertDoesNotExist()
        capture("wide-zh", "password_filter_menu")
        runOnIdle { app.lock() }
        onNodeWithTag("password_filter_menu").assertDoesNotExist()
        assertTrue(app.passwordFilterOptions.quick.isEmpty())
        assertNull(app.passwordFolderFilter)
    }

    @Test fun sectionAndQuickOrderPersistInEncryptedPreferences() = withUi { app, storage, _ ->
        openMenu()
        onNodeWithTag("filter_edit").assertIsDisplayed().performClick()
        onNodeWithTag("module_quick_up").performScrollTo().performClick()
        assertEquals(listOf("databases", "quick", "folders"), app.uiCustomizationPreferences.passwordFilterModuleOrder)
        onNodeWithTag("quick_NOTES_up").performScrollTo().performClick()
        assertEquals(listOf("FAVORITE", "NOTES", "TWO_FA"), app.uiCustomizationPreferences.passwordFilterQuickOrder.take(3))
        onNodeWithTag("filter_section_folders").performScrollTo().performClick()
        onNodeWithTag("filter_edit").assertIsDisplayed().performClick()
        waitUntil(timeoutMillis = 10_000) {
            runBlocking {
                val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
                try {
                    cold.unlock(MASTER)
                    val prefs = cold.getUiPreferences().customization
                    prefs.passwordFilterModuleOrder == listOf("databases", "quick", "folders") &&
                        prefs.passwordFilterQuickOrder.take(3) == listOf("FAVORITE", "NOTES", "TWO_FA") &&
                        "folders" in prefs.passwordFilterCollapsedModules
                } finally { cold.close() }
            }
        }
    }

    @Test fun typesAreMultiSelectAndFolderSelectionPreservesQuickConditions() = withUi { app, _, _ ->
        openMenu()
        onNodeWithTag("filter_quick_FAVORITE").performScrollTo().performClick()
        onNodeWithTag("filter_section_folders").performClick()
        onNodeWithTag("filter_category_work").performScrollTo().performClick()
        assertEquals(listOf("alpha"), app.visibleEntries.map { it.id })
        onNodeWithTag("filter_section_quick").performClick()
        onNodeWithTag("filter_type_WIFI").assertDoesNotExist()
        onNodeWithTag("filter-login-types").performScrollTo().performClick()
        onNodeWithTag("filter_type_WIFI").performScrollTo().performClick()
        assertTrue(app.visibleEntries.isEmpty())
        onNodeWithTag("filter_type_PASSWORD").performScrollTo().performClick()
        assertEquals(listOf("alpha"), app.visibleEntries.map { it.id })
        assertEquals(setOf(VaultEntry.LOGIN_TYPE_PASSWORD, VaultEntry.LOGIN_TYPE_WIFI), app.passwordCredentialTypes)
    }

    @Test fun shortcutRowsShareMenuFiltersAndHidingThemPersistsWithoutClearingSelection() = withUi { app, storage, _ ->
        onNodeWithTag("password_quick_shortcuts").assertIsDisplayed()
        onNodeWithTag("password_category_shortcuts").assertIsDisplayed()
        onNodeWithTag("shortcut_quick_FAVORITE").performScrollTo().performClick().assertIsSelected()
        onNodeWithTag("shortcut_category_work").performScrollTo().performClick().assertIsSelected()
        assertEquals(listOf("alpha"), app.visibleEntries.map { it.id })
        capture("shortcut-rows", "password_list_pane")
        openMenu()
        onNodeWithTag("filter_quick_FAVORITE").performScrollTo().assertIsSelected()
        onNodeWithTag("filter_section_folders").performClick()
        onNodeWithTag("filter_category_work").performScrollTo().assertIsSelected()
        onNodeWithTag("filter_clear").performClick()
        onNodeWithTag("shortcut_quick_FAVORITE").assertIsNotSelected()
        onNodeWithTag("shortcut_category_work").assertIsNotSelected()
        onNodeWithTag("filter_section_quick").performClick()
        onNodeWithTag("filter_quick_NOTES").performScrollTo().performClick()
        runOnIdle { app.updateUiCustomizationPreferences(app.uiCustomizationPreferences.copy(
            passwordListQuickFiltersEnabled = false, passwordListCategoryQuickFiltersEnabled = false)) }
        onNodeWithTag("password_quick_shortcuts").assertDoesNotExist()
        onNodeWithTag("password_category_shortcuts").assertDoesNotExist()
        assertEquals(listOf("alpha"), app.visibleEntries.map { it.id })
        waitUntil(timeoutMillis = 10_000) { runBlocking {
            val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
            try { cold.unlock(MASTER); val prefs = cold.getUiPreferences()
                prefs.defaultsVersion == 5 && !prefs.customization.passwordListQuickFiltersEnabled &&
                    !prefs.customization.passwordListCategoryQuickFiltersEnabled
            } finally { cold.close() }
        } }
    }

    private fun ComposeUiTest.openMenu() {
        onNodeWithTag("password_filter_open").performClick()
        onNodeWithTag("password_filter_menu").assertExists()
    }

    private fun withUi(width: Int = 1180, fontScale: Float = 1f, extraCategories: Int = 0,
        block: ComposeUiTest.(VaultAppState, MemoryVaultStorage, SecureVaultService) -> Unit) {
        withUiSized(width, fontScale, extraCategories) { app, _, storage, service -> block(app, storage, service) }
    }
    private fun withUiSized(width: Int, fontScale: Float, extraCategories: Int = 0, windowWidth: Int = 1180, windowHeight: Int = 820,
        block: ComposeUiTest.(VaultAppState, MutableState<Int>, MemoryVaultStorage, SecureVaultService) -> Unit) {
        val locale = java.util.Locale.getDefault(); val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 5, themeMode = "LIGHT", language = "en", quickSetupCompleted = true, reduceAnimations = true))
            service.upsertCategory(VaultCategory("work", "Work")); service.upsertCategory(VaultCategory("sites", "Work/Sites"))
            repeat(extraCategories) { service.upsertCategory(VaultCategory("wheel-$it", "Wheel folder $it")) }
            service.upsert(VaultEntry("alpha", "Alpha", "alice", "synthetic-secret", notes = "A note", categoryId = "sites", category = "Work/Sites", isFavorite = true))
            service.upsert(VaultEntry("beta", "Beta", "bob", "secret", isFavorite = true, loginType = VaultEntry.LOGIN_TYPE_WIFI))
            service.upsert(VaultEntry("gamma", "Gamma", "charlie", "secret", hasAuthenticator = true))
            service.upsert(VaultEntry("delta", "Delta", "d", "secret", customFields = listOf(VaultCustomField("n", VaultCustomField.NO_STACK_FIELD_TITLE, "1"))))
            service.upsert(VaultEntry("deleted", "Deleted", "u", "secret", isDeleted = true))
            service.lock()
        }
        try { runDesktopComposeUiTest(width = windowWidth, height = windowHeight) {
            var app: VaultAppState? = null; val size = mutableStateOf(width)
            setContent { desktopBack.Install(); CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.width(size.value.dp).fillMaxHeight()) {
                    App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                        desktopWorkspaceEnabled = true, onStateReady = { app = it })
                }
            } }
            waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }; runOnIdle { app!!.unlock(MASTER) }
            waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true && onAllNodesWithTag("password_filter_open").fetchSemanticsNodes().isNotEmpty() }
            block(app!!, size, storage, service)
        } } finally { service.close(); java.util.Locale.setDefault(locale) }
    }

    private fun ComposeUiTest.capture(name: String, tag: String) {
        val directory = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val bitmap = onNodeWithTag(tag).captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", File(directory, "filter-$name.png")))
    }
    companion object { const val MASTER = "Synthetic-Filter-Menu!" }
}
