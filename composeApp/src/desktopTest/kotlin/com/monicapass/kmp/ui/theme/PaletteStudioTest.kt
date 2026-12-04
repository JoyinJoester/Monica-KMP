package com.monicapass.kmp.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import com.materialkolor.hct.Hct
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.PaletteStyle
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.platform.DesktopWorkspacePreferences
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultAppearance
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.settings.PaletteGalleryContent
import com.monicapass.kmp.vault.JvmFileVaultStorage
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class PaletteStudioTest {
    @Test
    fun monetPalettesBuildPainterlyLightDarkAndOledSurfaceLadders() {
        MonetPalette.entries.forEach { palette ->
            val light = palette.colors(dark = false, oled = false)
            val dark = palette.colors(dark = true, oled = false)
            val oled = palette.colors(dark = true, oled = true)
            assertTrue(light.surface.luminance() > 0.6f, "${palette.name} light surface should be bright")
            assertTrue(dark.surface.luminance() < 0.08f, "${palette.name} dark surface should be deep")
            assertEquals(Color.Black, oled.surface, "${palette.name} OLED surface must be pure black")
            assertTrue(oled.surfaceContainerHigh.luminance() > 0f, "${palette.name} OLED elevated container must lift above black")
            assertNotEquals(light.surface, light.surfaceContainerHigh)
        }
    }

    @Test
    fun tunePaletteAdjustsChromaInvertPrimaryAndPreservesReadability() {
        val base = monicaPalette(darkTheme = false, colorScheme = VaultColorScheme.WATER_LILIES, seeds = CustomColorSeeds())
        assertSame(base, tunePalette(base, PaletteTuning.Default))

        val soft = tunePalette(base, PaletteTuning(style = PaletteStyle.SOFT))
        val vivid = tunePalette(base, PaletteTuning(style = PaletteStyle.VIVID))
        val mono = tunePalette(base, PaletteTuning(style = PaletteStyle.MONO))
        assertTrue(Hct.fromInt(soft.primary.toArgb()).chroma < Hct.fromInt(base.primary.toArgb()).chroma)
        assertTrue(Hct.fromInt(vivid.secondary.toArgb()).chroma > Hct.fromInt(base.secondary.toArgb()).chroma)
        assertTrue(Hct.fromInt(mono.primary.toArgb()).chroma < 4.0)
        assertTrue(Hct.fromInt(mono.primary.toArgb()).chroma < Hct.fromInt(soft.primary.toArgb()).chroma)
        assertEquals(base.error, mono.error)

        val highContrast = tunePalette(base, PaletteTuning(contrast = 100, invert = true, primary = 0xFFD81B60.toInt()))
        assertTrue(contrastRatio(highContrast.onSurface, highContrast.surface) >= 6.8f)
        assertTrue(contrastRatio(highContrast.onPrimary, highContrast.primary) >= 6.8f)
        assertNotEquals(base.primary, highContrast.primary)
    }

    @Test
    fun desktopWorkspacePreferencesRoundTripsPerPaletteTuning() {
        val dir = Files.createTempDirectory("monica-palette-prefs-").toFile()
        val file = File(dir, "desktop-ui.properties")
        try {
            val tuning = PaletteTuning(style = PaletteStyle.VIVID, contrast = 42, invert = true, primary = 0xFF00897B.toInt())
            val appearance = VaultAppearance(
                themeMode = VaultThemeMode.DARK,
                colorScheme = VaultColorScheme.WATER_LILIES,
                oledPureBlackEnabled = true,
                paletteAdjustments = mapOf(VaultColorScheme.WATER_LILIES to tuning),
            )
            DesktopWorkspacePreferences(file).use { it.rememberAppearance(appearance) }
            DesktopWorkspacePreferences(file).use { assertEquals(appearance, it.appearance()) }

            val cleared = appearance.copy(paletteAdjustments = emptyMap())
            DesktopWorkspacePreferences(file).use { it.rememberAppearance(cleared) }
            DesktopWorkspacePreferences(file).use { assertEquals(cleared, it.appearance()) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun paletteGalleryGroupsPresetsAndOpensDesktopEditorDialogForActivePalette() {
        val root = Files.createTempDirectory("monica-palette-ui-").toFile()
        val service = SecureVaultService(
            JvmFileVaultStorage(File(root, "vault.mkv")),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
            workerContext = Dispatchers.IO.limitedParallelism(1),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            runBlocking { assertIs<VaultCreateResult.Success>(service.create("Synthetic-Palette-Master!")) }
            val state = VaultAppState(service, scope, { 1_000L }, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory)
            runBlocking {
                state.initialize()
                state.unlock("Synthetic-Palette-Master!")
            }
            var customSeedsOpened = false
            runDesktopComposeUiTest(width = 960, height = 780) {
                setContent {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        MonicaTheme(
                            themeMode = VaultThemeMode.LIGHT,
                            selectedColorScheme = state.colorScheme,
                            customColorSeeds = state.customColorSeeds,
                            reduceAnimations = true,
                            paletteTuning = state.activePaletteTuning,
                        ) {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                PaletteGalleryContent(state = state, onEditCustomSeeds = { customSeedsOpened = true })
                            }
                        }
                    }
                }
                waitForIdle()
                onNodeWithTag("palette_gallery").assertIsDisplayed()
                onNodeWithText("Classic").assertIsDisplayed()
                onNodeWithText("Monet").performScrollTo().assertIsDisplayed()
                onNodeWithText("Catppuccin").performScrollTo().assertIsDisplayed()

                // First click selects Water Lilies.
                onNodeWithTag("palette_tile_water_lilies").performScrollTo().performClick()
                waitForIdle()
                assertEquals(VaultColorScheme.WATER_LILIES, state.colorScheme)

                // Second click on active palette opens the desktop tuning dialog.
                onNodeWithTag("palette_tile_water_lilies").performScrollTo().performClick()
                waitForIdle()
                onNodeWithTag("palette_editor").assertIsDisplayed()
                onNodeWithTag("palette_contrast_badge").assertIsDisplayed()

                onNodeWithTag("palette_style_vivid").performClick()
                onNodeWithText("Invert hues").performClick()
                onNodeWithTag("palette_editor_save").performClick()
                waitForIdle()

                val saved = state.activePaletteTuning
                assertEquals(PaletteStyle.VIVID, saved.style)
                assertTrue(saved.invert)
                assertFalse(customSeedsOpened)
            }
        } finally {
            scope.cancel()
            service.close()
            root.deleteRecursively()
        }
    }

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }
}