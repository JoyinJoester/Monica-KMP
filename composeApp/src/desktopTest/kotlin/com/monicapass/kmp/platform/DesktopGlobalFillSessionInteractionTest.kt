package com.monicapass.kmp.platform

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.platform.globalfill.GlobalFillAccount
import com.monicapass.kmp.platform.globalfill.GlobalFillPicker
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.MigrationInteractionFixture
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopGlobalFillSessionInteractionTest {
    @Test fun mainUnlockPublishesToThePickerAndLockOrNewSessionRevokesChosenOperations() {
        MigrationInteractionFixture().use { fixture ->
            val master = "Synthetic global fill session master!"
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(master))
                fixture.service.lock()
            }
            val gate = DesktopGlobalFillSessionGate()
            lateinit var state: VaultAppState
            var popupUnlocked by mutableStateOf(false)
            var mounted by mutableStateOf(true)
            runDesktopComposeUiTest(width = 440, height = 720) {
                setContent {
                    state = fixture.rememberState()
                    ObserveDesktopGlobalFillSession(state.takeIf { mounted }) { unlocked, version ->
                        gate.update(unlocked, version)
                        popupUnlocked = unlocked
                    }
                    MaterialTheme {
                        GlobalFillPicker(popupUnlocked && state.isUnlocked,
                            listOf(GlobalFillAccount("one", "Synthetic account", "example.invalid", true, true, false)),
                            null, false, false, false, "Ctrl+Alt+Space",
                            onFill = { _, _, _ -> error("No native fill is authorized in this test") },
                            onUnlock = {}, onShortcut = {}, onDismiss = {})
                    }
                }
                waitUntil(timeoutMillis = 20_000) { state.isInitialized && !state.isBusy }
                onNodeWithTag("global_fill_unlock").assertExists()
                runOnIdle { state.unlock(master) }
                waitUntil(timeoutMillis = 20_000) { gate.unlocked && state.isUnlocked && !state.isBusy }
                onNodeWithTag("global_fill_unlock").assertDoesNotExist()
                onNodeWithTag("global_fill_account_one").assertExists()
                val chosen = gate.authorization()
                assertTrue(chosen())
                runOnIdle { state.lock() }
                waitUntil { !gate.unlocked }
                assertFalse(chosen())
                onNodeWithTag("global_fill_unlock").assertExists()
                runOnIdle { state.unlock(master) }
                waitUntil(timeoutMillis = 20_000) { gate.unlocked && !state.isBusy }
                assertFalse(chosen())
                val next = gate.authorization()
                assertTrue(next())
                runOnIdle { mounted = false }
                waitUntil { !gate.unlocked }
                assertFalse(next())
            }
        }
    }
}
