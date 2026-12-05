package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WalletImmediateSelectionInteractionTest {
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
