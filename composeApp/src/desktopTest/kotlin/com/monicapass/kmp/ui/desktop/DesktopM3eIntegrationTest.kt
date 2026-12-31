package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.settings.TrashSettingsRow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.DesktopDetailActionBar
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.settings.SettingsControlRow
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopM3eIntegrationTest {
    @Test fun trashContextActionsDispatchOnlyTheRequestedRow() = runDesktopComposeUiTest(width = 380, height = 450) {
        val actions = mutableListOf<String>()
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                MonicaTheme(VaultThemeMode.LIGHT) {
                    Column {
                        for (title in listOf("Alpha", "Beta")) {
                            TrashSettingsRow(title, "Note", onRestore = { actions += "restore $title" },
                                onDelete = { actions += "confirm $title" })
                        }
                    }
                }
            }
        }
        onNodeWithText("Beta").performMouseInput { click(button = MouseButton.Secondary) }
        onNode(hasText("Permanent delete") and hasAnyAncestor(isPopup())).performClick()
        onNodeWithText("Alpha").performMouseInput { click(button = MouseButton.Secondary) }
        onNode(hasText("Restore") and hasAnyAncestor(isPopup())).performClick()
        assertEquals(listOf("confirm Beta", "restore Alpha"), actions)
    }

    @Test fun narrowFooterKeepsEveryActionReachable() = footer(280, 1f)
    @Test fun largeTextFooterKeepsEveryActionReachable() = footer(360, 1.6f)
    @Test fun longPrimaryLabelKeepsEveryActionReachable() = footer(360, 1f)

    @Test fun standalonePrimaryRemainsReachableWithLargeTextAndSeveralSecondaryActions() =
        runDesktopComposeUiTest(width = 260, height = 200) {
            var editCount = 0
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                    MonicaTheme(VaultThemeMode.LIGHT) {
                        DesktopDetailActionBar(
                            actions = List(4) { ActionStripItem(MonicaIcons.Action.link, "Link $it", {}) },
                            primaryAction = ActionStripItem(MonicaIcons.Action.edit, "Edit", { editCount++ }),
                        )
                    }
                }
            }
            repeat(4) { onNodeWithContentDescription("Link $it").assertIsDisplayed() }
            onNodeWithContentDescription("Edit").assertIsDisplayed().performMouseInput { click() }
            assertEquals(1, editCount)
        }

    private fun footer(width: Int, fontScale: Float) = runDesktopComposeUiTest(width = width, height = 240) {
        val clicked = mutableListOf<String>()
        val labels = listOf("Favorite", "View the password linked to this passkey", "Unlink", "Delete")
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MonicaTheme(VaultThemeMode.LIGHT) {
                    val actions = labels.map { label -> ActionStripItem(MonicaIcons.Action.edit, label, { clicked += label }) }
                    DesktopDetailActionBar(actions, actions[1], Modifier.testTag("footer"))
                }
            }
        }
        val host = onNodeWithTag("footer").getUnclippedBoundsInRoot()
        assertTrue(host.bottom - host.top <= 72.dp, "Long labels must not inflate a desktop footer into a tall oval")
        val bounds = labels.map { label ->
            val action = onNode(hasContentDescription(label) and hasClickAction())
            action.assertIsDisplayed()
            val rect = action.getUnclippedBoundsInRoot()
            assertTrue(rect.left >= host.left && rect.right <= host.right, "$label must fit in the footer: $rect / $host")
            assertTrue(rect.right - rect.left >= 40.dp && rect.bottom - rect.top >= 40.dp, "$label needs a usable pointer target")
            action.performMouseInput { click() }
            rect
        }
        bounds.forEachIndexed { i, a -> bounds.drop(i + 1).forEach { b ->
            assertTrue(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top, "Footer actions must not overlap")
        } }
        assertEquals(labels, clicked)
        capture(onNodeWithTag("footer").captureToImage(), "footer-$width-$fontScale")
    }

    @Test fun reducedMotionMakesSettingsHoverSettleOnTheFirstFrame() = runDesktopComposeUiTest(width = 420, height = 180) {
        setContent { CompositionLocalProvider(LocalDesktopMotionEnabled provides false) {
            MonicaTheme(VaultThemeMode.LIGHT) {
                Box(Modifier.fillMaxWidth().testTag("settings-row")) {
                    SettingsControlRow(MonicaIcons.Action.edit, "Theme", "Synthetic preference")
                }
            }
        } }
        val row = onNodeWithTag("settings-row")
        val idle = row.captureToImage().toPixelMap()[200, 8]
        mainClock.autoAdvance = false
        row.performMouseInput { enter(center) }
        mainClock.advanceTimeByFrame()
        val first = row.captureToImage().toPixelMap()[200, 8]
        mainClock.advanceTimeBy(400)
        val settled = row.captureToImage().toPixelMap()[200, 8]
        assertNotEquals(idle, settled)
        assertEquals(settled, first, "Reduce animations must include the new settings hover fill")
        mainClock.autoAdvance = true
    }

    @Test fun lightDesktopPagesKeepDockedActionsAndCaptureTheirLayout() = pages(false, 1f)
    @Test fun darkDesktopPagesKeepDockedActionsAndCaptureTheirLayout() = pages(true, 1f)
    @Test fun largeTextDesktopPagesKeepDockedActionsAndCaptureTheirLayout() = pages(false, 1.5f)
    @Test fun oledDesktopKeepsReadableContainersAboveItsBlackCanvas() = pages(true, 1f, oled = true)

    private fun pages(dark: Boolean, fontScale: Float, oled: Boolean = false) {
        val locale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking {
            assertEquals(VaultCreateResult.Success, service.create(MASTER))
            service.saveUiPreferences(VaultUiPreferences(language = "en", quickSetupCompleted = true, reduceAnimations = true))
            service.upsert(VaultEntry("login", "Example account", "alice@example.invalid", "weak", website = "http://example.invalid"))
            service.saveSecureItem(VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Travel card",
                bankCard = VaultBankCardData("4111111111111111", "ALICE EXAMPLE", "12", "2030", cvv = "123")), 1)
            service.saveSecureItem(VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "Example ID",
                authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", "Example ID", "alice@example.invalid", digits = 10)), 1)
            service.saveSecureItem(VaultSecureItem("note", VaultSecureItemType.NOTE, "Travel plans",
                note = VaultNoteData("## Saturday\n\n- [ ] Check in online\n- [ ] Download the boarding pass", tags = listOf("travel", "personal"), isMarkdown = true)), 1_790_000_000_000)
            service.savePasskey(VaultPasskey("key", "credential", "example.invalid", "Example account", "uid", "alice", "Alice Example",
                publicKey = "synthetic-public", privateKeyReference = "synthetic-reference"), 1)
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1180, height = 900) {
                var app: VaultAppState? = null
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                            desktopWorkspaceEnabled = true, onStateReady = { app = it })
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true && app?.isBusy == false }
                runOnIdle {
                    app!!.updateThemeMode(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT)
                    app!!.updateOledPureBlackEnabled(oled)
                }
                val suffix = "${if (oled) "oled" else if (dark) "dark" else "light"}-$fontScale"
                for (destination in listOf(VaultDestination.PASSWORDS, VaultDestination.WALLET, VaultDestination.PASSKEY,
                    VaultDestination.AUTHENTICATOR, VaultDestination.NOTES, VaultDestination.VAULT_V2, VaultDestination.SETTINGS)) {
                    runOnIdle {
                        app!!.selectDestination(destination)
                        when (destination) {
                            VaultDestination.PASSWORDS -> app!!.select("login")
                            VaultDestination.WALLET -> app!!.openSecondaryDetail("card")
                            VaultDestination.PASSKEY -> app!!.openPasskeyDetail("key")
                            VaultDestination.AUTHENTICATOR -> app!!.openSecondaryDetail("otp")
                            VaultDestination.NOTES -> app!!.openSecondaryDetail("note")
                            else -> Unit
                        }
                    }
                    waitForIdle()
                    if (destination == VaultDestination.PASSWORDS) {
                        onNodeWithTag("password-detail-toolbar").assertIsDisplayed()
                        val toolbar = onNodeWithTag("password-toolbar").getUnclippedBoundsInRoot()
                        val master = onNodeWithTag("password-master-pane").getUnclippedBoundsInRoot()
                        val detail = onNodeWithTag("password-detail-pane").getUnclippedBoundsInRoot()
                        assertEquals(master.left, toolbar.left)
                        assertEquals(detail.right, toolbar.right)
                        assertEquals(toolbar.bottom, master.top)
                        assertEquals(master.top, detail.top)
                        val inToolbar = hasAnyAncestor(hasTestTag("password-toolbar"))
                        onNode(hasTestTag("topbar-search-input") and inToolbar).assertIsDisplayed()
                        val add = onNode(hasTestTag("password-new") and inToolbar).assertIsDisplayed()
                        if (fontScale >= 1.5f) {
                            val bounds = add.getUnclippedBoundsInRoot()
                            assertEquals(bounds.bottom - bounds.top, bounds.right - bounds.left, "Large text should use the icon button")
                        }
                        onNode(hasTestTag("password-more-open") and inToolbar).assertIsDisplayed()
                        onNode(hasTestTag("password_filter_open") and hasAnyAncestor(hasTestTag("password-master-pane"))).assertIsDisplayed()
                    }
                    if (destination == VaultDestination.WALLET || destination == VaultDestination.PASSKEY) {
                        onNode(hasContentDescription("Delete") and hasClickAction()).assertIsDisplayed()
                    }
                    if (destination == VaultDestination.AUTHENTICATOR) {
                        val layouts = mutableListOf<TextLayoutResult>()
                        onNodeWithTag("authenticator-detail-code").assertIsDisplayed()
                            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                        val layout = layouts.single()
                        assertEquals(10, layout.layoutInput.text.text.count(Char::isDigit))
                        assertFalse(layout.hasVisualOverflow || layout.isLineEllipsized(0))
                        onNodeWithText("JBSWY3DPEHPK3PXP", useUnmergedTree = true).assertDoesNotExist()
                    }
                    if (destination == VaultDestination.NOTES) {
                        onNodeWithTag("note_detail_title").assertTextEquals("Travel plans")
                        onNodeWithText("#travel  #personal").assertIsDisplayed()
                    }
                    capture(onNodeWithTag("workspace-status-host").captureToImage(), "m3e-${destination.name.lowercase()}-$suffix")
                    if (destination == VaultDestination.WALLET) {
                        onNodeWithTag("wallet-tail-card", useUnmergedTree = true).assertTextEquals("•••• 1111")
                        onNodeWithTag("wallet-bank-face").assertIsDisplayed()
                        val cvv = onNodeWithText("CVV").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                        val revealButtons = onAllNodes(hasContentDescription("Show") and hasClickAction())
                        assertTrue(revealButtons.fetchSemanticsNodes().any {
                            it.boundsInRoot.center.y in cvv.top..cvv.bottom && it.boundsInRoot.left >= cvv.right
                        }, "The CVV reveal action should fit alongside its label without scrolling")
                        onNodeWithText("4111 1111 1111 1111", useUnmergedTree = true).assertDoesNotExist()
                        onNodeWithText("123", useUnmergedTree = true).assertDoesNotExist()
                    }
                    if (destination == VaultDestination.PASSKEY) {
                        onNodeWithTag("passkey-row-key").assertIsDisplayed()
                        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
                        onNodeWithText("Credential ID").assertDoesNotExist()
                        onNodeWithTag("passkey-technical").performScrollTo().performClick()
                        onNodeWithText("Credential ID").performScrollTo().assertIsDisplayed()
                        onNodeWithTag("passkey-technical").performScrollTo().performClick()
                        onNodeWithText("Credential ID").assertDoesNotExist()
                        if (suffix == "light-1.0") {
                            onNodeWithTag("passkey-binding").performScrollTo().performClick()
                            onNodeWithText("alice@example.invalid").performClick()
                            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("passkey-binding-menu").fetchSemanticsNodes().isNotEmpty() }
                            onNodeWithTag("passkey-binding").assertTextContains("alice@example.invalid")
                            onNodeWithTag("passkey-binding-menu").performClick()
                            onNodeWithText("Change linked password").assertIsDisplayed()
                            onNodeWithText("Unbind").performClick()
                            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("passkey-binding-menu").fetchSemanticsNodes().isEmpty() }
                        }
                    }
                }
                runOnIdle { app!!.lock() }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == false }
                onNodeWithTag("password-detail-toolbar").assertDoesNotExist()
                onNodeWithText("Travel card").assertDoesNotExist()
            }
        } finally { service.close(); java.util.Locale.setDefault(locale) }
    }

    private fun capture(bitmap: ImageBitmap, name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(ImageIO.write(image, "png", File(dir, "$name.png")))
    }

    companion object { private const val MASTER = "Synthetic-Desktop-M3e!" }
}
