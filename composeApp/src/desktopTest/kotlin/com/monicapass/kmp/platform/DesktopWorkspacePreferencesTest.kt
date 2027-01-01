package com.monicapass.kmp.platform

import java.awt.Rectangle
import java.awt.Frame
import java.awt.event.WindowEvent
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.*
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.presentation.VaultAppearance
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme

class DesktopWorkspacePreferencesTest {
    @Test fun passwordHintsRequireOptInAndCanBeDisabledAgain() = withDirectory { root ->
        val file = root.resolve("desktop-ui.properties").toFile()
        DesktopWorkspacePreferences(file).use {
            assertFalse(it.fillHintsEnabled())
            it.rememberFillHints(true)
        }
        DesktopWorkspacePreferences(file).use {
            assertTrue(it.fillHintsEnabled())
            it.rememberFillHints(false)
        }
        DesktopWorkspacePreferences(file).use { assertFalse(it.fillHintsEnabled()) }
    }

    @Test fun appearanceSurvivesReopenAndStoresOnlyTheAppearanceAllowlist() = withDirectory { root ->
        val file = root.resolve("desktop-ui.properties").toFile()
        val appearance = VaultAppearance(VaultThemeMode.DARK, VaultColorScheme.CUSTOM,
            CustomColorSeeds(primary = 0x00123456L, neutral = 0x00876543L), true, PaletteTuning(contrast = 42, invert = true))
        DesktopWorkspacePreferences(file).use { it.rememberAppearance(appearance) }
        DesktopWorkspacePreferences(file).use {
            assertEquals(appearance.copy(customColorSeeds = appearance.customColorSeeds.normalized()), it.appearance())
        }
        val saved = Properties().apply { file.reader(Charsets.UTF_8).use(::load) }
        assertEquals(setOf("appearance.mode", "appearance.palette", "appearance.oled", "appearance.tuning", "appearance.seed.primary",
            "appearance.seed.secondary", "appearance.seed.tertiary", "appearance.seed.neutral", "appearance.seed.neutralVariant"),
            saved.stringPropertyNames())
    }

    @Test fun malformedAppearanceFallsBackWithoutRewritingMetadataOnRead() = withDirectory { root ->
        val file = root.resolve("desktop-ui.properties").toFile()
        val text = "appearance.mode=invalid\nappearance.palette=unknown\nappearance.tuning=invalid\nappearance.oled=anything\n" +
            "appearance.seed.primary=-1\nappearance.seed.secondary=4294967296\nappearance.seed.neutral=invalid\n"
        file.writeText(text)
        DesktopWorkspacePreferences(file).use { assertEquals(VaultAppearance(), it.appearance()) }
        assertEquals(text, file.readText())
    }

    @Test fun windowOnRemovedMonitorIsClampedToAnExistingWorkArea() {
        val restored = assertNotNull(clampDesktopWindowBounds(DesktopWindowBounds(-2400, -900, 1180, 760, true), listOf(Rectangle(0, 0, 1920, 1040))))
        assertEquals(DesktopWindowBounds(0, 0, 1180, 760, true), restored)
        val small = assertNotNull(clampDesktopWindowBounds(DesktopWindowBounds(200, 200, 100, 100), listOf(Rectangle(10, 20, 500, 300))))
        assertEquals(DesktopWindowBounds(10, 20, 500, 300), small)
        assertNull(clampDesktopWindowBounds(restored, emptyList()))
    }

    @Test fun windowUsesTheMonitorItOverlapsAndKeepsTheWholeWindowVisible() {
        val screens = listOf(Rectangle(-1920, 0, 1920, 1040), Rectangle(0, 0, 1920, 1040))
        val restored = assertNotNull(clampDesktopWindowBounds(DesktopWindowBounds(-1850, 930, 900, 600), screens))
        assertEquals(-1850, restored.x)
        assertEquals(440, restored.y)
        assertEquals(900, restored.width)
    }

    @Test fun geometryAndSeparateUnicodeDirectoriesSurviveReopenWithoutDraftContent() = withDirectory { root ->
        val open = Files.createDirectory(root.resolve("导入 文件夹")).toFile()
        val save = Files.createDirectory(root.resolve("导出 文件夹")).toFile()
        val file = root.resolve("desktop-ui.properties").toFile()
        DesktopWorkspacePreferences(file).use { preferences ->
            preferences.rememberDirectory(false, open)
            preferences.rememberDirectory(true, save)
            preferences.rememberWindow(DesktopWindowBounds(30, 40, 1000, 700, true))
            preferences.flush()
        }
        DesktopWorkspacePreferences(file).use { preferences ->
            assertEquals(open, preferences.directory(false))
            assertEquals(save, preferences.directory(true))
            assertEquals(DesktopWindowBounds(30, 40, 1000, 700, true), preferences.windowBounds(listOf(Rectangle(0, 0, 1920, 1040))))
        }
        val saved = Properties().apply { file.reader(Charsets.UTF_8).use(::load) }
        assertEquals(setOf("directory.open", "directory.save", "window.x", "window.y", "window.width", "window.height", "window.maximized"), saved.stringPropertyNames())
        assertFalse(root.toFile().listFiles().orEmpty().any { it.name.startsWith(".desktop-ui-") })
    }

    @Test fun malformedOversizedAndUnknownPreferencesAreIgnoredWithoutRewritingOnRead() = withDirectory { root ->
        val file = root.resolve("desktop-ui.properties").toFile()
        val oversized = "window.x=" + "1".repeat(40_000)
        file.writeText(oversized)
        DesktopWorkspacePreferences(file).use { preferences ->
            assertNull(preferences.directory(false))
            assertNull(preferences.windowBounds(listOf(Rectangle(0, 0, 1920, 1040))))
        }
        assertEquals(oversized, file.readText())
        file.writeText("window.x=no\nwindow.y=0\nwindow.width=900\nwindow.height=700\nunknown=retain-until-write\n")
        DesktopWorkspacePreferences(file).use { preferences ->
            assertNull(preferences.windowBounds(listOf(Rectangle(0, 0, 1920, 1040))))
            preferences.rememberWindow(DesktopWindowBounds(0, 0, 900, 700))
            preferences.flush()
        }
        assertFalse(file.readText().contains("unknown="))
    }

    @Test fun missingAndDeletedDirectoriesAreNotCreatedOrReturned() = withDirectory { root ->
        val existing = Files.createDirectory(root.resolve("existing")).toFile()
        DesktopWorkspacePreferences(root.resolve("desktop-ui.properties").toFile()).use { preferences ->
            preferences.rememberDirectory(false, root.resolve("missing").toFile())
            assertFalse(Files.exists(root.resolve("missing")))
            assertNull(preferences.directory(false))
            preferences.rememberDirectory(false, existing)
            Files.delete(existing.toPath())
            assertNull(preferences.directory(false))
        }
    }

    @Test fun restoredMaximizedWindowRetainsItsNormalBoundsAndObserverDetaches() = withDirectory { root ->
        val file = root.resolve("desktop-ui.properties").toFile()
        val normal = DesktopWindowBounds(45, 65, 980, 690, true)
        DesktopWorkspacePreferences(file).use { preferences ->
            SwingUtilities.invokeAndWait {
                val frame = JFrame("Synthetic maximized workspace observer")
                try {
                    frame.setBounds(0, 0, 1920, 1040)
                    frame.extendedState = Frame.MAXIMIZED_BOTH
                    val originalComponentListeners = frame.componentListeners.size
                    val originalStateListeners = frame.windowStateListeners.size
                    val observer = DesktopWindowPreferencesObserver(frame, preferences, normal)
                    observer.attach()
                    assertEquals(originalComponentListeners + 1, frame.componentListeners.size)
                    assertEquals(originalStateListeners + 1, frame.windowStateListeners.size)
                    frame.windowStateListeners.forEach { listener ->
                        listener.windowStateChanged(WindowEvent(frame, WindowEvent.WINDOW_STATE_CHANGED, Frame.NORMAL, Frame.MAXIMIZED_BOTH))
                    }
                    assertEquals(normal, preferences.windowBounds(listOf(Rectangle(0, 0, 1920, 1040))))
                    observer.close()
                    observer.close()
                    assertEquals(originalComponentListeners, frame.componentListeners.size)
                    assertEquals(originalStateListeners, frame.windowStateListeners.size)
                } finally { frame.dispose() }
            }
        }
    }

    @Test fun fillPlacementDefaultsToFixedAndRestoresOnlyGeometry() = withDirectory { directory ->
        val file = directory.resolve("fill-ui.properties").toFile()
        DesktopWorkspacePreferences(file).use { preferences ->
            assertEquals(DesktopFillPlacement.FIXED, preferences.fillPlacement())
            assertNull(preferences.fillPosition())
            preferences.rememberFillPlacement(DesktopFillPlacement.FLOATING)
            preferences.rememberFillPosition(java.awt.Point(-1700, 100))
        }
        DesktopWorkspacePreferences(file).use { preferences ->
            assertEquals(DesktopFillPlacement.FLOATING, preferences.fillPlacement())
            assertEquals(java.awt.Point(-1700, 100), preferences.fillPosition())
            preferences.rememberFillPlacement(DesktopFillPlacement.FIXED)
        }
        DesktopWorkspacePreferences(file).use { assertEquals(DesktopFillPlacement.FIXED, it.fillPlacement()) }
    }

    private fun withDirectory(block: (Path) -> Unit) {
        val directory = Files.createTempDirectory("monica-workspace-prefs-test-")
        try { block(directory) } finally {
            check(directory.fileName.toString().startsWith("monica-workspace-prefs-test-"))
            directory.toFile().deleteRecursively()
        }
    }
}
