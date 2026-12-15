package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import kotlinx.coroutines.runBlocking
import java.awt.datatransfer.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import kotlin.test.*

/** Production Steam pages, pointer events and isolated encrypted/native source fixtures. */
@OptIn(ExperimentalTestApi::class)
class NativeSteamDesktopMouseInteractionTest {
    @Test fun rightClickDoesNotOpenOrCopyAndActionsBelongToTheClickedAccount() {
        BitwardenSteamAppFixture().use { f ->
            val first = f.backend.ciphers.single()
            f.backend.ciphers += first.copy(id = "second", name = "Second Steam", attachments = first.attachments.map { it.copy(id = "second-file") })
            f.backend.payloads["second-file"] = nativeSteamRaw.replace("76561198000000001", "76561198000000002")
                .replace("Steam sample", "Second Steam").replace("synthetic\"", "second-account\"")
                .replace("AQIDBAUGBwgJCgsMDQ4PEBESExQ=", "FRQTEhEQDw4NDAsKCQgHBgUEAwI=")
            f.open()
            f.app.updateUiCustomizationPreferences(f.app.uiCustomizationPreferences.copy(authenticatorCardHideCodeByDefault = true))
            val local = runBlocking { f.vault.getSecureItems() }
            withClipboard { clipboard, sensitive ->
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { page(f.app, sensitive) }
                    showCodes()
                    val second = f.app.steamOnlineAccounts.single { f.app.steamSession(it.id)?.steamId == "76561198000000002" }.id
                    val firstId = f.app.steamOnlineAccounts.single { it.id != second }.id
                    val card = onNodeWithTag("steam_native_guard_card_$second")
                    card.performScrollTo().performMouseInput { click(button = MouseButton.Secondary) }
                    awaitMenu("Details")
                    onNodeWithTag("steam_native_guard_detail").assertDoesNotExist()
                    assertEquals("sentinel", clipboard.getData(DataFlavor.stringFlavor))
                    assertFalse(f.app.nativeSteamGuard.isRevealed(second))
                    capture(onNode(isPopup()).captureToImage(), "account-context-menu")
                    menu("Show code").performMouseInput { click() }
                    waitUntil(timeoutMillis = 15_000) { f.app.nativeSteamGuard.isRevealed(second) }
                    assertFalse(f.app.nativeSteamGuard.isRevealed(firstId))
                    card.performMouseInput { click(button = MouseButton.Secondary) }
                    awaitMenu("Copy")
                    menu("Copy").performMouseInput { click() }
                    waitUntil(timeoutMillis = 15_000) { clipboard.getData(DataFlavor.stringFlavor) != "sentinel" }
                    val code = clipboard.getData(DataFlavor.stringFlavor) as String
                    val view = f.app.nativeSteamGuard.visible(System.currentTimeMillis()/1000).single { it.id == second }
                    assertTrue(code == view.code || code == view.nextCode)
                    val other = f.app.nativeSteamGuard.visible(System.currentTimeMillis()/1000).single { it.id == firstId }
                    assertTrue(code != other.code && code != other.nextCode)
                    card.performMouseInput { click(button = MouseButton.Secondary) }
                    awaitMenu("Details"); menu("Details").performMouseInput { click() }
                    waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("steam_native_guard_detail").fetchSemanticsNodes().isNotEmpty() }
                    onNodeWithText("76561198000000002").assertIsDisplayed()
                    onNodeWithText("76561198000000001").assertDoesNotExist()
                    onNodeWithTag("steam_native_guard_back").performMouseInput { click() }
                    card.performMouseInput { doubleClick() }
                    waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("steam_native_guard_detail").fetchSemanticsNodes().isNotEmpty() }
                    assertFalse(f.app.isSecondaryEditorOpen)
                }
            }
            assertEquals(local, runBlocking { f.vault.getSecureItems() })
        }
    }

    @Test fun sourceChangeWhileContextMenuIsOpenRejectsCopyAndBackgroundClosesMenu() {
        for (background in listOf(false, true)) BitwardenSteamAppFixture().use { f ->
            f.open()
            val document = f.backend.document
            val local = runBlocking { f.vault.getSecureItems() }
            withClipboard { clipboard, sensitive ->
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { page(f.app, sensitive) }; showCodes()
                    val id = f.app.steamOnlineAccounts.single().id
                    onNodeWithTag("steam_native_guard_card_$id").performMouseInput { click(button = MouseButton.Secondary) }
                    awaitMenu("Copy")
                    if (background) runOnIdle { f.app.updateSteamForeground(false) }
                    else { f.backend.document += "changed"; menu("Copy").performMouseInput { click() } }
                    waitUntil(timeoutMillis = 15_000) { !f.app.steamNativeSourceCurrent }
                    onNodeWithTag("steam_native_guard_card_$id").assertDoesNotExist()
                    menu("Copy").assertDoesNotExist()
                    assertEquals("sentinel", clipboard.getData(DataFlavor.stringFlavor))
                    assertFalse(f.app.nativeSteamGuard.isRevealed(id))
                    capture(onNode(isRoot()).captureToImage(), if (background) "background-revoked" else "changed-copy-rejected")
                }
            }
            assertEquals(local, runBlocking { f.vault.getSecureItems() })
            assertEquals(if (background) document else document + "changed", f.backend.document)
        }
    }

    @Test fun actualKeePassSplitDragHoverAndCompactReturnKeepCodesCompleteAndOriginalBytes() {
        for ((language, scale) in listOf(VaultLanguage.ENGLISH to 1f, VaultLanguage.RUSSIAN to 1.5f)) {
            KeePassSteamFixture(rawData = nativeSteamRaw).use { f ->
                prepareNativeSteam(f)
                f.app.selectDestination(VaultDestination.STEAM)
                assertTrue(f.app.steamNativeSourceCurrent)
                f.app.updateUiCustomizationPreferences(f.app.uiCustomizationPreferences.copy(authenticatorCardHideCodeByDefault = true))
                val before = Files.readAllBytes(f.path)
                val local = runBlocking { f.vault.getSecureItems() }
                val viewport = mutableStateOf(1680.dp)
                var localReturns = 0
                withClipboard { _, sensitive ->
                    runDesktopComposeUiTest(width = 1680, height = 1050) {
                        setContent { CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                            page(f.app, sensitive, language, Modifier.width(viewport.value), onLocal = { localReturns++ })
                        } }
                        showCodes()
                        val id = f.app.steamOnlineAccounts.single().id
                        val list = hasAnyAncestor(hasTestTag("steam_native_guard_list_pane"))
                        val card = onNode(hasTestTag("steam_native_guard_card_$id") and list)
                        card.performMouseInput { moveTo(center) }
                        capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_list_pane"))).captureToImage(), "${language.name.lowercase()}-hover")
                        onNode(hasTestTag("steam_native_guard_reveal") and list).performMouseInput { moveTo(center) }
                        mainClock.advanceTimeBy(1000); waitForIdle()
                        capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_list_pane"))).captureToImage(), "${language.name.lowercase()}-tooltip")
                        onNode(hasTestTag("steam_native_guard_reveal") and list).performMouseInput { click() }
                        waitUntil(timeoutMillis = 15_000) { f.app.nativeSteamGuard.isRevealed(id) }
                        card.performMouseInput { click() }
                        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("steam_native_guard_detail").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("desktop_split_handle").performMouseInput {
                            moveTo(center); press(); moveBy(Offset(-800f, 0f), 200); release()
                        }
                        waitForIdle()
                        val minimum = onNodeWithTag("steam_native_guard_list_pane").fetchSemanticsNode().boundsInRoot.width
                        assertEquals(280f, minimum, 2f)
                        val pane = onNodeWithTag("steam_native_guard_list_pane").fetchSemanticsNode().boundsInRoot
                        val bar = onNodeWithTag("desktop-page-toolbar").fetchSemanticsNode().boundsInRoot
                        val detail = onNodeWithTag("steam_native_guard_detail_pane").fetchSemanticsNode().boundsInRoot
                        assertTrue(bar.left == pane.left && bar.right == detail.right && bar.bottom <= pane.top)
                        for (tag in listOf("steam_source_menu", "steam_online_menu", "topbar-search-input")) {
                            val button = onNodeWithTag(tag)
                            button.assertIsDisplayed()
                            val bounds = button.fetchSemanticsNode().boundsInRoot
                            assertTrue(bounds.left >= bar.left && bounds.right <= bar.right && bounds.bottom <= pane.top, "$tag must stay above the resized pane")
                        }
                        onNodeWithTag("steam_online_back").assertIsDisplayed().performMouseInput { click() }
                        assertEquals(1, localReturns)
                        val code = onNode(hasTestTag("steam_native_guard_code") and list, useUnmergedTree = true)
                        val next = onNode(hasTestTag("steam_native_guard_next_label") and list, useUnmergedTree = true)
                        assertTrue(next.fetchSemanticsNode().boundsInRoot.top > code.fetchSemanticsNode().boundsInRoot.bottom)
                        assertTextFits(code)
                        capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_list_pane"))).captureToImage(), "${language.name.lowercase()}-minimum-split")
                        onNodeWithTag("desktop_split_handle").performMouseInput {
                            moveTo(center); press(); moveBy(Offset(800f, 0f), 200); release()
                        }
                        waitForIdle()
                        assertEquals(620f, onNodeWithTag("steam_native_guard_list_pane").fetchSemanticsNode().boundsInRoot.width, 2f)
                        assertTrue(onNodeWithTag("steam_native_guard_detail_pane").fetchSemanticsNode().boundsInRoot.width >= 360f)
                        onNodeWithText("76561198000000001").assertIsDisplayed()
                        runOnIdle { viewport.value = 800.dp }; waitForIdle()
                        onNodeWithTag("desktop_split_handle").assertDoesNotExist()
                        onNodeWithTag("steam_native_guard_detail").assertExists()
                        runOnIdle { viewport.value = 1680.dp }; waitForIdle()
                        assertEquals(620f, onNodeWithTag("steam_native_guard_list_pane").fetchSemanticsNode().boundsInRoot.width, 2f)
                        capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_list_pane"))).captureToImage(), "${language.name.lowercase()}-restored-split")
                    }
                }
                assertContentEquals(before, Files.readAllBytes(f.path))
                assertEquals(local, runBlocking { f.vault.getSecureItems() })
                assertEquals(1, f.source.writes)
            }
        }
    }

    @Test fun mouseWheelAndScrollbarMoveTheRealNativeGuardList() {
        BitwardenSteamAppFixture().use { f ->
            val first = f.backend.ciphers.single()
            f.backend.ciphers = (1..24).map { index ->
                val attachment = "file-$index"
                f.backend.payloads[attachment] = nativeSteamRaw.replace("Steam sample", "Guard $index")
                    .replace("76561198000000001", (76561198000000000L + index).toString())
                first.copy(id = "guard-$index", attachments = first.attachments.map { it.copy(id = attachment) })
            }
            f.open()
            withClipboard { _, sensitive ->
                runDesktopComposeUiTest(width = 1280, height = 900) {
                    setContent { page(f.app, sensitive) }; showCodes()
                    val list = onNodeWithTag("steam_native_guard_list")
                    val scrollbar = onNodeWithTag("desktop_list_scrollbar")
                    assertTrue(scrollbar.fetchSemanticsNode().boundsInRoot.width <= 12f)
                    val firstAccount = f.app.steamOnlineAccounts.first().id
                    val card = onNodeWithTag("steam_native_guard_card_$firstAccount")
                    card.assertIsDisplayed()
                    list.performMouseInput { moveTo(center); scroll(900f) }; waitForIdle()
                    card.assertIsNotDisplayed()
                    fun visibleCards(): Set<String> {
                        val viewport = list.fetchSemanticsNode().boundsInRoot
                        return f.app.steamOnlineAccounts.map { it.id }.filter { id ->
                            onAllNodesWithTag("steam_native_guard_card_$id").fetchSemanticsNodes().any {
                                val bounds = it.boundsInRoot
                                bounds.height > 0 && bounds.bottom > viewport.top && bounds.top < viewport.bottom
                            }
                        }.toSet()
                    }
                    val afterWheel = visibleCards()
                    assertTrue(afterWheel.isNotEmpty())
                    scrollbar.performMouseInput { moveTo(Offset(center.x, 12f)); click() }
                    waitUntil(timeoutMillis = 5_000) { visibleCards() != afterWheel }
                    assertTrue(visibleCards().isNotEmpty())
                    assertTrue(onAllNodesWithTag("steam_native_guard_code", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
                    assertTrue(f.app.steamNativeSourceCurrent)
                    capture(onNode(isRoot()).captureToImage(), "wheel-and-scrollbar")
                }
            }
        }
    }

    @Composable private fun page(app: VaultAppState, clipboard: DesktopSensitiveClipboard,
        language: VaultLanguage = VaultLanguage.ENGLISH, modifier: Modifier = Modifier, onLocal: () -> Unit = {}) {
        CompositionLocalProvider(LocalSensitiveClipboard provides clipboard) {
            MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(app, modifier, onLocal) } }
        }
    }
    private fun ComposeUiTest.showCodes() {
        onNodeWithTag("steam_online_menu").performMouseInput { click() }
        val codes = onNodeWithTag("steam_section_code").assertIsDisplayed()
        codes.performMouseInput { click() }
        onNodeWithTag("steam_section_code").assertDoesNotExist()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("steam_native_guard_code", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun ComposeUiTest.menu(label: String) = onNode(hasText(label) and hasAnyAncestor(isPopup()) and hasClickAction())
    private fun ComposeUiTest.awaitMenu(label: String) = waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText(label) and hasAnyAncestor(isPopup()) and hasClickAction()).fetchSemanticsNodes().size == 1 }
    private fun assertTextFits(node: SemanticsNodeInteraction) {
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty())
        assertTrue(layouts.none { it.hasVisualOverflow }, "Current code must fit at the selected pane width and font scale")
    }
    private fun withClipboard(block: (Clipboard, DesktopSensitiveClipboard) -> Unit) {
        val clipboard = Clipboard("synthetic-steam-mouse").apply { setContents(StringSelection("sentinel"), null) }
        val sensitive = DesktopSensitiveClipboard(clipboard)
        try { block(clipboard, sensitive) } finally { sensitive.close() }
    }
    private fun capture(image: ImageBitmap, name: String) {
        val folder = File(System.getProperty("monica.kmp.uiEvidenceDir"), "steam-desktop-mouse").apply { mkdirs() }
        val pixels = image.toPixelMap(); val output = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until image.height) for (x in 0 until image.width) output.setRGB(x, y, pixels[x,y].toArgb())
        ImageIO.write(output, "png", File(folder, "$name.png"))
    }
}
