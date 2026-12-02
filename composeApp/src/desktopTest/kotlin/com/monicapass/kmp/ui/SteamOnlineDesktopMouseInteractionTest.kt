package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import com.monicapass.kmp.vault.*
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.select
import monica_kmp.composeapp.generated.resources.topbar_close_search
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Real Compose Desktop pointer events on production pages; isolated synthetic Steam responses. */
@OptIn(ExperimentalTestApi::class)
class SteamOnlineDesktopMouseInteractionTest {
    private lateinit var closeSearchLabel: String
    private lateinit var selectLabel: String
    @Test fun confirmationContextAndModifiedClicksKeepExactReviewAndPasswordGate() = withPage { app, service, vault ->
        confirmations(app)
        val original = runBlocking { vault.getSecureItems() }
        row(2).performMouseInput { click(button = MouseButton.Secondary) }
        popup("Details").performMouseInput { click() }
        onNode(hasText("Trade 2") and hasAnyAncestor(isDialog())).assertExists()
        onNode(hasText("Trade 1") and hasAnyAncestor(isDialog())).assertDoesNotExist()
        onNodeWithText("Cancel").performClick()
        row(2).performMouseInput { click(button = MouseButton.Secondary) }
        capture(onNodeWithTag("desktop_item_context_menu").captureToImage(), "confirmation-context")
        popup("Select").performMouseInput { click() }
        row(2).assertIsSelected(); row(1).assertIsNotSelected()
        modified(row(4), Key.ShiftLeft)
        for (id in 2..4) row(id).assertIsSelected()
        modified(row(3), Key.CtrlLeft)
        row(3).assertIsNotSelected()
        capturePage("confirmation-range")
        onNodeWithTag("steam_batch_allow").performScrollTo().performMouseInput { click() }
        onNode(hasText("Trade 2", substring = true) and hasAnyAncestor(isDialog())).assertExists()
        onNode(hasText("Trade 4", substring = true) and hasAnyAncestor(isDialog())).assertExists()
        onNode(hasText("Trade 3", substring = true) and hasAnyAncestor(isDialog())).assertDoesNotExist()
        assertTrue(service.writes.isEmpty())
        onNodeWithTag("steam_action_submit").assertIsNotEnabled()
        assertEquals(original, runBlocking { vault.getSecureItems() })
        capture(onNodeWithTag("steam_action_review").captureToImage(), "confirmation-reviewed")
        onNodeWithTag("steam_action_password").performScrollTo().performTextInput(PASSWORD)
        onNodeWithTag("steam_action_submit").performMouseInput { click() }
        waitUntil(timeoutMillis = 15_000) { service.writes.size == 2 && !app.steamNetworkBusy }
        assertEquals(listOf("2", "4"), service.writes)
    }

    @Test fun inventoryContextRangeSkipsUntradableAndFilterDoesNotResurrectHiddenSelection() = withPage { app, service, vault ->
        inventory(app)
        val original = runBlocking { vault.getSecureItems() }
        asset(3).performMouseInput { click(button = MouseButton.Secondary) }
        popup("Select").assertIsNotEnabled()
        popup("Details").performMouseInput { click() }
        onNode(hasText("Asset 3") and hasAnyAncestor(isDialog())).assertExists()
        onNodeWithText("List for sale").assertIsNotEnabled()
        onNodeWithText("Cancel").performClick()
        asset(1).performMouseInput { moveTo(center) }
        capturePage("inventory-hover")
        asset(1).performMouseInput { click(button = MouseButton.Secondary) }
        capture(onNodeWithTag("desktop_item_context_menu").captureToImage(), "inventory-context")
        popup("Select").performMouseInput { click() }
        modified(asset(4), Key.ShiftLeft)
        asset(1).assertIsSelected(); asset(2).assertIsSelected(); asset(4).assertIsSelected(); asset(3).assertIsNotSelected()
        search("Asset 2"); asset(2).assertIsSelected()
        search("")
        asset(1).assertIsNotSelected(); asset(4).assertIsNotSelected(); asset(2).assertIsSelected()
        modified(asset(4), Key.CtrlLeft)
        onNodeWithTag("steam_inventory_batch_sell").performScrollTo().performMouseInput { click() }
        onNodeWithTag("steam_sale_prices").assertExists()
        waitUntil(timeoutMillis = 15_000) { app.steamBatchQuotes.size == 2 && !app.steamNetworkBusy }
        onNodeWithTag("steam_sale_override_2").assertExists()
        onNodeWithTag("steam_sale_override_4").assertExists()
        onNodeWithTag("steam_sale_override_1").assertDoesNotExist()
        assertTrue(service.writes.isEmpty())
        onNodeWithTag("steam_sale_review").assertIsDisplayed().performMouseInput { click() }
        onNodeWithTag("steam_action_submit").assertIsNotEnabled()
        capture(onNodeWithTag("steam_action_review").captureToImage(), "inventory-reviewed")
        onNodeWithText("Cancel").performClick()
        assertTrue(service.writes.isEmpty())
        assertEquals(original, runBlocking { vault.getSecureItems() })
    }

    @Test fun changedConfirmationSnapshotAndBackgroundDiscardSelectionsAcrossSupportedLocales() {
        for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) withPage(language, 1.5f, twoAccounts = true) { app, service, vault ->
            confirmations(app)
            val original = runBlocking { vault.getSecureItems() }
            modified(row(1), Key.CtrlLeft); modified(row(4), Key.ShiftLeft)
            capturePage("${language.name.lowercase()}-selection")
            search("Trade 2"); row(2).assertIsSelected()
            assertEquals("steam", app.steamNetworkItemId)
            search("")
            row(1).assertIsNotSelected(); row(4).assertIsNotSelected(); row(2).assertIsSelected()
            runOnIdle {
                service.confirmationRows = service.confirmationRows.map { it.copy(nonce = it.nonce + "-new") }
                app.refreshSteamConfirmations("steam")
            }
            waitUntil(timeoutMillis = 15_000) { !app.steamNetworkBusy && app.steamConfirmations.all { it.nonce.endsWith("-new") } }
            row(2).assertIsNotSelected()
            modified(row(2), Key.CtrlLeft)
            row(2).performMouseInput { click(button = MouseButton.Secondary) }
            runOnIdle { app.updateSteamForeground(false) }; waitForIdle()
            onNodeWithTag("steam_batch_allow").assertDoesNotExist()
            onNodeWithTag("steam_action_review").assertDoesNotExist()
            assertTrue(service.writes.isEmpty())
            runOnIdle { app.updateSteamForeground(true); app.refreshSteamConfirmations("steam") }
            waitUntil(timeoutMillis = 15_000) { !app.steamNetworkBusy && app.steamConfirmations.size == 4 }
            row(2).assertIsNotSelected()
            modified(row(2), Key.CtrlLeft)
            closeSearch()
            switchAccount(app, "steam-other", "Synthetic other account")
            confirmations(app, "steam-other")
            row(2).assertIsNotSelected()
            onNodeWithTag("steam_batch_allow").assertDoesNotExist()
            switchAccount(app, "steam", "Synthetic mouse account")
            inventory(app)
            asset(1).assertIsDisplayed(); asset(3).assertIsDisplayed()
            val first = asset(1).fetchSemanticsNode().boundsInRoot
            val third = asset(3).fetchSemanticsNode().boundsInRoot
            val sideBySide = if (platformLanguageIsRtl(language)) third.right < first.left else third.left > first.right
            assertTrue(first.width > 200f && sideBySide, "Inventory grid must retain Row weights for $language")
            asset(3).performMouseInput { click(button = MouseButton.Secondary) }
            popup(selectLabel).assertIsNotEnabled()
            capturePage("${language.name.lowercase()}-inventory")
            capture(onNodeWithTag("desktop_item_context_menu").captureToImage(), "${language.name.lowercase()}-inventory-context")
            onNodeWithTag("desktop_item_context_menu").performKeyInput { pressKey(Key.Escape) }
            assertEquals(original, runBlocking { vault.getSecureItems() })
        }
    }

    @Test fun pointerRangeAcross101ConfirmationRowsCapsReviewAt100() = withPage(count = 101) { app, service, _ ->
        confirmations(app)
        modified(row(1), Key.CtrlLeft)
        modified(row(101).performScrollTo(), Key.ShiftLeft)
        row(101).assertIsNotSelected()
        row(101).performMouseInput { click(button = MouseButton.Secondary) }
        popup("Select").assertIsNotEnabled()
        onNodeWithTag("desktop_item_context_menu").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("steam_batch_allow").performScrollTo().performMouseInput { click() }
        onNode(hasText("Trade 100", substring = true) and hasAnyAncestor(isDialog())).assertExists()
        onNode(hasText("Trade 101", substring = true) and hasAnyAncestor(isDialog())).assertDoesNotExist()
        assertTrue(service.writes.isEmpty())
        onNodeWithTag("steam_action_submit").assertIsNotEnabled()
    }

    private fun ComposeUiTest.confirmations(app: VaultAppState, id: String = "steam") {
        runOnIdle { app.refreshSteamConfirmations(id) }
        waitUntil(timeoutMillis = 15_000) { !app.steamNetworkBusy && app.steamConfirmations.isNotEmpty() }
        row(1).assertExists()
    }
    private fun ComposeUiTest.inventory(app: VaultAppState) {
        closeSearch()
        onNodeWithTag("steam_online_menu").performMouseInput { click() }
        onNodeWithTag("steam_section_inventory").performMouseInput { click() }
        runOnIdle { app.refreshSteamInventory("steam") }
        waitUntil(timeoutMillis = 15_000) { !app.steamNetworkBusy && app.steamInventoryOverview != null }
        onNodeWithTag("steam_inventory_game_730_2").performMouseInput { click() }
        waitUntil(timeoutMillis = 15_000) { !app.steamNetworkBusy && app.steamInventoryPage != null }
        asset(1).assertExists()
    }
    private fun ComposeUiTest.row(id: Int) = onNodeWithTag("steam_confirmation_row_$id")
    private fun ComposeUiTest.asset(id: Int) = onNodeWithTag("steam_inventory_asset_$id")
    private fun ComposeUiTest.popup(label: String) = onNode(hasText(label) and hasAnyAncestor(isPopup()))
    private fun ComposeUiTest.switchAccount(app: VaultAppState, id: String, title: String) {
        onNodeWithTag("steam_source_menu").performMouseInput { click() }
        popup(title).performMouseInput { click() }
        waitUntil(timeoutMillis = 15_000) { app.steamNetworkItemId == id }
    }
    private fun ComposeUiTest.closeSearch() {
        if (onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()) {
            onNodeWithContentDescription(closeSearchLabel).performMouseInput { click() }
        }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("steam_online_menu").fetchSemanticsNodes().size == 1 }
    }
    private fun ComposeUiTest.search(query: String) {
        if (onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty()) {
            onNodeWithTag("secondary_search_action").performMouseInput { click() }
            waitUntil(timeoutMillis = 15_000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
        }
        onNode(hasSetTextAction()).performTextReplacement(query)
        waitForIdle()
    }
    private fun modified(node: SemanticsNodeInteraction, key: Key) {
        node.performMultiModalInput { key { keyDown(key) }; mouse { click() }; key { keyUp(key) } }
    }
    private fun ComposeUiTest.capturePage(name: String) = capture(
        onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_online_mouse_host"))).captureToImage(), name)
    private fun capture(bitmap: ImageBitmap, name: String) {
        val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x,y].toArgb())
        val folder = File(System.getProperty("monica.kmp.uiEvidenceDir"), "steam-online-mouse").also { it.mkdirs() }
        ImageIO.write(image, "png", File(folder, "$name.png"))
    }
    private fun withPage(language: VaultLanguage = VaultLanguage.ENGLISH, scale: Float = 1f, count: Int = 4, twoAccounts: Boolean = false,
        body: ComposeUiTest.(VaultAppState, Community, SecureVaultService) -> Unit) {
        val service = Community(count)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking {
            vault.create(PASSWORD)
            val account = VaultSecureItem(id = "steam", itemType = VaultSecureItemType.AUTHENTICATOR,
                title = "Synthetic mouse account", authenticator = VaultAuthenticatorData(
                    secret = "steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", otpType = VaultOtpType.STEAM,
                    accountName = "synthetic", steamId = "76561198000000000", steamDeviceId = "android:synthetic",
                    steamIdentitySecret = "aWRlbnRpdHk=", steamAccessToken = "synthetic-token"))
            vault.saveSecureItem(account, 100)
            if (twoAccounts) vault.saveSecureItem(account.copy(id = "steam-other", title = "Synthetic other account",
                authenticator = account.authenticator!!.copy(accountName = "other", steamId = "76561198000000001")), 100)
            vault.lock()
        }
        try { runDesktopComposeUiTest(width = 1100, height = 1100) {
            var state: VaultAppState? = null
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamCommunityService = service) }
                SideEffect { state = app }
                LaunchedEffect(Unit) { app.unlock(PASSWORD); app.selectDestination(VaultDestination.STEAM) }
                CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                    MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.DARK) {
                        val closeSearch = stringResource(Res.string.topbar_close_search)
                        val select = stringResource(Res.string.select)
                        SideEffect { closeSearchLabel = closeSearch; selectLabel = select }
                        if (app.isUnlocked) Box(Modifier.testTag("steam_online_mouse_host")) { SteamVaultScreen(app) }
                    } }
                }
            }
            waitUntil(timeoutMillis = 15_000) { state?.steamNetworkItemId == "steam" }
            body(state!!,service,vault)
        } } finally { vault.close() }
    }
    private class Community(count: Int) : SteamCommunityService by UnavailableSteamCommunityService {
        var confirmationRows = (1..count).map { SteamConfirmation("$it", "nonce-$it", "2", "Trade $it", "Item $it", "", 10) }
        val writes = mutableListOf<String>()
        val assets = (1..4).map { SteamInventoryItem(appId = 730, contextId = "2", assetId = "$it", classId = "$it", instanceId = "0", amount = 1,
            marketHashName = "Hash $it", name = "Asset $it", type = "Synthetic type", iconUrl = "",
            marketable = it != 3, tradable = it != 3, commodity = false, publisherFeePercent = .10) }
        override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = confirmationRows.toList()
        override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long): Boolean {
            writes += confirmation.id; return true
        }
        override suspend fun fetchInventoryOverview(session: SteamSession) = SteamInventoryOverview(
            listOf(SteamInventoryGame(730,"2","Synthetic game","Inventory","",4)),SteamWalletInfo.Fallback)
        override suspend fun fetchInventory(session: SteamSession, appId: Int, contextId: String, language: String, startAssetId: String?, count: Int) = SteamInventoryPage(assets,null,false,4)
        override suspend fun fetchMarketPrice(appId: Int, marketHashName: String, currency: Int) = SteamMarketPrice("$ 1.15","$ 1.15",1)
        override suspend fun fetchMarketHistory(session: SteamSession, appId: Int, marketHashName: String, points: Int) = emptyList<SteamMarketHistoryPoint>()
    }
    private companion object { const val PASSWORD = "master-password" }
}
