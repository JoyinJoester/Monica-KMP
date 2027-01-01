package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.util.Locale
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SteamOnlineInteractionTest {
    @Test fun marketSelectionCancelsOnlyReviewedListingsAndSessionRefreshHasAnEntry() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1100, height = 1100) {
            val rows = (1..3).map { SteamMarketListing("$it", 730, "2", "$it", "Test $it", "示例挂单 $it", "", 100, 15, 10, true) }
            val cancelled = mutableListOf<String>()
            var refreshes = 0
            val service = object : SteamCommunityService by UnavailableSteamCommunityService {
                override suspend fun fetchMyListings(session: SteamSession, start: Int, count: Int) = SteamMarketListingsPage(rows, 3, 3, false)
                override suspend fun cancelMarketListing(session: SteamSession, listing: SteamMarketListing): Boolean { cancelled += listing.listingId; return true }
            }
            val authentication = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
                override suspend fun refreshSession(steamId: String, refreshToken: String): SteamAuthenticatedSession {
                    refreshes++; return SteamAuthenticatedSession(steamId, "alice", "updated-access", "updated-refresh")
                }
            }
            val vault = syntheticVault()
            var state: VaultAppState? = null
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamCommunityService = service, steamAuthenticationService = authentication) }
                SideEffect { state = app }; LaunchedEffect(Unit) { app.unlock("master-password") }
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.DARK) {
                    if (app.isUnlocked) SteamVaultScreen(app)
                } }
            }
            waitUntil(timeoutMillis = 15_000) { state?.steamNetworkItemId == "steam" }
            onNodeWithTag("steam_online_menu").performClick(); onNodeWithText("市场").performClick()
            onNodeWithTag("steam_online_refresh").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamMarketListings != null }
            onNodeWithTag("steam_market_select_1").performScrollTo().performClick()
            onNodeWithTag("steam_market_select_3").performScrollTo().performClick()
            onNodeWithTag("steam_market_batch_cancel").performScrollTo().performClick()
            onNode(hasText("示例挂单 1", substring = true) and hasAnyAncestor(isDialog())).assertExists()
            onNode(hasText("示例挂单 2", substring = true) and hasAnyAncestor(isDialog())).assertDoesNotExist()
            onNodeWithTag("steam_action_password").performScrollTo().performTextInput("master-password")
            onNodeWithTag("steam_action_submit").performClick()
            waitUntil(timeoutMillis = 15_000) { cancelled.size == 2 && !state!!.steamNetworkBusy }
            assertEquals(listOf("1", "3"), cancelled)
            onNodeWithTag("steam_online_menu").performClick(); onNodeWithText("账号安全").performClick()
            onNodeWithTag("steam_session_refresh").performClick()
            waitUntil(timeoutMillis = 15_000) { refreshes == 1 && !state!!.steamAuthBusy }
            assertEquals("updated-access", state!!.secureItems.single().authenticator!!.steamAccessToken)
            assertNull(state!!.steamMarketListings)
            capture("steam-session-security-zh-dark")
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }
    @Test fun inventoryBatchReviewsPresetAndIndividualPriceBeforeEachSale() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1100, height = 1100) {
            val wallet = SteamWalletInfo.Fallback.copy(currency = 23)
            val items = (1..2).map { SteamInventoryItem(730, "2", "$it", "$it", "0", 2,
                "Synthetic $it", "示例物品 $it", "示例库存", "https://steamstatic.com/synthetic-$it", true, true, false, .10) }
            val sales = mutableListOf<Pair<String, Int>>()
            var imageReads = 0
            val image = java.awt.image.BufferedImage(120, 96, java.awt.image.BufferedImage.TYPE_INT_RGB)
            image.createGraphics().let { g -> g.color = java.awt.Color(0x355987); g.fillRect(0, 0, 120, 96)
                g.color = java.awt.Color(0xB7CCEA); g.fillRoundRect(20, 20, 80, 56, 12, 12); g.dispose() }
            val imageBytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
            val service = object : SteamCommunityService by UnavailableSteamCommunityService {
                override suspend fun fetchItemImage(url: String): ByteArray { imageReads++; return imageBytes.copyOf() }
                override suspend fun fetchInventoryOverview(session: SteamSession) = SteamInventoryOverview(
                    (1..3).map { SteamInventoryGame(730, it.toString(), "合成游戏", "库存 $it", "", 4) }, wallet,
                )
                override suspend fun fetchInventory(session: SteamSession, appId: Int, contextId: String, language: String, startAssetId: String?, count: Int) = SteamInventoryPage(items, null, false, 4)
                override suspend fun fetchMarketPrice(appId: Int, marketHashName: String, currency: Int) = SteamMarketPrice(if (marketHashName.endsWith("1")) "¥ 1.15" else "¥ 2.30", "¥ 3.45", 1)
                override suspend fun fetchMarketHistory(session: SteamSession, appId: Int, marketHashName: String, points: Int) = emptyList<SteamMarketHistoryPoint>()
                override suspend fun sellInventoryItem(session: SteamSession, item: SteamInventoryItem, priceReceive: Int): SteamMarketSellResult {
                    sales += item.assetId to priceReceive; return SteamMarketSellResult(true, true, null)
                }
            }
            val vault = syntheticVault()
            var state: VaultAppState? = null
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamCommunityService = service) }
                SideEffect { state = app }; LaunchedEffect(Unit) { app.unlock("master-password") }
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                    if (app.isUnlocked) SteamVaultScreen(app)
                } }
            }
            waitUntil(timeoutMillis = 15_000) { state?.steamNetworkItemId == "steam" }
            onNodeWithTag("steam_online_menu").performClick(); onNodeWithText("库存").performClick()
            onNodeWithTag("steam_online_refresh").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamInventoryOverview != null }
            onNodeWithTag("steam_inventory_games").performMouseInput { click() }
            onNodeWithTag("steam_inventory_game_730_2").assertIsDisplayed().performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamInventoryPage != null }
            waitUntil(timeoutMillis = 15_000) { imageReads == 2 }
            waitForIdle()
            capture("steam-inventory-grid-zh-light")
            onNodeWithTag("steam_selection_start").performClick(); onNodeWithTag("steam_select_all").performClick()
            onNodeWithTag("steam_inventory_batch_sell").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamBatchQuotes.size == 2 && !state!!.steamNetworkBusy }
            onNodeWithTag("steam_sale_modes").performScrollTo().performMouseInput { click() }
            onNodeWithTag("steam_sale_mode_MANUAL").performClick()
            onNodeWithTag("steam_sale_manual").assertExists()
            onNodeWithTag("steam_sale_modes").performScrollTo().performMouseInput { click() }
            onNodeWithTag("steam_sale_mode_LOWEST_LISTING").performClick()
            onNodeWithTag("steam_sale_manual").assertDoesNotExist()
            onNodeWithTag("steam_sale_override_2").performScrollTo().performTextInput("3.00")
            capture("steam-sale-prices-zh-light")
            onNodeWithTag("steam_sale_review").performClick()
            onNode(hasText("CNY 1.00", substring = true) and hasAnyAncestor(isDialog())).assertExists()
            onNode(hasText("CNY 3.00", substring = true) and hasAnyAncestor(isDialog())).assertExists()
            assertTrue(sales.isEmpty())
            onNodeWithTag("steam_action_password").performScrollTo().performTextInput("master-password")
            capture("steam-sale-review-zh-light")
            onNodeWithTag("steam_action_submit").performClick()
            waitUntil(timeoutMillis = 15_000) { sales.size == 2 && !state!!.steamNetworkBusy }
            assertEquals(listOf("1" to 100, "2" to 300), sales)
            assertEquals(listOf(1, 1), state!!.steamInventoryPage!!.items.map { it.amount })
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }
    @Test fun batchReviewUsesActualThemeAcrossFiveLocalesAndBothContrasts() {
        val previous = Locale.getDefault()
        try {
            for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
                for (dark in listOf(false, true)) runDesktopComposeUiTest(width = 1000, height = 1000) {
                    val writes = mutableListOf<String>()
                    val rows = (1..3).map { SteamConfirmation("$it", "nonce-$it", "2", "Synthetic trade $it", "Synthetic item $it", "", 10) }
                    val service = object : SteamCommunityService by UnavailableSteamCommunityService {
                        override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = rows
                        override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long): Boolean {
                            writes += confirmation.id; return true
                        }
                    }
                    val vault = syntheticVault()
                    var state: VaultAppState? = null
                    setContent {
                        val scope = rememberCoroutineScope()
                        val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamCommunityService = service) }
                        SideEffect { state = app }
                        LaunchedEffect(Unit) { app.unlock("master-password") }
                        CompositionLocalProvider(LocalDensity provides Density(1f, if (dark) 1.5f else 1f)) {
                            MonicaResourceProvider(language) { MonicaTheme(themeMode = if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                                if (app.isUnlocked) SteamVaultScreen(app)
                            } }
                        }
                    }
                    waitUntil(timeoutMillis = 15_000) { state?.steamNetworkItemId == "steam" }
                    onNodeWithTag("steam_online_refresh").performClick()
                    waitUntil(timeoutMillis = 15_000) { state!!.steamConfirmations.size == 3 }
                    onNodeWithTag("steam_selection_start").performClick()
                    onNodeWithTag("steam_select_all").performClick()
                    onNodeWithTag("steam_confirmation_row_1").assertIsSelected()
                    capture("steam-batch-${language.preferenceValue}-${if (dark) "dark-large" else "light"}")
                    onNodeWithTag("steam_batch_allow").performClick()
                    onNode(hasText("Synthetic trade 1", substring = true) and hasAnyAncestor(isDialog())).assertExists()
                    onNode(hasText("Synthetic trade 3", substring = true) and hasAnyAncestor(isDialog())).assertExists()
                    assertTrue(writes.isEmpty())
                    onNodeWithTag("steam_action_submit").assertIsNotEnabled()
                    onNodeWithTag("steam_action_password").performScrollTo().performTextInput("master-password")
                    capture("steam-batch-review-${language.preferenceValue}-${if (dark) "dark-large" else "light"}")
                    onNodeWithTag("steam_action_submit").performClick()
                    waitUntil(timeoutMillis = 15_000) { writes.size == 3 && !state!!.steamNetworkBusy }
                    assertEquals(listOf("1", "2", "3"), writes)
                    assertTrue(state!!.steamOperations.pending.isEmpty())
                    vault.close()
                }
            }
        } finally { Locale.setDefault(previous) }
    }

    @Test fun deviceRevokeRequiresBothPasswordsAndOnlySubmitsReviewedDevice() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1000, height = 1000) {
            val device = SteamAuthorizedDevice("987", "Synthetic PC", 2, true, null, null, false)
            val submitted = mutableListOf<String>()
            val security = object : SteamAccountSecurityService by UnavailableSteamAccountSecurityService {
                override suspend fun authorizedDevices(session: SteamSession) = listOf(device)
            }
            val authentication = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
                override suspend fun revokeDevice(session: SteamSession, tokenId: String, accountName: String, password: String) {
                    assertEquals("alice", accountName); assertEquals("synthetic-steam-password", password)
                    submitted += tokenId
                }
            }
            val vault = syntheticVault()
            var state: VaultAppState? = null
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L },
                    steamAccountSecurityService = security, steamAuthenticationService = authentication) }
                SideEffect { state = app }; LaunchedEffect(Unit) { app.unlock("master-password") }
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                    if (app.isUnlocked) SteamVaultScreen(app)
                } }
            }
            waitUntil(timeoutMillis = 15_000) { state?.steamNetworkItemId == "steam" }
            onNodeWithTag("steam_online_menu").performClick()
            onNodeWithText("账号安全").performClick()
            onNodeWithTag("steam_devices_refresh").performScrollTo().performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamAuthorizedDevices.size == 1 }
            onNodeWithTag("steam_device_revoke_987").performScrollTo().performClick()
            onNodeWithTag("steam_revoke_submit").assertIsNotEnabled()
            onNodeWithTag("steam_revoke_password").performScrollTo().performTextInput("synthetic-steam-password")
            onNodeWithTag("steam_revoke_submit").assertIsNotEnabled()
            onNodeWithTag("steam_revoke_master").performScrollTo().performTextInput("master-password")
            capture("steam-device-revoke-zh-light")
            assertTrue(submitted.isEmpty())
            onNodeWithTag("steam_revoke_submit").performClick()
            waitUntil(timeoutMillis = 15_000) { submitted.isNotEmpty() && !state!!.steamNetworkBusy }
            assertEquals(listOf("987"), submitted)
            assertTrue(state!!.steamAuthorizedDevices.isEmpty()); assertTrue(state!!.steamOperations.pending.isEmpty())
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }

    private fun syntheticVault(): SecureVaultService = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000)).also { vault ->
        runBlocking {
            vault.create("master-password")
            vault.saveSecureItem(VaultSecureItem(id = "steam", itemType = VaultSecureItemType.AUTHENTICATOR, title = "Synthetic account",
                authenticator = VaultAuthenticatorData(secret = "steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", otpType = VaultOtpType.STEAM,
                    accountName = "alice", steamId = "76561198000000000", steamDeviceId = "android:synthetic", steamIdentitySecret = "aWRlbnRpdHk=",
                    steamAccessToken = "synthetic", steamRefreshToken = "synthetic-refresh", steamSharedSecretBase64 = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=")), 100)
            vault.lock()
        }
    }
    @Test fun localEntryKeepsItsFeaturesAndOnlineMutationRequiresReviewAndPassword() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1100, height = 1050) {
            var writes = 0
            val confirmation = SteamConfirmation("42", "nonce", "2", "Synthetic confirmation", "Synthetic item", "", 10)
            val service = object : SteamCommunityService by UnavailableSteamCommunityService {
                override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = listOf(confirmation)
                override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long): Boolean {
                    writes++; error("synthetic lost response")
                }
            }
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            runBlocking {
                vault.create("master-password")
                vault.saveSecureItem(VaultSecureItem(id = "steam", itemType = VaultSecureItemType.AUTHENTICATOR, title = "Synthetic account",
                    authenticator = VaultAuthenticatorData(secret = "steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", otpType = VaultOtpType.STEAM,
                        steamId = "76561198000000000", steamDeviceId = "android:synthetic", steamIdentitySecret = "aWRlbnRpdHk=", steamAccessToken = "synthetic")), 100)
                vault.lock()
            }
            var state: VaultAppState? = null
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamCommunityService = service) }
                SideEffect { state = app }
                LaunchedEffect(Unit) { app.unlock("master-password") }
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                        if (app.isUnlocked) SteamDesktopDestination(app)
                    } }
                }
            }
            waitUntil(timeoutMillis = 15_000) { state?.isUnlocked == true }
            onNodeWithTag("steam_add").assertExists()
            onNodeWithTag("steam_online_open").performClick()
            onNodeWithTag("steam_online_refresh").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamConfirmations.isNotEmpty() }
            onNodeWithTag("steam_confirmation_row_42").performScrollTo().performClick()
            onNodeWithTag("steam_confirmation_allow_42").performClick()
            onNodeWithTag("steam_action_review").assertExists()
            onNodeWithTag("steam_action_submit").assertIsNotEnabled()
            assertEquals(0, writes)
            capture("steam-android-action-review")
            onNodeWithTag("steam_action_password").performTextInput("master-password")
            onNodeWithTag("steam_action_submit").performClick()
            waitUntil(timeoutMillis = 15_000) { writes == 1 && !state!!.steamNetworkBusy }
            assertEquals(1, state!!.steamOperations.pending.size)
            onNodeWithTag("steam_pending_review").assertIsNotEnabled()
            onNodeWithTag("steam_confirmation_row_42").assertIsNotEnabled()
            capture("steam-android-pending-action")
            onNodeWithTag("steam_online_back").performClick()
            onNodeWithTag("steam_add").assertExists()
            assertEquals(1, writes)
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }

    @Test fun securityRouteReadsQrBeforeApprovalAndBackgroundClearsThePasswordReview() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1100, height = 1050) {
            val login = SteamPendingLogin("123", 1, "192.0.2.1", "Test city", "XX", "Synthetic PC")
            var reads = 0; var writes = 0
            val security = object : SteamAccountSecurityService by UnavailableSteamAccountSecurityService {
                override suspend fun inspectQr(session: SteamSession, raw: String): SteamPendingLogin { reads++; return login }
                override suspend fun respondLogin(session: SteamSession, login: SteamPendingLogin, approve: Boolean) { writes++ }
            }
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            runBlocking {
                vault.create("master-password")
                vault.saveSecureItem(VaultSecureItem(id = "steam", itemType = VaultSecureItemType.AUTHENTICATOR, title = "Synthetic account",
                    authenticator = VaultAuthenticatorData(secret = "steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", otpType = VaultOtpType.STEAM,
                        steamId = "76561198000000000", steamDeviceId = "android:synthetic", steamIdentitySecret = "aWRlbnRpdHk=", steamAccessToken = "synthetic",
                        steamSharedSecretBase64 = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", steamRevocationCode = "R12345")), 100)
                vault.lock()
            }
            var state: VaultAppState? = null
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamAccountSecurityService = security) }
                SideEffect { state = app }
                LaunchedEffect(Unit) { app.unlock("master-password") }
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                        if (app.isUnlocked) SteamVaultScreen(app)
                    } }
                }
            }
            waitUntil(timeoutMillis = 15_000) { state?.steamNetworkItemId == "steam" }
            onNodeWithTag("steam_online_menu").performClick()
            onNodeWithText("Account security").performClick()
            onNodeWithTag("steam_approval_qr").performTextInput("https://s.team/q/1/123")
            assertEquals(0, reads); assertEquals(0, writes)
            onNodeWithTag("steam_approval_inspect").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamPendingLogins.size == 1 }
            assertEquals(1, reads); assertEquals(0, writes)
            capture("steam-android-security-preview")
            onNodeWithTag("steam_login_details_123").performScrollTo().performClick()
            onNodeWithTag("steam_login_approve_123").performClick()
            onNodeWithTag("steam_action_password").performTextInput("master-password")
            runOnIdle {
                state!!.updateSteamForeground(false)
                assertEquals("steam", state!!.steamNetworkItemId)
            }
            waitForIdle()
            onNodeWithTag("steam_action_review").assertDoesNotExist()
            assertEquals(0, writes); assertTrue(state!!.steamPendingLogins.isEmpty())
            runOnIdle { state!!.updateSteamForeground(true) }
            onNodeWithTag("steam_authenticator_remove").performScrollTo().performClick()
            onNodeWithTag("steam_action_submit").assertIsNotEnabled()
            capture("steam-android-remove-review")
            onNodeWithText("Cancel").performClick()
            assertEquals(0, writes)
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }

    private fun ComposeUiTest.capture(name: String) {
        val bitmap = (if (onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) onNode(isDialog()) else onRoot()).captureToImage(); val pixels = bitmap.toPixelMap()
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
        val dir = java.io.File(System.getProperty("monica.kmp.uiEvidenceDir")); dir.mkdirs()
        javax.imageio.ImageIO.write(image, "png", java.io.File(dir, "$name.png"))
    }
}
