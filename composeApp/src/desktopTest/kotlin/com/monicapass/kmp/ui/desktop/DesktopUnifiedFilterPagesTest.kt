@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.capturePageDesign
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.SavedKeePassConnection
import com.monicapass.kmp.providers.keepass.KeePassSource
import com.monicapass.kmp.providers.LocalKeePassGateway
import com.monicapass.kmp.providers.LocalKeePassSelection
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.runBlocking
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopUnifiedFilterPagesTest {
    @Test fun notesDesktopFilterUnifiesQuickTagsCategoriesWithinSelectedDatabase() = withUi { app ->
        runOnIdle { app.selectDestination(VaultDestination.NOTES) }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("note_filter_open").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-local").performClick()
        onNodeWithText("Work spec").assertIsDisplayed()
        onNodeWithText("Personal memo").assertIsDisplayed()

        onNodeWithTag("note_filter_open").performClick()
        onNodeWithTag("note_filter_menu").assertIsDisplayed()
        onNodeWithTag("note_filter_menu-sections").assertIsDisplayed()
        val allBounds = onNodeWithTag("note_filter_all").getUnclippedBoundsInRoot()
        val starBounds = onNodeWithTag("note_filter_starred").getUnclippedBoundsInRoot()
        assertEquals(allBounds.top, starBounds.top)
        assertTrue(allBounds.right <= starBounds.left)

        onNodeWithTag("note_filter_tag_urgent").performClick().assertIsSelected()
        onNodeWithTag("note_filter_menu").capturePageDesign("note_filter_menu")
        onNodeWithTag("note_filter_menu-active-count").assertIsDisplayed()
        onNodeWithTag("note_filter_clear-done").performClick()
        onNodeWithTag("note_filter_menu").assertDoesNotExist()
        onNodeWithText("Work spec").assertIsDisplayed()
        onNodeWithText("Personal memo").assertDoesNotExist()

        onNodeWithTag("note_filter_open").performClick()
        onNodeWithTag("note_filter_section_folders").performClick()
        onNodeWithTag("note_filter_menu-search").performTextInput("personal")
        onNodeWithTag("note_filter_category_work").assertDoesNotExist()
        onNodeWithTag("note_filter_category_personal").assertIsDisplayed().performClick().assertIsSelected()
        onNodeWithTag("note_filter_section_databases").assertDoesNotExist()
        assertEquals("local", app.secondarySourceKey(VaultDestination.NOTES))

        onNodeWithTag("note_filter_clear").performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.NOTES))
        onNodeWithTag("note_filter_clear-done").performClick()
        onNodeWithText("Work spec").assertIsDisplayed()
        onNodeWithText("Personal memo").assertIsDisplayed()
    }

    @Test fun walletDesktopFilterCombinesTypeQuickCategoryWithinSelectedDatabase() = withUi { app ->
        runOnIdle { app.selectDestination(VaultDestination.WALLET) }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("wallet_filter_open").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-local").performClick()
        onNodeWithText("Work card").assertIsDisplayed()
        onNodeWithText("Personal passport").assertIsDisplayed()

        onNodeWithTag("wallet_filter_open").performClick()
        onNodeWithTag("wallet_filter_menu").assertIsDisplayed()
        onNodeWithTag("wallet_filter_type_DOCUMENT").performClick().assertIsSelected()
        onNodeWithTag("wallet_filter_menu").capturePageDesign("wallet_filter_menu")
        onNodeWithTag("wallet_filter_clear-done").performClick()
        onNodeWithText("Personal passport").assertIsDisplayed()
        onNodeWithText("Work card").assertDoesNotExist()

        onNodeWithTag("wallet_filter_open").performClick()
        onNodeWithTag("wallet_filter_section_folders").performClick()
        onNodeWithTag("wallet_filter_menu-search").performTextInput("work")
        onNodeWithTag("wallet_filter_category_work").assertIsDisplayed().performClick().assertIsSelected()
        onNodeWithTag("wallet_filter_section_databases").assertDoesNotExist()
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))

        onNodeWithTag("wallet_filter_clear").performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))
        onNodeWithTag("wallet_filter_clear-done").performClick()
        onNodeWithText("Work card").assertIsDisplayed()
        onNodeWithText("Personal passport").assertIsDisplayed()
    }

    @Test fun authenticatorDesktopFilterUnifiesQuickCategoriesWithinSelectedDatabase() = withUi { app ->
        runOnIdle { app.selectDestination(VaultDestination.AUTHENTICATOR) }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("authenticator_filter_open").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-local").performClick()
        onNodeWithText("Work 2FA").assertIsDisplayed()
        onNodeWithText("Personal 2FA").assertIsDisplayed()

        onNodeWithTag("authenticator_filter_open").performClick()
        onNodeWithTag("authenticator_filter_menu").assertIsDisplayed()
        onNodeWithTag("authenticator_filter_favorites").performClick().assertIsSelected()
        onNodeWithTag("authenticator_filter_menu").capturePageDesign("authenticator_filter_menu")
        onNodeWithTag("authenticator_filter_clear-done").performClick()
        onNodeWithText("Work 2FA").assertIsDisplayed()
        onNodeWithText("Personal 2FA").assertDoesNotExist()

        onNodeWithTag("authenticator_filter_open").performClick()
        onNodeWithTag("authenticator_filter_section_folders").performClick()
        onNodeWithTag("authenticator_filter_menu-search").performTextInput("personal")
        onNodeWithTag("authenticator_filter_category_personal").assertIsDisplayed().performClick().assertIsSelected()
        onNodeWithTag("authenticator_filter_clear-done").performClick()
        onNodeWithText("Personal 2FA").assertIsDisplayed()
        onNodeWithText("Work 2FA").assertDoesNotExist()

        onNodeWithTag("authenticator_filter_open").performClick()
        onNodeWithTag("authenticator_filter_section_databases").assertDoesNotExist()
        assertEquals("local", app.secondarySourceKey(VaultDestination.AUTHENTICATOR))
        onNodeWithTag("authenticator_filter_clear").performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.AUTHENTICATOR))
        onNodeWithTag("authenticator_filter_clear-done").performClick()
        onNodeWithText("Work 2FA").assertIsDisplayed()
        onNodeWithText("Personal 2FA").assertIsDisplayed()
    }

    @Test fun passkeyAndLocalSteamDesktopFiltersUseCenteredPanelAndRespectDomainRules() = withUi { app ->
        runOnIdle { app.selectDestination(VaultDestination.PASSKEY) }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("passkey_filter_open").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-local").performClick()
        onNode(hasText("Work key") and hasClickAction()).assertIsDisplayed()
        onNode(hasText("Personal key") and hasClickAction()).assertIsDisplayed()

        onNodeWithTag("passkey_filter_open").performClick()
        onNodeWithTag("passkey_filter_menu").assertIsDisplayed()
        onNodeWithTag("passkey_filter_menu-search").performTextInput("work")
        onNodeWithTag("passkey_filter_category_work").assertIsDisplayed().performClick().assertIsSelected()
        onNodeWithTag("passkey_filter_clear-done").performClick()
        onNode(hasText("Work key") and hasClickAction()).assertIsDisplayed()
        onNode(hasText("Personal key") and hasClickAction()).assertDoesNotExist()

        onNodeWithTag("passkey_filter_open").performClick()
        onNodeWithTag("passkey_filter_section_databases").assertDoesNotExist()
        assertEquals("local", app.secondarySourceKey(VaultDestination.PASSKEY))
        onNodeWithTag("passkey_filter_clear").performClick()
        onNodeWithTag("passkey_filter_clear-done").performClick()

        runOnIdle { app.selectDestination(VaultDestination.STEAM) }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("steam_category_filter").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("steam_category_filter").performClick()
        onNodeWithTag("steam_filter_menu").assertIsDisplayed()
        onNodeWithTag("steam_filter_cloud").assertDoesNotExist()
        onNodeWithText("Uncategorized").assertDoesNotExist()
        onNodeWithTag("steam_filter_work").assertIsDisplayed().performClick().assertIsSelected()
        onNodeWithTag("steam_filter_section_databases").assertDoesNotExist()
        assertEquals("local", app.secondarySourceKey(VaultDestination.STEAM))
        onNodeWithTag("steam_filter_clear").performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.STEAM))
        onNodeWithTag("steam_filter_clear-done").performClick()
        onNodeWithTag("steam_filter_menu").assertDoesNotExist()
    }

    @Test fun passkeyRangeFollowsSortAndDropsHiddenRowsBeforeFavorite() = withUi { app ->
        runOnIdle { app.selectDestination(VaultDestination.PASSKEY) }
        val work = onNodeWithTag("passkey-row-pk-work")
        val personal = onNodeWithTag("passkey-row-pk-personal")
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("passkey-row-pk-work").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(personal.fetchSemanticsNode().boundsInRoot.top < work.fetchSemanticsNode().boundsInRoot.top)
        onNodeWithTag("passkey_filter_open").performClick()
        onNodeWithTag("passkey_filter_section_quick").performClick()
        onNodeWithTag("passkey_sort_recent").performClick().assertIsSelected()
        onNodeWithTag("passkey_filter_menu").capturePageDesign("passkey_filter_menu")
        onNodeWithTag("passkey_filter_clear-done").performClick()
        assertTrue(work.fetchSemanticsNode().boundsInRoot.top < personal.fetchSemanticsNode().boundsInRoot.top)
        work.performMultiModalInput { key { keyDown(Key.CtrlLeft) }; mouse { click() }; key { keyUp(Key.CtrlLeft) } }
        personal.performMultiModalInput { key { keyDown(Key.ShiftLeft) }; mouse { click() }; key { keyUp(Key.ShiftLeft) } }
        onNodeWithTag("passkey_selection_count").assertTextEquals("2")
        assertNull(app.passkeyDetailItemId)
        onRoot().capturePageDesign("passkey-range")
        personal.performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithTag("desktop_menu_scope").assertTextEquals("2 items selected")
        onNode(hasText("Open details") and hasAnyAncestor(isPopup())).assertIsNotEnabled()
        onNode(hasText("Select item") and hasAnyAncestor(isPopup())).performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("passkey_filter_open").performClick()
        onNodeWithTag("passkey_filter_category_work").performClick()
        onNodeWithTag("passkey_filter_clear-done").performClick()
        personal.assertDoesNotExist()
        onNodeWithTag("passkey_selection_count").assertTextEquals("1")
        onNodeWithTag("passkey_selection_favorite").performClick()
        waitUntil(timeoutMillis = 15_000) { app.passkeys.any { it.isFavorite } }
        assertEquals(listOf("pk-work"), app.passkeys.filter { it.isFavorite }.map { it.id })
        onNodeWithTag("passkey_selection_bar").assertDoesNotExist()
        onNodeWithTag("passkey_filter_open").performClick()
        onNodeWithTag("passkey_filter_clear").performClick()
        onNodeWithTag("passkey_filter_section_quick").performClick()
        onNodeWithTag("passkey_filter_favorites").performClick().assertIsSelected()
        onNodeWithTag("passkey_filter_clear-done").performClick()
        personal.assertDoesNotExist()
        work.performClick()
        onNodeWithTag("passkey_detail_favorite").performClick()
        waitUntil(timeoutMillis = 15_000) { app.passkeys.none { it.isFavorite } }
    }

    private fun withUi(block: ComposeUiTest.(VaultAppState) -> Unit) {
        val locale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            service.saveProviderConnections(
                ProviderConnections(localKeePass = listOf(SavedKeePassConnection("synthetic", "Synthetic external vault", "synthetic-unused.kdbx"))),
                service.sessionGeneration,
                ProviderConnections(),
            )
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 5, language = "en", quickSetupCompleted = true, reduceAnimations = true))
            service.upsertCategory(VaultCategory("work", "Work", sortOrder = 0))
            service.upsertCategory(VaultCategory("personal", "Personal", sortOrder = 1))
            service.upsertCategory(VaultCategory("cloud", "Cloud Only", sortOrder = 2, bitwardenVaultId = 1L))
            service.saveSecureItem(
                VaultSecureItem("note-work", VaultSecureItemType.NOTE, "Work spec", categoryId = "work", isFavorite = true, note = VaultNoteData("Body", tags = listOf("urgent"))),
                1L,
            )
            service.saveSecureItem(
                VaultSecureItem("note-personal", VaultSecureItemType.NOTE, "Personal memo", categoryId = "personal", note = VaultNoteData("Body", tags = listOf("home"))),
                2L,
            )
            service.saveSecureItem(
                VaultSecureItem("otp-work", VaultSecureItemType.AUTHENTICATOR, "Work 2FA", categoryId = "work", isFavorite = true, authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", "Example", "work")),
                3L,
            )
            service.saveSecureItem(
                VaultSecureItem("otp-personal", VaultSecureItemType.AUTHENTICATOR, "Personal 2FA", categoryId = "personal", authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", "Example", "personal")),
                4L,
            )
            service.saveSecureItem(
                VaultSecureItem(
                    "card-work",
                    VaultSecureItemType.BANK_CARD,
                    "Work card",
                    categoryId = "work",
                    isFavorite = true,
                    bankCard = VaultBankCardData(cardNumber = "4111111111111111", cardholderName = "SYNTHETIC", expiryMonth = "12", expiryYear = "2030"),
                ),
                5L,
            )
            service.saveSecureItem(
                VaultSecureItem(
                    "doc-personal",
                    VaultSecureItemType.DOCUMENT,
                    "Personal passport",
                    categoryId = "personal",
                    document = VaultDocumentData(VaultDocumentType.PASSPORT, "P123456", "Synthetic Person"),
                ),
                6L,
            )
            service.saveSecureItem(
                VaultSecureItem(
                    "steam-work",
                    VaultSecureItemType.AUTHENTICATOR,
                    "Steam Main",
                    categoryId = "work",
                    authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", "Steam", "main", otpType = VaultOtpType.STEAM),
                ),
                7L,
            )
            service.savePasskey(
                VaultPasskey("pk-work", "cred-1", "work.invalid", "Work key", "u1", "alice", "Work key", publicKey = "pub", privateKeyReference = "ref", categoryId = "work", lastUsedAtEpochMillis = 42L),
                8L,
            )
            service.savePasskey(
                VaultPasskey("pk-personal", "cred-2", "home.invalid", "Personal key", "u2", "bob", "Personal key", publicKey = "pub", privateKeyReference = "ref", categoryId = "personal"),
                9L,
            )
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1180, height = 820) {
                var app: VaultAppState? = null
                setContent {
                    Box(Modifier.width(1180.dp).fillMaxHeight()) {
                        App(
                            service,
                            UnavailableExchangeFileGateway,
                            UnavailableRemoteTransportFactory,
                            System::currentTimeMillis,
                            localKeePassGateway = object : LocalKeePassGateway {
                                override val available = true
                                override suspend fun choose(create: Boolean): LocalKeePassSelection? = null
                                override fun source(location: String): KeePassSource = error("Fixture must not open a file")
                            },
                            desktopWorkspaceEnabled = true,
                            onStateReady = { app = it },
                        )
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) {
                    app?.isUnlocked == true && onAllNodesWithTag("workspace-status-host").fetchSemanticsNodes().isNotEmpty()
                }
                block(app!!)
            }
        } finally {
            service.close()
            java.util.Locale.setDefault(locale)
        }
    }

    companion object {
        private const val MASTER = "Synthetic-Unified-Filters!"
    }
}
