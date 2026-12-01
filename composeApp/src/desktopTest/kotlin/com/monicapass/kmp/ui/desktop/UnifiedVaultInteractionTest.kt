package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.*
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class UnifiedVaultInteractionTest {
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
        waitUntil { onAllNodesWithText("密码库").fetchSemanticsNodes().isNotEmpty() }
        capture("wide-zh")
    }

    @Test fun narrowWindowOpensSpecialLoginAndReturnsWithSearchIntact() = withUi(width = 390, fontScale = 1.5f) { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
        onNodeWithTag("unified-vault-list").performScrollToIndex(0)
        capture("compact-large")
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
        onNodeWithTag("workspace-crumb-category", useUnmergedTree = true).assertTextEquals("Work")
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
        onNodeWithTag("workspace-crumb-page").performClick()
        assertNull(app.vaultV2Preferences.categoryId)
    }

    @Test fun authenticatorWalletAndPasskeyOpenTheirOriginalDetailsAndLockRevokesOverview() = withUi { app, _ ->
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.unifiedVaultQuery = "Charlie" }
        onNodeWithTag("vault-inline-otp", useUnmergedTree = true).assertIsDisplayed()
        runOnIdle { app.updateUiCustomizationPreferences(app.uiCustomizationPreferences.copy(authenticatorCardHideCodeByDefault = true)) }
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

    private fun withUi(width: Int = 1180, fontScale: Float = 1f, block: ComposeUiTest.(VaultAppState, MutableState<Int>) -> Unit) {
        val locale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, language = "en", quickSetupCompleted = true, reduceAnimations = true))
            service.upsertCategory(VaultCategory("work", "Work"))
            service.upsert(VaultEntry("login", "Alpha login", "alice", "synthetic-secret", categoryId = "work", isFavorite = true))
            service.upsert(VaultEntry("backup", "Alpha backup", "alice", "synthetic-backup"))
            service.upsert(VaultEntry("wifi", "Foxtrot WiFi", "network", "synthetic-wifi", loginType = VaultEntry.LOGIN_TYPE_WIFI))
            service.upsert(VaultEntry("trash", "Deleted login", "user", "secret", isDeleted = true))
            service.saveSecureItem(VaultSecureItem("note", VaultSecureItemType.NOTE, "Bravo note", categoryId = "work", note = VaultNoteData("Synthetic note body")), 1L)
            service.saveSecureItem(VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "Charlie code", authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", "Example", "alice")), 1L)
            service.saveSecureItem(VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Delta card", bankCard = VaultBankCardData(cardNumber = "4111111111111111", cardholderName = "SYNTHETIC", expiryMonth = "12", expiryYear = "2030")), 1L)
            service.savePasskey(VaultPasskey("key", "credential", "example.invalid", "Echo passkey", "uid", "alice", "Echo passkey", publicKey = "public", privateKeyReference = "reference"), 1L)
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1180, height = 820) {
                var app: VaultAppState? = null
                val size = mutableStateOf(width)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        Box(Modifier.width(size.value.dp).fillMaxHeight()) {
                            App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, System::currentTimeMillis,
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

    private fun ComposeUiTest.capture(name: String) {
        val directory = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val bitmap = onNodeWithTag("workspace-status-host").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", File(directory, "vault-$name.png")))
    }
    companion object { const val MASTER = "Synthetic-Unified-Vault!" }
}
