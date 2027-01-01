package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.platform.WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY
import com.monicapass.kmp.platform.AWT_DISABLE_MIXING_PROPERTY
import com.monicapass.kmp.platform.applyDesktopWindowAppearance
import com.monicapass.kmp.platform.configureDesktopRenderingDefaults
import com.monicapass.kmp.platform.opaqueAwtColor
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.runBlocking
import java.awt.Canvas
import java.awt.Color
import javax.swing.JFrame
import javax.swing.JPanel
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopResizeStabilityTest {
    private val inList = hasAnyAncestor(hasTestTag("desktop_master_list"))
    private val inDetail = hasAnyAncestor(hasTestTag("desktop_master_detail"))

    @Test fun windowsRenderingDefaultsEnableSynchronousLiveResizeWithoutOverridingCaller() {
        val original = System.getProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY)
        val originalMixing = System.getProperty(AWT_DISABLE_MIXING_PROPERTY)
        try {
            System.clearProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY)
            System.clearProperty(AWT_DISABLE_MIXING_PROPERTY)
            configureDesktopRenderingDefaults(isWindows = false)
            assertNull(System.getProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY))
            assertNull(System.getProperty(AWT_DISABLE_MIXING_PROPERTY))

            configureDesktopRenderingDefaults(isWindows = true)
            assertEquals("true", System.getProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY))
            assertEquals("true", System.getProperty(AWT_DISABLE_MIXING_PROPERTY))

            System.setProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY, "false")
            System.setProperty(AWT_DISABLE_MIXING_PROPERTY, "false")
            configureDesktopRenderingDefaults(isWindows = true)
            assertEquals("false", System.getProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY))
            assertEquals("false", System.getProperty(AWT_DISABLE_MIXING_PROPERTY))
        } finally {
            if (originalMixing == null) System.clearProperty(AWT_DISABLE_MIXING_PROPERTY)
            else System.setProperty(AWT_DISABLE_MIXING_PROPERTY, originalMixing)
            if (original == null) System.clearProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY)
            else System.setProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY, original)
        }
    }

    @Test fun windowAppearanceSyncsOpaqueBackgroundAcrossSwingContainers() {
        val frame = JFrame()
        val innerPanel = JPanel()
        val canvas = Canvas()
        innerPanel.add(canvas)
        frame.contentPane.add(innerPanel)
        try {
            val darkSurface = 0xFF141218.toInt()
            val darkText = 0xFFE6E0E9.toInt()
            applyDesktopWindowAppearance(frame, darkSurface, darkText, dark = true)
            val expectedDark = opaqueAwtColor(darkSurface)
            assertEquals(expectedDark, frame.background)
            assertEquals(expectedDark, frame.rootPane.background)
            assertEquals(expectedDark, frame.layeredPane.background)
            assertEquals(expectedDark, frame.contentPane.background)
            assertEquals(expectedDark, innerPanel.background)
            assertEquals(expectedDark, canvas.background)
            assertEquals(255, frame.background.alpha)

            val lightSurface = 0xFFFEF7FF.toInt()
            val lightText = 0xFF1D1B20.toInt()
            applyDesktopWindowAppearance(frame, lightSurface, lightText, dark = false)
            val expectedLight = Color(0xFE, 0xF7, 0xFF)
            assertEquals(expectedLight, frame.background)
            assertEquals(expectedLight, frame.contentPane.background)
            assertEquals(expectedLight, innerPanel.background)
            assertEquals(expectedLight, canvas.background)
        } finally {
            frame.dispose()
        }
    }

    @Test fun settingsShellResizeSwitchesAtomicallyWithoutMismatchedBoundsOrLag() = withSettingsUi { _, width ->
        // Seed search text to verify Settings overview survives repeated breakpoint crossings intact.
        onNode(hasTestTag("settings-overview-search")).performTextInput("安全")
        onNode(hasTestTag("settings-overview-search")).assertTextContains("安全")

        val widths = listOf(1180, 980, 940, 900, 899, 840, 700, 899, 900, 920, 1040, 860, 960, 1180)
        mainClock.autoAdvance = false
        try {
            for (targetWidth in widths) {
                runOnIdle { width.value = targetWidth }
                // Assert on the VERY FIRST rendered frame after resize: no 1-frame stale shell lag.
                mainClock.advanceTimeByFrame()
                val expectedWidth = targetWidth.dp
                if (targetWidth >= 900) {
                    val dock = onNodeWithTag("desktop_dock").assertIsDisplayed().getUnclippedBoundsInRoot()
                    val list = onNodeWithTag("desktop_master_list").assertIsDisplayed().getUnclippedBoundsInRoot()
                    val handle = onNodeWithTag("desktop_split_handle").assertIsDisplayed().getUnclippedBoundsInRoot()
                    val detail = onNodeWithTag("desktop_master_detail").assertIsDisplayed().getUnclippedBoundsInRoot()
                    onNodeWithTag("workspace-status-inset").assertExists()

                    val bar = onNodeWithTag("settings-overview-toolbar").getUnclippedBoundsInRoot()
                    val search = onNodeWithTag("settings-overview-search").getUnclippedBoundsInRoot()
                    assertTrue(bar.left == list.left && bar.right == list.right && bar.top == list.top && bar.top == detail.top)
                    assertTrue(search.left >= bar.left && search.right <= bar.right && search.top >= bar.top && search.bottom <= bar.bottom)
                    assertTrue(abs((list.left - dock.right).value) <= 2f, "List must start beside dock at $targetWidth: dock=$dock list=$list")
                    assertTrue(handle.left >= list.right - 1.dp, "Handle must follow list at $targetWidth")
                    assertTrue(detail.left >= handle.right - 1.dp, "Detail must follow handle at $targetWidth")
                    assertTrue(abs((detail.right - expectedWidth).value) <= 2f, "Detail right edge must fill viewport at $targetWidth: detail=$detail")
                    assertTrue((detail.right - detail.left) >= 359.dp, "Detail must retain minimum width at $targetWidth: detail=$detail")
                } else {
                    onNodeWithTag("desktop_dock").assertDoesNotExist()
                    onNodeWithTag("desktop_master_detail").assertDoesNotExist()
                    onNodeWithTag("desktop_split_handle").assertDoesNotExist()
                    onNodeWithTag("workspace-status-inset").assertDoesNotExist()
                    val list = onNodeWithTag("desktop_master_list").assertIsDisplayed().getUnclippedBoundsInRoot()
                    assertTrue(abs(list.left.value) <= 1f, "Compact list must start at left edge at $targetWidth: list=$list")
                    assertTrue(abs((list.right - expectedWidth).value) <= 2f, "Compact list must fill full width at $targetWidth: list=$list")
                }
            }
        } finally {
            mainClock.autoAdvance = true
        }
        onNode(hasTestTag("settings-overview-search")).assertTextContains("安全")
    }

    @Test fun settingsSelectedDetailStaysBoundMatchedAcrossRepeatedBreakpointResizes() = withSettingsUi { _, width ->
        onNode(hasText("外观") and hasClickAction() and inList).performScrollTo().performClick()
        await(hasText("深色") and inDetail)

        mainClock.autoAdvance = false
        try {
            for (targetWidth in listOf(1180, 900, 899, 720, 900, 950, 860, 1180)) {
                runOnIdle { width.value = targetWidth }
                mainClock.advanceTimeByFrame()
                val expectedWidth = targetWidth.dp
                val detail = onNodeWithTag("desktop_master_detail").assertIsDisplayed().getUnclippedBoundsInRoot()
                val header = onNodeWithTag("settings-detail-toolbar").getUnclippedBoundsInRoot()
                assertTrue(header.top == detail.top && header.left == detail.left && header.right == detail.right)
                if (targetWidth < 900) onNodeWithTag("settings-overview-toolbar").assertDoesNotExist()
                assertTrue(abs((detail.right - expectedWidth).value) <= 2f, "Detail right edge mismatch at $targetWidth: $detail")
                if (targetWidth >= 900) {
                    onNodeWithTag("desktop_dock").assertIsDisplayed()
                    onNodeWithTag("desktop_master_list").assertIsDisplayed()
                    onNodeWithTag("desktop_split_handle").assertIsDisplayed()
                } else {
                    onNodeWithTag("desktop_dock").assertDoesNotExist()
                    onNodeWithTag("desktop_master_list").assertDoesNotExist()
                    onNodeWithTag("desktop_split_handle").assertDoesNotExist()
                    assertTrue(abs(detail.left.value) <= 1f, "Compact detail must fill from left edge at $targetWidth: $detail")
                }
            }
        } finally {
            mainClock.autoAdvance = true
        }
        onNode(hasText("深色") and inDetail).assertIsDisplayed()
    }

    private fun withSettingsUi(block: ComposeUiTest.(VaultAppState, androidx.compose.runtime.MutableState<Int>) -> Unit) {
        val locale = java.util.Locale.getDefault()
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            service.saveUiPreferences(
                VaultUiPreferences(
                    defaultsVersion = 4,
                    themeMode = VaultThemeMode.DARK.name,
                    language = "zh",
                    quickSetupCompleted = true,
                    reduceAnimations = false,
                    screenshotProtectionEnabled = false,
                ),
            )
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1180, height = 820) {
                var app: VaultAppState? = null
                val width = mutableStateOf(1180)
                setContent {
                    Box(Modifier.width(width.value.dp).fillMaxHeight()) {
                        App(
                            service,
                            UnavailableExchangeFileGateway,
                            UnavailableRemoteTransportFactory,
                            System::currentTimeMillis,
                            desktopWorkspaceEnabled = true,
                            onStateReady = { app = it },
                        )
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true }
                runOnIdle { app!!.selectDestination(VaultDestination.SETTINGS) }
                await(hasTestTag("settings-overview-search"))
                block(app!!, width)
            }
        } finally {
            service.close()
            java.util.Locale.setDefault(locale)
        }
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    companion object {
        private const val MASTER = "Synthetic-Resize-Stability!"
    }
}
