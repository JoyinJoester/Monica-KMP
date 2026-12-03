package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.test.*
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.VaultOpenResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MigrationNavigationInteractionTest {
    @Test fun switchesKeepOneTabAndHiddenNavigationStillOffersSettingsAndBack() {
        MigrationInteractionFixture().use { fixture ->
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 560, height = 1100) {
                settingsContent(fixture) { state = it }
                await(hasTestTag("navigation_switch_AUTHENTICATOR"))
                onNodeWithText("PASSWORDS").assertDoesNotExist()
                onNodeWithText("Move Up").assertDoesNotExist()
                val hide = state.visibleDestinations.filter { it != VaultDestination.PASSWORDS && it != VaultDestination.SETTINGS }
                for (destination in hide) {
                    onNodeWithTag("navigation_switch_${destination.name}").performScrollTo().performClick()
                    waitUntil(timeoutMillis = 15_000) { destination !in state.visibleDestinations }
                }
                onNodeWithTag("navigation_switch_PASSWORDS").performScrollTo()
                onNodeWithTag("navigation_switch_PASSWORDS").assertIsNotEnabled()
                onNodeWithTag("navigation_settings_list").performScrollToNode(hasTestTag("navigation_auto_hide"))
                onNodeWithTag("navigation_auto_hide").performClick()
                waitUntil(timeoutMillis = 15_000) { state.shouldAutoHideBottomNavigation }
                onNodeWithContentDescription("Back").performClick()
                await(hasText("Master Password & Locking"))
                onNodeWithContentDescription("Back").performClick()
                await(hasContentDescription("More Options"))
                onNodeWithContentDescription("More Options").performClick()
                onNodeWithText("Settings").performClick()
                await(hasText("Master Password & Locking"))
            }
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                    assertEquals(listOf("PASSWORDS", "SETTINGS"), cold.getUiPreferences().destinationOrder)
                    assertTrue(cold.getUiPreferences().autoHideBottomNavWhenSingleTab)
                }
            } finally { cold.close() }
        }
    }

    @Test fun longPressDragCommitsNewOrderWhileCancelledDragRestoresIt() {
        MigrationInteractionFixture().use { fixture ->
            lateinit var state: VaultAppState
            val baseline = LocalNavigationPolicy.originalDestinationOrder
            val reordered = baseline.toMutableList().apply { add(baseline.indexOf(VaultDestination.AUTHENTICATOR), removeAt(baseline.indexOf(VaultDestination.PASSWORDS))) }
            runDesktopComposeUiTest(width = 620, height = 1200) {
                settingsContent(fixture) { state = it }
                await(hasTestTag("navigation_drag_PASSWORDS"))
                assertEquals(baseline, state.navigationDestinationOrder)
                assertVisibleNavigationOrder(baseline)
                val originalBytes = fixture.vaultFile.readBytes()

                dragPasswordsOntoAuthenticator()
                assertVisibleNavigationOrder(reordered)
                assertEquals(baseline, state.navigationDestinationOrder, "Dragging must only preview the new order")
                assertContentEquals(originalBytes, fixture.vaultFile.readBytes())
                cancelActiveTouchGesture()
                assertVisibleNavigationOrder(baseline)
                assertEquals(baseline, state.navigationDestinationOrder)
                assertEquals(baseline.map { it.name }, runBlocking { fixture.service.getUiPreferences().navigationDestinationOrder })
                assertContentEquals(originalBytes, fixture.vaultFile.readBytes())

                dragPasswordsOntoAuthenticator()
                assertVisibleNavigationOrder(reordered)
                onRoot().performTouchInput { up() }
                waitUntil(timeoutMillis = 15_000) { state.navigationDestinationOrder == reordered }
                assertEquals(reordered, state.navigationDestinationOrder)
                assertVisibleNavigationOrder(reordered)
                assertEquals(reordered.map { it.name }, runBlocking { fixture.service.getUiPreferences().navigationDestinationOrder })
            }
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                    assertEquals(reordered.map { it.name }, cold.getUiPreferences().navigationDestinationOrder)
                    assertTrue("GENERATOR" in cold.getUiPreferences().navigationDestinationOrder)
                    assertFalse("GENERATOR" in cold.getUiPreferences().destinationOrder)
                }
            } finally { cold.close() }
        }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun ComposeUiTest.cancelActiveTouchGesture() {
        // CMP 1.8.2 SkikoInputDispatcher.enqueueCancel is empty: cancel() only clears
        // the test's pointer bookkeeping. Send the real cancellation through the scene
        // so the production pointer detector emits DragInteraction.Cancel.
        val desktopTest = this as SkikoComposeUiTest
        runOnUiThread { desktopTest.scene.cancelPointerInput() }
        onRoot().performTouchInput { cancel() }
        waitForIdle()
    }

    private fun ComposeUiTest.dragPasswordsOntoAuthenticator() {
        // Measure the actual destination; a fixed pixel distance can cross more than one row.
        // Root coordinates also keep the gesture frame stable when the dragged node moves.
        val start = onNodeWithTag("navigation_drag_PASSWORDS").fetchSemanticsNode().boundsInRoot.center
        val target = onNodeWithTag("navigation_drag_AUTHENTICATOR").fetchSemanticsNode().boundsInRoot.center
        onRoot().performTouchInput {
            down(start)
            advanceEventTime(700)
            moveTo(target, 400)
        }
        mainClock.advanceTimeBy(300)
        waitForIdle()
    }

    private fun ComposeUiTest.assertVisibleNavigationOrder(expected: List<VaultDestination>) {
        val actual = expected.sortedBy { destination ->
            onNodeWithTag("navigation_row_${destination.name}").fetchSemanticsNode().boundsInRoot.center.y
        }
        assertEquals(expected, actual, "Navigation cards must show the same order as the intended gesture")
    }

    private fun ComposeUiTest.settingsContent(fixture: MigrationInteractionFixture, publish: (VaultAppState) -> Unit) {
        setContent {
            val state = fixture.rememberState()
            publish(state)
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.createVault(PASSWORD, PASSWORD) }
            LaunchedEffect(state.isUnlocked) { if (state.isUnlocked) state.openSettingsPage("NAVIGATION") }
            MaterialTheme { if (state.isUnlocked) PasswordVaultScreen(state) }
        }
    }
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }
    private companion object { const val PASSWORD = "Navigation-Synthetic-Password!" }
}
