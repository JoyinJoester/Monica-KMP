package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.secondary.WalletListCard
import com.monicapass.kmp.ui.secondary.WalletStackBrowser
import com.monicapass.kmp.ui.secondary.WalletStackOverlayHost
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WalletImmediateSelectionInteractionTest {
    @Test fun narrowFavoriteAndSelectedRowsKeepTheWholeMaskedNumber() = runDesktopComposeUiTest(width = 280, height = 800) {
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                MonicaTheme(VaultThemeMode.LIGHT) {
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 28.dp)) {
                        for (scale in listOf(1f, 1.5f)) {
                            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                                for (selected in listOf(false, true)) {
                                    val card = VaultSecureItem("${scale}-${selected}", VaultSecureItemType.BANK_CARD, "Travel", isFavorite = true,
                                        bankCard = VaultBankCardData("4111111111111234", "Synthetic holder", "12", "2030"))
                                    WalletListCard(card, selected, selectionMode = selected, onClick = {}, onLongClick = {},
                                        onSelectionChange = {}, onFavorite = {}, onDelete = {})
                                }
                            }
                        }
                    }
                }
            }
        }
        val numbers = onAllNodesWithText("•••• 1234", useUnmergedTree = true)
        numbers.assertCountEquals(4)
        onRoot().capturePageDesign("wallet-narrow-rows")
        for (index in 0..3) {
            val layouts = mutableListOf<TextLayoutResult>()
            numbers[index].assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse(layout.hasVisualOverflow || layout.isLineEllipsized(0),
                "Row $index: ${layout.size}, line end ${layout.getLineRight(0)}, ellipsis ${layout.isLineEllipsized(0)}")
        }
    }

    @Test fun stackAccessibilityRespectsEachCardsDisplayMode() {
        MigrationInteractionFixture().use { fixture ->
            val cards = VaultCardFaceDisplayMode.entries.map { mode ->
                VaultSecureItem(mode.name, VaultSecureItemType.BANK_CARD, "Private ${mode.name}",
                    bankCard = VaultBankCardData("4111111111111234", "Synthetic holder", "12", "2030",
                        cardFace = VaultCardFaceConfig("", displayMode = mode, showBrandIcon = false)))
            }
            val stack = VaultWalletStack("privacy", cards.map { it.id }, cards.first().id)
            runDesktopComposeUiTest(width = 540, height = 960) {
                setContent {
                    val state = fixture.rememberState()
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        WalletStackOverlayHost {
                            WalletStackBrowser(stack, cards, state, originBounds = null, initialCardId = stack.coverId,
                                animateEntrance = false, onOpened = {}, onFocusedCardChanged = {}, onCollapseStart = {},
                                onRevealCover = {}, onDismiss = {}, onOpenCard = {}, onManage = null)
                        }
                    }
                }
                cards.forEachIndexed { index, card ->
                    val node = onNodeWithTag("wallet_stack_card_${card.id}")
                    if (card.bankCard?.cardFace?.displayMode == VaultCardFaceDisplayMode.ALL) {
                        node.assert(hasContentDescription(card.title))
                    } else {
                        node.assert(hasContentDescription("${index + 1} / ${cards.size}"))
                        onNodeWithContentDescription(card.title, useUnmergedTree = true).assertDoesNotExist()
                        onNodeWithText(card.title, useUnmergedTree = true).assertDoesNotExist()
                    }
                }
            }
        }
    }

    @Test fun walletRowsOpenOnReleaseWhileDoubleClickStillEdits() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                for ((id, title) in listOf("alpha" to "Immediate Alpha", "beta" to "Immediate Beta")) {
                    fixture.service.saveSecureItem(VaultSecureItem(id, VaultSecureItemType.BANK_CARD, title,
                        bankCard = VaultBankCardData("4111111111111111", "SYNTHETIC", "12", "2030")), 1)
                }
                fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 5,
                    quickSetupCompleted = true, language = "en", reduceAnimations = true))
                fixture.service.lock()
            }
            val before = fixture.vaultFile.readBytes()
            runDesktopComposeUiTest(width = 1100, height = 1000) {
                lateinit var state: VaultAppState
                var doubleClickTimeout = 0L
                setContent {
                    state = fixture.rememberState()
                    state.desktopWorkspace.enabled = true
                    doubleClickTimeout = LocalViewConfiguration.current.doubleTapTimeoutMillis
                    LaunchedEffect(state.isInitialized) {
                        if (state.isInitialized) { state.unlock(MASTER); state.selectDestination(VaultDestination.WALLET) }
                    }
                    CompositionLocalProvider(LocalDesktopWorkspace provides state.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                            if (state.isUnlocked) WalletVaultScreen(state, Modifier.fillMaxSize())
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && !state.isBusy }
                val list = hasAnyAncestor(hasTestTag("desktop_master_list"))
                fun row(title: String) = onNode(hasText(title) and hasClickAction() and list)
                waitForIdle()
                assertTrue(doubleClickTimeout > 32)
                mainClock.autoAdvance = false
                try {
                    for ((id, title) in listOf("alpha" to "Immediate Alpha", "beta" to "Immediate Beta")) {
                        val start = mainClock.currentTime
                        row(title).performMouseInput { click() }
                        mainClock.advanceTimeByFrame()
                        runOnIdle {
                            assertEquals(id, state.secondaryDetailItemId,
                                "Wallet single-click must open on release, before waiting for a possible double-click")
                            assertFalse(state.isSecondaryEditorOpen)
                        }
                        assertTrue(mainClock.currentTime - start < doubleClickTimeout)
                    }
                    row("Immediate Alpha").performMouseInput { advanceEventTime(500); doubleClick() }
                    mainClock.advanceTimeByFrame()
                    runOnIdle {
                        assertTrue(state.isSecondaryEditorOpen)
                        assertEquals("alpha", state.secondaryEditorItemId)
                    }
                } finally { mainClock.autoAdvance = true }
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
        }
    }

    private companion object { const val MASTER = "Synthetic-Wallet-Immediate!" }
}
