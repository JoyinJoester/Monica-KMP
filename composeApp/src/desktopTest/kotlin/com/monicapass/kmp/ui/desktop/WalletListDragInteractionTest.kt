package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultCardFaceConfig
import com.monicapass.kmp.domain.VaultCardFaceLayout
import com.monicapass.kmp.domain.VaultWalletStack
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.MigrationInteractionFixture
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Held native-style mouse events through the real wallet list and independent encrypted storage. */
@OptIn(ExperimentalTestApi::class)
class WalletListDragInteractionTest {
    @Test fun customFaceMenuMovesOnlyVisibleSingleCardsPastFilteredStack() = withWallet(customFace = true) { scope ->
        with(scope) {
            test.onNodeWithText("Hidden card").assertDoesNotExist()
            test.onNodeWithText("Drag Beta").assertIsDisplayed()
            test.onNode(isToggleable() and hasAnyAncestor(hasText("Drag Alpha"))).assertIsOn().performClick()
            test.onNodeWithTag("wallet_drag_a").assertDoesNotExist()
            test.onNode(hasContentDescription("More actions") and hasAnyAncestor(hasText("Drag Alpha"))).performClick()
            test.onNodeWithText("Move Up").assertDoesNotExist()
            test.onNodeWithText("Move Down").performClick()
            val expected = listOf("c", "hidden", "b", "a")
            test.waitUntil(timeoutMillis = 15_000) { state.walletItemOrder == expected }
            test.onNodeWithTag("wallet_drag_main_content").capturePageDesign("wallet-ticket-filtered")
            assertEquals(listOf("b", "hidden"), state.walletStacks.single().memberIds)
        }
    }

    @Test fun immediateHandlePreviewsThenCommitsOnlyVisibleSlotsAndColdOrder() = withWallet { scope ->
        with(scope) {
            val beforeBytes = fixture.vaultFile.readBytes()
            val beforeOrder = state.walletItemOrder.toList()
            heldDrag {
                assertEquals(beforeOrder, state.walletItemOrder, "A held preview must not publish its order")
                assertContentEquals(beforeBytes, fixture.vaultFile.readBytes())
                root().performMouseInput { release() }
            }
            val expected = listOf("b", "hidden", "a", "c")
            test.waitUntil(timeoutMillis = 15_000) { state.walletItemOrder == expected }
            test.waitUntil(timeoutMillis = 15_000) {
                runBlocking { fixture.service.getUiPreferences().walletItemOrder == expected }
            }
            assertCold(expected)
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun cancelledPointerGestureRestoresPreviewWithoutWriting() = withWallet { scope ->
        with(scope) {
            val before = fixture.vaultFile.readBytes()
            heldDrag {
                // Skiko's injection cancel only resets bookkeeping. Cancel the actual scene
                // pointer detector so this exercises DragInteraction.Cancel in production.
                test.runOnUiThread { (test as SkikoComposeUiTest).scene.cancelPointerInput() }
                root().performMouseInput { release() }
            }
            assertUnchanged(before)
            val alpha = test.onNodeWithText("Drag Alpha").fetchSemanticsNode().boundsInRoot.top
            val beta = test.onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.top
            assertTrue(alpha < beta, "Cancelled preview must restore the original visible order")
        }
    }

    @Test fun changingSearchDuringHeldDragRejectsItsOrderWithoutWriting() = withWallet { scope ->
        with(scope) {
            val before = fixture.vaultFile.readBytes()
            heldDrag {
                test.runOnIdle { state.searchQuery = "Alpha" }
                test.mainClock.advanceTimeByFrame()
                test.waitForIdle()
                root().performMouseInput { release() }
            }
            test.runOnIdle { state.searchQuery = "Drag" }
            test.waitForIdle()
            assertUnchanged(before)
        }
    }

    @Test fun foregroundRevocationDuringHeldDragRejectsItsOrderWithoutWriting() = withWallet { scope ->
        with(scope) {
            val before = fixture.vaultFile.readBytes()
            heldDrag {
                test.runOnIdle { resumed.value = false }
                test.mainClock.advanceTimeByFrame()
                test.waitForIdle()
                root().performMouseInput { release() }
            }
            test.runOnIdle { resumed.value = true }
            assertUnchanged(before)
        }
    }

    @Test fun sourceMutationDuringHeldDragIsPreservedAndRejectsOldOrder() = withWallet { scope ->
        with(scope) {
            var afterMutation = byteArrayOf()
            heldDrag {
                test.runOnIdle { state.toggleSecureItemFavorite("b") }
                test.waitUntil(timeoutMillis = 15_000) { state.secureItems.first { it.id == "b" }.isFavorite }
                test.mainClock.advanceTimeByFrame()
                test.waitForIdle()
                afterMutation = fixture.vaultFile.readBytes()
                root().performMouseInput { release() }
            }
            assertUnchanged(afterMutation)
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                    assertTrue(cold.getSecureItems().first { it.id == "b" }.isFavorite)
                }
            } finally { cold.close() }
        }
    }

    @Test fun lockAndNewSessionCannotCommitTheOldHeldDrag() = withWallet { scope ->
        with(scope) {
            val before = fixture.vaultFile.readBytes()
            heldDrag {
                test.runOnIdle { state.lock() }
                test.mainClock.advanceTimeByFrame()
                test.waitForIdle()
                root().performMouseInput { release() }
            }
            test.runOnIdle { state.unlock(MASTER) }
            test.waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
            test.waitForIdle()
            assertUnchanged(before)
        }
    }

    private class Scope(val test: ComposeUiTest, val state: VaultAppState,
        val fixture: MigrationInteractionFixture, val resumed: MutableState<Boolean>) {
        fun root() = test.onNode(isRoot() and hasAnyDescendant(hasTestTag("wallet_drag_main_content")))

        fun heldDrag(end: Scope.() -> Unit) {
            val start = test.onNodeWithTag("wallet_drag_a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val target = test.onNodeWithTag("wallet_drag_b", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val betaBefore = test.onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.top
            val autoAdvance = test.mainClock.autoAdvance
            test.mainClock.autoAdvance = false
            val startedAt = test.mainClock.currentTime
            try {
                root().performMouseInput { moveTo(start); press(); moveBy(Offset(0f, 24f), delayMillis = 16) }
                var warmFrames = 0
                while (warmFrames < 4 && test.onAllNodesWithTag("wallet_list_drag_active").fetchSemanticsNodes().isEmpty()) {
                    test.mainClock.advanceTimeByFrame(); test.waitForIdle(); warmFrames++
                }
                assertTrue(test.onAllNodesWithTag("wallet_list_drag_active").fetchSemanticsNodes().isNotEmpty(),
                    "The desktop handle must start after pointer slop without a long press")
                root().performMouseInput { moveTo(target, delayMillis = 64) }
                test.mainClock.advanceTimeByFrame(); test.waitForIdle()
                var betaAfter = test.onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.top
                var moveFrames = 0
                while (betaAfter >= betaBefore && moveFrames < 12) {
                    val nudge = if (moveFrames % 2 == 0) 2f else -2f
                    root().performMouseInput { moveTo(target + Offset(0f, nudge), delayMillis = 8) }
                    test.mainClock.advanceTimeByFrame(); test.waitForIdle(); moveFrames++
                    betaAfter = test.onNodeWithText("Drag Beta").fetchSemanticsNode().boundsInRoot.top
                }
                assertTrue(betaAfter < betaBefore,
                    "The actual second card must move above its old position while held: $betaBefore -> $betaAfter")
                assertTrue(test.mainClock.currentTime - startedAt < 500,
                    "The visible reorder preview must happen before long-press duration")
                assertEquals(INITIAL_ORDER, state.walletItemOrder, "No reorder write is allowed while held")
                end()
            } finally { test.mainClock.autoAdvance = autoAdvance }
            test.waitForIdle()
        }

        fun assertUnchanged(expectedBytes: ByteArray) {
            test.waitForIdle()
            assertEquals(INITIAL_ORDER, state.walletItemOrder)
            assertContentEquals(expectedBytes, fixture.vaultFile.readBytes(), "Rejected drag must not write the encrypted vault")
            assertCold(INITIAL_ORDER)
        }

        fun assertCold(expectedOrder: List<String>) {
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                    assertEquals(expectedOrder, cold.getUiPreferences().walletItemOrder)
                    assertEquals(INITIAL_ORDER.toSet(), cold.getSecureItems().map { it.id }.toSet())
                    assertTrue(cold.getUiPreferences().walletStacks.isEmpty())
                }
            } finally { cold.close() }
        }
    }

    private fun withWallet(customFace: Boolean = false, block: (Scope) -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                val alpha = card("a", "Drag Alpha")
                val face = if (customFace) VaultCardFaceConfig("", layout = VaultCardFaceLayout.TICKET) else null
                val stacks = if (customFace) listOf(VaultWalletStack("stack", listOf("b", "hidden"), "hidden")) else emptyList()
                listOf(alpha.copy(bankCard = alpha.bankCard?.copy(cardFace = face)), card("hidden", "Hidden card"),
                    card("b", "Drag Beta"), card("c", "Drag Gamma")).forEach { fixture.service.saveSecureItem(it, 1) }
                fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true,
                    language = "en", reduceAnimations = true, walletItemOrder = INITIAL_ORDER, walletStacks = stacks))
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = 600, height = 1100) {
                lateinit var state: VaultAppState
                val resumed = mutableStateOf(true)
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MaterialTheme {
                        CompositionLocalProvider(LocalAppResumed provides resumed.value) {
                            Box(Modifier.fillMaxSize().testTag("wallet_drag_main_content")) {
                                if (state.isUnlocked) WalletVaultScreen(state)
                            }
                        }
                    }
                }
                var stage = "initialize and unlock"
                try {
                    waitUntil(timeoutMillis = 15_000) { state.isInitialized && state.isUnlocked }
                    stage = "filter wallet"
                    runOnIdle { state.selectDestination(VaultDestination.WALLET); state.searchQuery = "Drag" }
                    waitForIdle()
                    stage = "control-click wallet card"
                    onNode(hasText("Drag Alpha") and hasClickAction()).performMultiModalInput {
                        key { keyDown(Key.CtrlLeft) }; mouse { click() }; key { keyUp(Key.CtrlLeft) }
                    }
                    waitForIdle()
                    println("Wallet handles after Ctrl-click: merged=" +
                        onAllNodesWithTag("wallet_drag_a").fetchSemanticsNodes().size +
                        " unmerged=" + onAllNodesWithTag("wallet_drag_a", useUnmergedTree = true).fetchSemanticsNodes().size +
                        " descriptions=" + onAllNodesWithContentDescription("Drag to reorder").fetchSemanticsNodes().size)
                    assertNull(state.secondaryDetailItemId, "Ctrl-click must select without opening details")
                    assertFalse(state.isSecondaryEditorOpen, "Ctrl-click must select without opening an editor")
                    stage = "await selected wallet handle"
                    waitUntil(timeoutMillis = 15_000) {
                        onAllNodesWithTag("wallet_drag_a", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                    }
                    waitForIdle()
                    stage = "held wallet drag"
                    block(Scope(this, state, fixture, resumed))
                } catch (failure: Throwable) {
                    println("Wallet fixture stage=$stage initialized=${state.isInitialized} unlocked=${state.isUnlocked} " +
                        "hasDetail=${state.secondaryDetailItemId != null} hasEditor=${state.isSecondaryEditorOpen} " +
                        "itemCount=${state.secureItems.size}")
                    println("Merged semantics:\n" + onAllNodes(isRoot()).printToString(maxDepth = 100))
                    println("Unmerged semantics:\n" + onAllNodes(isRoot(), useUnmergedTree = true).printToString(maxDepth = 100))
                    throw failure
                }
            }
        }
    }

    private fun card(id: String, title: String) = VaultSecureItem(id, VaultSecureItemType.BANK_CARD, title,
        bankCard = VaultBankCardData("4111111111111111", "Synthetic holder", "12", "2030"))

    private companion object {
        const val MASTER = "Synthetic-Wallet-Drag-Master!"
        val INITIAL_ORDER = listOf("a", "hidden", "b", "c")
    }
}
