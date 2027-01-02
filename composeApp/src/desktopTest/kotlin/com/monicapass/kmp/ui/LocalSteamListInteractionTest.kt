package com.monicapass.kmp.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.navigation.VaultShellDialogs
import com.monicapass.kmp.ui.secondary.LocalSteamGuardScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class LocalSteamListInteractionTest {
    @Test fun searchMatchesSteamIdentityAndQueryChangeClearsSelectionThenDetailClearsSearch() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            val state = content(f); await("authenticator_card_a")
            val before = f.file.readBytes()
            search("  ALPHA ")
            onNodeWithTag("authenticator_card_a").assertExists(); onNodeWithTag("authenticator_card_b").assertDoesNotExist()
            onNodeWithTag("authenticator_item_actions_a").performClick()
            onNodeWithText("Show QR code").assertDoesNotExist()
            onNodeWithText("Edit").assertDoesNotExist()
            onNodeWithText("Delete").assertDoesNotExist()
            onNodeWithText("Select").performClick()
            onNodeWithTag("steam_selection_count").assertTextEquals("1")
            search("account-b")
            onNodeWithTag("steam_selection_bar").assertDoesNotExist()
            onNodeWithTag("authenticator_card_b").assertExists(); onNodeWithTag("authenticator_card_a").assertDoesNotExist()
            search("76561198000000001")
            onNodeWithTag("authenticator_card_a").assertExists(); onNodeWithTag("authenticator_card_b").assertDoesNotExist()
            search("hidden-note-only")
            onNodeWithText("No results found").assertExists()
            search("Alpha")
            onNodeWithTag("authenticator_card_a").performClick(); await("steam_detail_page")
            assertEquals("", state.value!!.searchQuery)
            onNode(hasSetTextAction()).assertDoesNotExist()
            onNodeWithTag("steam_detail_back").performClick(); await("steam_list_page")
            onNodeWithTag("topbar-search-input").assertExists()
            onNodeWithTag("authenticator_card_b").assertExists()
            onNodeWithTag("steam_selection_bar").assertDoesNotExist()
            assertContentEquals(before, f.file.readBytes())
        }
        assertEquals(f.initial, f.cold())
    }

    @Test fun localCategoryMenuAndBottomSelectionOperateOnVisibleItemsOnly() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f); await("steam_category_filter")
            val before = f.file.readBytes()
            onNodeWithTag("steam_category_filter").performClick()
            onNodeWithTag("steam_filter_menu").assertIsDisplayed()
            onNodeWithTag("steam_filter_cloud").assertDoesNotExist()
            onNodeWithText("Uncategorized").assertDoesNotExist()
            onNodeWithTag("steam_filter_red").performClick()
            onNodeWithTag("steam_filter_clear-done").performClick()
            onNodeWithTag("authenticator_card_hidden").assertDoesNotExist()
            select("a")
            val bottom = onNodeWithTag("steam_selection_bar").fetchSemanticsNode().boundsInRoot
            assertTrue(bottom.top > 800f, "Selection actions must occupy the real bottom area")
            onNodeWithTag("steam_selection_all").performClick()
            onNodeWithTag("steam_selection_count").assertTextEquals("2")
            onNodeWithTag("steam_add").assertDoesNotExist()
            capture("category-selection-bottom")
            onNodeWithTag("steam_selection_all").performClick()
            onNodeWithTag("steam_selection_bar").assertDoesNotExist(); onNodeWithTag("steam_add").assertExists()
            select("a")
            onNodeWithTag("steam_category_filter").performClick()
            onNodeWithTag("steam_filter_blue").performClick()
            onNodeWithTag("steam_filter_clear-done").performClick()
            onNodeWithTag("steam_selection_bar").assertDoesNotExist()
            onNodeWithTag("authenticator_card_a").assertDoesNotExist(); onNodeWithTag("authenticator_card_hidden").assertExists()
            assertContentEquals(before, f.file.readBytes())
        }
    }

    @Test fun steamRangeContextMenuFavoritesOnlyVisibleAccounts() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 800) {
            val state = content(f)
            await("steam_category_filter")
            category("red")
            onNodeWithTag("authenticator_card_a").performMultiModalInput {
                key { keyDown(Key.CtrlLeft) }; mouse { click() }; key { keyUp(Key.CtrlLeft) }
            }
            onNodeWithTag("authenticator_card_b").performMultiModalInput {
                key { keyDown(Key.ShiftLeft) }; mouse { click() }; key { keyUp(Key.ShiftLeft) }
            }
            onNodeWithTag("steam_selection_count").assertTextEquals("2")
            onNodeWithTag("authenticator_card_b").performMouseInput { click(button = MouseButton.Secondary) }
            onNodeWithTag("desktop_menu_scope").assertTextEquals("2 items selected")
            onNode(hasText("Copy") and hasAnyAncestor(isPopup())).assertIsNotEnabled()
            onNode(hasText("Add to Favorites") and hasAnyAncestor(isPopup())).performClick()
            waitUntil(timeoutMillis = 15_000) { state.value?.secureItems?.count { it.isFavorite } == 2 }
        }
        assertEquals(setOf("a", "b"), f.cold().filter { it.isFavorite }.map { it.id }.toSet())
    }

    @Test fun moveCancelAndFailurePreserveSelectionAndCiphertextThenRetryPersistsOnlyCategory() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f); await("steam_category_filter"); category("red"); select("a")
            onNodeWithTag("steam_selection_all").performClick()
            val before = f.file.readBytes()
            onNodeWithTag("steam_selection_move").performClick(); await("steam_move_sheet")
            onNodeWithTag("folder-target-item-cloud").assertDoesNotExist()
            onNodeWithTag("steam_move_confirm").assertIsNotEnabled()
            onNodeWithTag("folder-target-item-blue").performClick().assertIsSelected()
            onNodeWithTag("steam_move_cancel").performClick(); awaitGone("steam_move_sheet")
            onNodeWithTag("steam_selection_count").assertTextEquals("2")
            assertContentEquals(before, f.file.readBytes())
            onNodeWithTag("steam_selection_move").performClick(); await("steam_move_sheet")
            f.storage.fail = true
            onNodeWithTag("folder-target-item-blue").performClick()
            onNodeWithTag("steam_move_confirm").performClick(); await("steam_move_error")
            onNodeWithTag("steam_move_sheet").assertExists()
            assertContentEquals(before, f.file.readBytes()); assertEquals(f.initial, f.cold())
            f.storage.fail = false
            onNodeWithTag("folder-target-item-blue").assertIsSelected()
            onNodeWithTag("steam_move_confirm").performClick(); awaitGone("steam_move_sheet")
            onNodeWithTag("steam_selection_bar").assertDoesNotExist()
            onNodeWithText("No results found").assertExists()
            category("blue")
            onNodeWithTag("authenticator_card_a").assertExists()
        }
        val cold = f.cold()
        f.initial.forEach { old ->
            val changed = cold.single { it.id == old.id }
            if (old.id in setOf("a", "b")) {
                assertEquals("blue", changed.categoryId)
                assertEquals(old, changed.copy(categoryId = old.categoryId, updatedAtEpochMillis = old.updatedAtEpochMillis))
            } else assertEquals(old, changed)
        }
    }

    @Test fun expandedEmptySearchPreventsRealLongPressReorder() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            val state = content(f); await("authenticator_card_a"); category("red")
            onNodeWithTag("topbar-search-input").performClick(); onNode(hasSetTextAction()).assertExists()
            select("a")
            val before = f.file.readBytes()
            drag("a", "b")
            onRoot().performTouchInput { up() }; mainClock.advanceTimeBy(1000); waitForIdle()
            assertEquals(listOf("a", "b"), localSteamAccounts(state.value!!.secureItems, categoryId = "red").map { it.id })
            assertVisualOrder(listOf("a", "b"))
            assertContentEquals(before, f.file.readBytes())
        }
        assertEquals(f.initial, f.cold())
    }

    @Test fun steamDragPreviewCancelFailureAndReleaseKeepHiddenSlotsAndOtherTypes() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            val state = content(f); await("steam_category_filter"); category("red"); select("a")
            val before = f.file.readBytes()
            drag("a", "b"); assertVisualOrder(listOf("b", "a")); capture("steam-drag-preview")
            cancelPointer(); assertVisualOrder(listOf("a", "b")); assertContentEquals(before, f.file.readBytes())
            f.storage.fail = true
            drag("a", "b"); assertVisualOrder(listOf("b", "a")); onRoot().performTouchInput { up() }
            waitUntil(timeoutMillis = 30_000) { state.value!!.operationError != null }
            onNodeWithText("OK").performClick(); assertVisualOrder(listOf("a", "b")); assertContentEquals(before, f.file.readBytes())
            f.storage.fail = false
            drag("a", "b"); assertVisualOrder(listOf("b", "a")); onRoot().performTouchInput { up() }
            waitUntil(timeoutMillis = 30_000) { localSteamAccounts(state.value!!.secureItems).map { it.id } == listOf("b", "hidden", "a", "tail") }
            assertVisualOrder(listOf("b", "a"))
        }
        val cold = f.cold()
        assertEquals(listOf("b", "hidden", "a", "tail"), localSteamAccounts(cold).map { it.id })
        assertEquals(f.initial.filter { it.id in setOf("otp", "external") }, cold.filter { it.id in setOf("otp", "external") })
    }

    @Test fun longListDetailBackRetainsRealScrollPosition() = Fixture(longList = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f); await("authenticator_list")
            onNodeWithTag("authenticator_list").performScrollToIndex(12)
            val id = "extra8"
            val beforeY = onNodeWithTag("authenticator_card_$id").fetchSemanticsNode().boundsInRoot.top
            onNodeWithTag("authenticator_card_$id").performClick(); await("steam_detail_page")
            onNodeWithTag("authenticator_row_$id").assertDoesNotExist()
            onNodeWithTag("steam_detail_back").performClick(); await("authenticator_list")
            mainClock.advanceTimeBy(300); waitForIdle()
            val afterY = onNodeWithTag("authenticator_card_$id").fetchSemanticsNode().boundsInRoot.top
            assertTrue(abs(beforeY - afterY) < 1f, "Returning to the long list must restore the same real row coordinate")
            onNodeWithTag("authenticator_card_a").assertDoesNotExist()
        }
    }

    @Test fun selectionDeleteCancelAndLastCheckboxExitNeverWrite() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f); await("authenticator_card_a"); select("a")
            val before = f.file.readBytes()
            onNodeWithTag("steam_selection_delete").performClick()
            onNodeWithText("Delete Authenticator").assertExists()
            onNodeWithText("Cancel").performClick()
            onNodeWithTag("steam_selection_count").assertTextEquals("1")
            onNodeWithTag("authenticator_select_a", useUnmergedTree = true).performClick()
            onNodeWithTag("steam_selection_bar").assertDoesNotExist()
            onNodeWithTag("steam_add").assertExists()
            assertContentEquals(before, f.file.readBytes())
        }
        assertEquals(f.initial, f.cold())
    }

    private fun ComposeUiTest.search(query: String) {
        onNodeWithTag("topbar-search-input").performClick()
        onNode(hasSetTextAction()).performTextReplacement(query); waitForIdle()
    }
    private fun ComposeUiTest.category(id: String) {
        onNodeWithTag("steam_category_filter").performClick()
        onNodeWithTag("steam_filter_$id").performClick()
        onNodeWithTag("steam_filter_clear-done").performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.select(id: String) { onNodeWithTag("authenticator_item_actions_$id").performClick(); onNodeWithText("Select").performClick(); waitForIdle() }
    private fun ComposeUiTest.drag(from: String, to: String) {
        val start = onNodeWithTag("authenticator_card_$from", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val target = onNodeWithTag("authenticator_card_$to", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        onRoot().performTouchInput { down(start); advanceEventTime(700); moveTo(target, 400) }
        mainClock.advanceTimeBy(300); waitForIdle()
    }
    @OptIn(InternalComposeUiApi::class)
    private fun ComposeUiTest.cancelPointer() {
        val desktop = this as SkikoComposeUiTest
        runOnUiThread { desktop.scene.cancelPointerInput() }
        onRoot().performTouchInput { cancel() }; mainClock.advanceTimeBy(1000); waitForIdle()
    }
    private fun ComposeUiTest.assertVisualOrder(expected: List<String>) = assertEquals(expected, expected.sortedBy {
        onNodeWithTag("authenticator_row_$it", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center.y
    })
    private fun ComposeUiTest.await(tag: String) = waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitGone(tag: String) = waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    private fun ComposeUiTest.content(f: Fixture): State<VaultAppState?> {
        val published = mutableStateOf<VaultAppState?>(null)
        setContent {
            val scope = rememberCoroutineScope(); val state = remember { VaultAppState(f.service, scope, System::currentTimeMillis) }
            SideEffect { published.value = state }
            LaunchedEffect(Unit) { state.initialize() }
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
            MaterialTheme { if (state.isUnlocked) { LocalSteamGuardScreen(state); VaultShellDialogs(state) } }
        }
        return published
    }
    private fun ComposeUiTest.capture(name: String) {
        val root = onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_list_page")), useUnmergedTree = true)
        val bitmap = root.captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val dir = File(System.getProperty("monica.kmp.uiEvidenceDir", "build/reports/ui-evidence"), "local-steam-list").apply { mkdirs() }
        ImageIO.write(image, "png", File(dir, "$name.png"))
        File(dir, "$name.txt").writeText("Compose raster host; not MuMu/native OS screenshot.\n" + root.printToString())
    }
    private class Fixture(longList: Boolean = false) : AutoCloseable {
        val dir = Files.createTempDirectory("monica-kmp-steam-list-ui-").toFile(); val file = File(dir, "vault.mkv")
        val storage = FaultStorage(JvmFileVaultStorage(file)); val service = service(storage)
        private val locale = Locale.getDefault()
        val initial: List<VaultSecureItem>
        init { Locale.setDefault(Locale.US); initial = runBlocking {
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            listOf(VaultCategory("red", "Red", 1), VaultCategory("blue", "Blue", 2), VaultCategory("cloud", "Cloud", 3, bitwardenVaultId = 7)).forEach { service.upsertCategory(it) }
            val rows = listOf(steam("a", "Alpha", 10, "red"), steam("hidden", "Middle", 10, "blue"), steam("b", "Beta", 100, "red"), steam("tail", "Tail", 1000, "blue"),
                steam("external", "External", -20, "cloud").copy(bitwardenVaultId = 7), steam("otp", "OTP", 888, null).copy(authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP"))) +
                if (longList) (0..24).map { steam("extra$it", "Extra $it", 2000 + it, "red") } else emptyList()
            rows.forEach { service.saveSecureItem(it.copy(notes = "hidden-note-only"), 1000) }
            service.getSecureItems().also { service.lock() }
        } }
        fun cold(): List<VaultSecureItem> { val reader = service(JvmFileVaultStorage(file)); return try { runBlocking { assertIs<VaultOpenResult.Success>(reader.unlock(PASSWORD)); reader.getSecureItems() } } finally { reader.close() } }
        private fun service(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO.limitedParallelism(1))
        override fun close() { service.close(); Locale.setDefault(locale); check(dir.name.startsWith("monica-kmp-steam-list-ui-")); dir.deleteRecursively() }
    }
    private class FaultStorage(delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        @Volatile var fail = false
        override suspend fun intercept(commit: suspend () -> Unit) {
            check(!fail) { "Synthetic Steam list write failure" }
            commit()
        }
    }
    private companion object {
        const val PASSWORD = "Steam-List-UI-Synthetic!"
        const val SECRET = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
        fun steam(id: String, title: String, order: Int, category: String?) = VaultSecureItem(id, VaultSecureItemType.AUTHENTICATOR, title,
            sortOrder = order, categoryId = category, authenticator = VaultAuthenticatorData("steam://$SECRET", accountName = "account-$id", otpType = VaultOtpType.STEAM,
                steamSharedSecretBase64 = SECRET, steamId = if (id == "a") "76561198000000001" else "76561198000000002"))
    }
}
