package com.monicapass.kmp.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.platform.DesktopWorkspacePreferences
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.theme.monicaPalette
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopAppearanceInteractionTest {
    @Test fun lightPaletteMatchesAcrossColdStartUnlockAndLock() = verifyAppearance(
        VaultAppearance(VaultThemeMode.LIGHT, VaultColorScheme.OCEAN_BLUE),
    )

    @Test fun customDarkOledMatchesAcrossColdStartUnlockAndLock() = verifyAppearance(
        VaultAppearance(VaultThemeMode.DARK, VaultColorScheme.CUSTOM,
            CustomColorSeeds(primary = 0xFF1565C0L, neutral = 0xFF345678L), true),
    )

    @Test fun changingOnlyAppearanceUpdatesTheNextLockAndColdStart() {
        val initial = VaultAppearance(VaultThemeMode.LIGHT, VaultColorScheme.OCEAN_BLUE)
        val changed = initial.copy(themeMode = VaultThemeMode.DARK, colorScheme = VaultColorScheme.FOREST_GREEN)
        Fixture(initial).use { fixture ->
            launch(fixture) { state ->
                assertFalse(fixture.metadata.exists())
                unlock(state)
                fun awaitCache(expected: VaultAppearance) {
                    waitUntil(timeoutMillis = 10_000) {
                        fixture.metadata.isFile && DesktopWorkspacePreferences(fixture.metadata).use { it.appearance() == expected }
                    }
                }
                awaitCache(initial)
                runOnIdle { state().updateThemeMode(changed.themeMode) }
                awaitCache(initial.copy(themeMode = changed.themeMode))
                runOnIdle { state().updateColorScheme(changed.colorScheme) }
                awaitCache(changed)
                runOnIdle { state().lock() }
                waitUntil(timeoutMillis = 15_000) { !state().isUnlocked && !state().isBusy }
                assertLockSurface(changed)
            }
            launch(fixture) { state ->
                assertLockSurface(changed)
                unlock(state)
                assertEquals(changed, state().appearance)
            }
        }
    }

    @Test fun encryptedPreferencesReplaceOldCacheOnlyAfterSuccessfulAuthentication() {
        val saved = VaultAppearance(VaultThemeMode.DARK, VaultColorScheme.OCEAN_BLUE)
        Fixture(saved).use { fixture ->
            DesktopWorkspacePreferences(fixture.metadata).use {
                it.rememberAppearance(VaultAppearance(VaultThemeMode.LIGHT, VaultColorScheme.FOREST_GREEN))
            }
            val before = fixture.vaultFile.readBytes()
            launch(fixture) { state ->
                assertEquals(VaultThemeMode.LIGHT, state().themeMode)
                assertFalse(state().isUnlocked)
                assertContentEquals(before, fixture.vaultFile.readBytes())
                runOnIdle { state().unlock("Synthetic-Wrong-Password!") }
                waitUntil(timeoutMillis = 15_000) { state().accessError != null && !state().isBusy }
                assertFalse(state().isUnlocked)
                assertEquals(VaultThemeMode.LIGHT, state().themeMode)
                assertContentEquals(before, fixture.vaultFile.readBytes())
                unlock(state)
                assertEquals(saved, state().appearance)
            }
            DesktopWorkspacePreferences(fixture.metadata).use { assertEquals(saved, it.appearance()) }
            launch(fixture) { state ->
                assertFalse(state().isUnlocked)
                assertEquals(saved, state().appearance)
                assertLockSurface(saved)
            }
        }
    }

    private fun verifyAppearance(appearance: VaultAppearance) {
        Fixture(appearance).use { fixture ->
            DesktopWorkspacePreferences(fixture.metadata).use { it.rememberAppearance(appearance) }
            repeat(2) {
                launch(fixture) { state ->
                    assertFalse(state().isUnlocked)
                    assertEquals(appearance, state().appearance)
                    assertLockSurface(appearance)
                    unlock(state)
                    assertEquals(appearance, state().appearance)
                    runOnIdle { state().lock() }
                    waitUntil(timeoutMillis = 15_000) { !state().isUnlocked && !state().isBusy }
                    waitForIdle()
                    assertEquals(appearance, state().appearance)
                    assertLockSurface(appearance)
                }
            }
        }
    }

    private fun ComposeUiTest.unlock(state: () -> VaultAppState) {
        onAllNodes(hasSetTextAction()).onFirst().performTextClearance()
        onAllNodes(hasSetTextAction()).onFirst().performTextInput(MASTER)
        onNodeWithText("Unlock").performClick()
        waitUntil(timeoutMillis = 15_000) { state().isUnlocked && !state().isBusy }
        waitForIdle()
    }

    private fun ComposeUiTest.assertLockSurface(appearance: VaultAppearance) {
        onNodeWithText("Enter your master password").assertExists()
        val expected = if (appearance.oledPureBlackEnabled && appearance.themeMode == VaultThemeMode.DARK) Color.Black
            else monicaPalette(appearance.themeMode == VaultThemeMode.DARK, appearance.colorScheme, appearance.customColorSeeds).surface
        val pixels = onRoot().captureToImage().toPixelMap()
        assertEquals(expected.toArgb(), pixels[2, pixels.height / 2].toArgb())
        assertEquals(expected.toArgb(), pixels[pixels.width - 3, pixels.height / 2].toArgb())
    }

    private fun launch(fixture: Fixture, body: ComposeUiTest.(() -> VaultAppState) -> Unit) {
        DesktopWorkspacePreferences(fixture.metadata).use { preferences ->
            val service = fixture.newService()
            val initial = preferences.appearance()
            try {
                runDesktopComposeUiTest(width = 1000, height = 760) {
                    var state: VaultAppState? = null
                    setContent {
                        App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, { 1_000L },
                            desktopWorkspaceEnabled = true, initialAppearance = initial,
                            onAppearanceChanged = preferences::rememberAppearance, onStateReady = { state = it })
                    }
                    waitUntil(timeoutMillis = 15_000) { state?.isInitialized == true }
                    waitForIdle()
                    body { assertNotNull(state) }
                }
            } finally { service.close() }
        }
    }

    private class Fixture(appearance: VaultAppearance) : AutoCloseable {
        private val root = Files.createTempDirectory("monica-desktop-appearance-").toFile()
        val vaultFile = File(root, "vault.mkv")
        val metadata = File(root, "desktop-ui.properties")
        private val locale = Locale.getDefault()
        init {
            Locale.setDefault(Locale.US)
            runBlocking {
                val service = newService()
                try {
                    assertIs<VaultCreateResult.Success>(service.create(MASTER))
                    service.saveUiPreferences(VaultUiPreferences(quickSetupCompleted = true,
                        themeMode = appearance.themeMode.name, colorScheme = appearance.colorScheme.name,
                        customColorSeeds = appearance.customColorSeeds, oledPureBlackEnabled = appearance.oledPureBlackEnabled))
                } finally { service.close() }
            }
        }
        fun newService() = SecureVaultService(JvmFileVaultStorage(vaultFile), JvmVaultCrypto(defaultKdfIterations = 10_000),
            workerContext = Dispatchers.IO.limitedParallelism(1))
        override fun close() {
            Locale.setDefault(locale)
            check(root.name.startsWith("monica-desktop-appearance-"))
            root.deleteRecursively()
        }
    }

    private companion object { const val MASTER = "Synthetic-Desktop-Appearance-Master!" }
}
