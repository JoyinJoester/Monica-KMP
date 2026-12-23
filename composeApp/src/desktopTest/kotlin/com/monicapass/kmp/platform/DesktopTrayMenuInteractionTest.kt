package com.monicapass.kmp.platform

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.theme.monicaPalette
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopTrayMenuInteractionTest {
    private lateinit var previousLocale: Locale
    @Before fun preserveProcessLocale() { previousLocale = Locale.getDefault() }
    @After fun restoreProcessLocale() { Locale.setDefault(previousLocale) }

    @Test fun lightMenuDispatchesOnlyTheFourChosenActionsAndUsesTheAppSurface() = runDesktopComposeUiTest(width = 208, height = 176) {
        val actions = mutableListOf<String>()
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
            DesktopTrayMenu({ actions += "fill" }, { actions += "open" }, { actions += "lock" },
                { actions += "exit" }, { actions += "dismiss" })
        } } }
        assertTrue(actions.isEmpty())
        assertSurfaceAndSave(false)
        listOf("fill", "open", "lock", "exit").forEach {
            onNodeWithTag("desktop_tray_$it").assertIsDisplayed().performClick()
        }
        assertEquals(listOf("fill", "open", "lock", "exit"), actions)
    }

    @Test fun unsupportedSystemFillLeavesOnlyReachableLocalTrayActions() = runDesktopComposeUiTest(width = 208, height = 176) {
        val actions = mutableListOf<String>()
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
            DesktopTrayMenu({ actions += "fill" }, { actions += "open" }, { actions += "lock" }, { actions += "exit" }, {}, fillSupported = false, onSearch = { actions += "search" })
        } } }
        onNodeWithTag("desktop_tray_fill").assertDoesNotExist()
        onNodeWithTag("desktop_tray_open").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        onNodeWithTag("desktop_tray_search").assertIsDisplayed().performClick()
        onNodeWithTag("desktop_tray_lock").performClick()
        onNodeWithTag("desktop_tray_exit").performClick()
        assertEquals(listOf("open", "search", "lock", "exit"), actions)
    }

    @Test fun darkMenuSupportsArrowHomeEndTabEnterAndEscapeWithoutRunningOtherActions() = runDesktopComposeUiTest(width = 208, height = 176) {
        val actions = mutableListOf<String>()
        val visible = mutableStateOf(true)
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
            if (visible.value) DesktopTrayMenu({ actions += "fill" }, { actions += "open" }, { actions += "lock" },
                { actions += "exit" }, { actions += "dismiss"; visible.value = false })
        } } }
        val fill = onNodeWithTag("desktop_tray_fill")
        fill.assertIsFocused()
        assertSurfaceAndSave(true)
        fill.performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag("desktop_tray_open").assertIsFocused().performKeyInput { pressKey(Key.MoveEnd) }
        onNodeWithTag("desktop_tray_exit").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithTag("desktop_tray_lock").assertIsFocused().performKeyInput { pressKey(Key.MoveHome) }
        fill.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("desktop_tray_open").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("open"), actions)
        onNodeWithTag("desktop_tray_open").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("desktop_tray_menu").assertDoesNotExist()
        assertEquals(listOf("open", "dismiss"), actions)
    }

    @Test fun constrainedHeightAndLargeTextKeepEveryChineseActionReachableAndUseTheLatestCallbacks() = runDesktopComposeUiTest(width = 360, height = 200) {
        val actions = mutableListOf<String>()
        val revision = mutableStateOf(1)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.2f, 1.8f)) {
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.LIGHT) {
                    val current = revision.value
                    DesktopTrayMenu({ actions += "fill-$current" }, { actions += "open-$current" },
                        { actions += "lock-$current" }, { actions += "exit-$current" }, {})
                } }
            }
        }
        listOf("fill", "open", "lock", "exit").forEach {
            onNodeWithTag("desktop_tray_$it").performScrollTo().assertIsDisplayed().performClick()
        }
        assertEquals(listOf("fill-1", "open-1", "lock-1", "exit-1"), actions)
        runOnIdle { revision.value = 2 }
        onNodeWithText("全局填充").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithText("退出 Monica").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("fill-1", "open-1", "lock-1", "exit-1", "fill-2", "exit-2"), actions)
    }

    @Test fun compactNativeFootprintKeepsFourMouseTargetsVisibleInFiveLanguages() {
        for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
            runDesktopComposeUiTest(width = 208, height = 176) {
                val actions = mutableListOf<String>()
                setContent { MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) {
                    DesktopTrayMenu({ actions += "fill" }, { actions += "open" }, { actions += "lock" },
                        { actions += "exit" }, {})
                } } }
                for (action in listOf("fill", "open", "lock", "exit")) {
                    val target = onNodeWithTag("desktop_tray_$action").assertIsDisplayed()
                    val bounds = target.fetchSemanticsNode().boundsInRoot
                    assertTrue(bounds.width > 100f && bounds.height >= 28f, "Compact mouse target must remain usable: $bounds")
                    target.performMouseInput { click() }
                }
                assertEquals(listOf("fill", "open", "lock", "exit"), actions)
                saveCompact(language.name.lowercase())
            }
        }
    }

    private fun ComposeUiTest.saveCompact(name: String) {
        val bitmap = onNodeWithTag("desktop_tray_menu").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val dir = File("../docs/design/20261124-compact-menus/compose").also { it.mkdirs() }
        check(ImageIO.write(image, "png", File(dir, "tray-$name.png")))
    }

    private fun ComposeUiTest.assertSurfaceAndSave(dark: Boolean) {
        val bitmap = onNodeWithTag("desktop_tray_menu").captureToImage()
        val pixels = bitmap.toPixelMap()
        assertEquals(monicaPalette(dark, com.monicapass.kmp.presentation.VaultColorScheme.DEFAULT, CustomColorSeeds()).surfaceContainer.toArgb(),
            pixels[2, bitmap.height / 2].toArgb())
        val evidenceDirectory = System.getProperty("monica.kmp.uiEvidenceDir") ?: return
        val directory = File(evidenceDirectory).apply { check(isDirectory || mkdirs()) }
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        try {
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
            check(ImageIO.write(image, "png", File(directory, "tray-menu-${if (dark) "dark" else "light"}.png")))
        } finally { image.flush() }
    }
}
