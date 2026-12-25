package com.monicapass.kmp.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.secondary.WalletStackBrowser
import com.monicapass.kmp.ui.secondary.WalletStackOverlayHost
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class WalletLayeredStackInteractionTest {
    private fun card(index: Int): VaultSecureItem {
        val template = listOf("Transit", "Bank", "Cafe", "Travel")[index % 4]
        val mode = if (index == 2) VaultCardFaceDisplayMode.HIDDEN else VaultCardFaceDisplayMode.ALL
        return VaultSecureItem(
            id = "card-$index",
            itemType = VaultSecureItemType.BANK_CARD,
            title = "$template $index",
            bankCard = VaultBankCardData("4111111111111234", "Synthetic holder", "12", "2030",
                cardFace = VaultCardFaceConfig("", displayMode = mode, autoMatch = false, template = template)),
        )
    }

    @Test fun exposedHeadersOpenTheRightCardAndKeepFocusAcrossModes() {
        MigrationInteractionFixture().use { fixture ->
            val cards = List(4, ::card)
            val stack = VaultWalletStack("stack", cards.map { it.id }, cards[1].id)
            var opened: String? = null
            var collapsed: String? = null
            var dismissed = false
            runDesktopComposeUiTest(width = 420, height = 830) {
                setContent {
                    val state = fixture.rememberState()
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        MonicaTheme(VaultThemeMode.LIGHT) {
                            WalletStackOverlayHost {
                                WalletStackBrowser(
                                    stack, cards, state, originBounds = Rect(40f, 200f, 340f, 389f), initialCardId = stack.coverId,
                                    animateEntrance = true, onOpened = {}, onFocusedCardChanged = {},
                                    onCollapseStart = { collapsed = it }, onRevealCover = {}, onDismiss = { dismissed = true },
                                    onOpenCard = { opened = it.id }, onManage = {}, loopEnabled = true,
                                )
                            }
                        }
                    }
                }
                onNodeWithTag("wallet_stack_position").assertTextEquals("2 / 4")
                onRoot().capturePageDesign("wallet-stack-classic")
                onNodeWithTag("wallet_stack_style").assertIsNotSelected().performClick()
                onNodeWithText("Layered").assertIsSelected()
                onRoot().capturePageDesign("wallet-stack-layered")
                onNodeWithTag("wallet_stack_card_card-2").assert(hasContentDescription("3 / 4"))
                onNodeWithText(cards[2].title, useUnmergedTree = true).assertDoesNotExist()
                val header = onNodeWithTag("wallet_stack_card_card-0").assertHeightIsEqualTo(52.dp)
                header.performTouchInput { click(center) }
                onNodeWithTag("wallet_stack_position").assertTextEquals("1 / 4")
                runOnIdle { assertEquals(cards[0].id, opened) }
                val previous = onNodeWithTag("wallet_stack_scroll").fetchSemanticsNode()
                    .config[SemanticsActions.CustomActions].single { it.label == "Previous card" }
                runOnIdle { assertFalse(previous.action()) }
                onNodeWithTag("wallet_stack_style").performClick()
                onNodeWithText("Classic").assertIsSelected()
                onNodeWithTag("wallet_stack_scroll").performKeyInput { pressKey(Key.DirectionUp) }
                onNodeWithTag("wallet_stack_position").assertTextEquals("4 / 4")
                onNodeWithTag("wallet_stack_style").performClick()
                onNodeWithTag("wallet_stack_position").assertTextEquals("4 / 4")
                onNodeWithTag("wallet_stack_collapse").performClick()
                runOnIdle {
                    assertTrue(dismissed)
                    assertEquals(cards.last().id, collapsed)
                }
            }
        }
    }

    @Test fun tallDeckScrollsToTheFocusedMemberAndReconcilesOrder() {
        MigrationInteractionFixture().use { fixture ->
            var cards by mutableStateOf(List(100, ::card))
            var opened: String? = null
            val initial = cards[49].id
            runDesktopComposeUiTest(width = 420, height = 640) {
                setContent {
                    val state = fixture.rememberState()
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        WalletStackOverlayHost {
                            val stack = VaultWalletStack("tall", cards.map { it.id }, initial)
                            WalletStackBrowser(
                                stack, cards, state, originBounds = null, initialCardId = initial,
                                animateEntrance = false, onOpened = {}, onFocusedCardChanged = {}, onCollapseStart = {},
                                onRevealCover = {}, onDismiss = {}, onOpenCard = { opened = it.id }, onManage = null,
                                reduceAnimations = true, loopEnabled = true,
                            )
                        }
                    }
                }
                onNodeWithTag("wallet_stack_style").performClick()
                onNodeWithTag("wallet_stack_card_card-0").assertDoesNotExist()
                onNodeWithTag("wallet_stack_card_card-49").assertIsDisplayed()
                onNodeWithTag("wallet_stack_card_card-99").assertDoesNotExist()
                val scroll = onNodeWithTag("wallet_stack_scroll")
                scroll.performKeyInput { pressKey(Key.MoveEnd) }
                onNodeWithTag("wallet_stack_position").assertTextEquals("100 / 100")
                onNodeWithTag("wallet_stack_card_card-99").assertIsDisplayed()
                scroll.performKeyInput { pressKey(Key.Enter) }
                runOnIdle {
                    assertEquals(cards.last().id, opened)
                    cards = cards.reversed()
                }
                onNodeWithTag("wallet_stack_position").assertTextEquals("1 / 100")
                onNodeWithTag("wallet_stack_card_card-99").assertIsDisplayed()
                val next = scroll.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Next card" }
                runOnIdle { assertTrue(next.action()) }
                onNodeWithTag("wallet_stack_position").assertTextEquals("2 / 100")
                scroll.performTouchInput { swipeUp() }
                onNodeWithTag("wallet_stack_position").assert(!hasText("2 / 100"))
            }
        }
    }
}
