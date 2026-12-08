package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.settings.SettingsPage
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Real settings routes must survive resizing and browsing must not persist a preference. */
@OptIn(ExperimentalTestApi::class)
class DesktopSettingsPageCoverageTest {
    @Test fun everySettingsPageKeepsItsRouteAndPreferencesAcrossResize() = pages(false, 1f)
    @Test fun everySettingsPageSupportsDarkLargeTextWithoutChangingPreferences() = pages(true, 1.5f)

    private fun pages(dark: Boolean, scale: Float) {
        val previousLocale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        runBlocking {
            assertEquals(VaultCreateResult.Success, service.create(MASTER))
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, language = "en",
                quickSetupCompleted = true, reduceAnimations = dark, themeMode = if (dark) "DARK" else "LIGHT"))
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1240, height = 900) {
                var app: VaultAppState? = null
                val width = mutableStateOf(1240)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                        Box(Modifier.width(width.value.dp).fillMaxHeight()) {
                            App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory,
                                System::currentTimeMillis, desktopWorkspaceEnabled = true, onStateReady = { app = it })
                        }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true && app?.isBusy == false }
                waitForIdle()
                val preferences = runBlocking { service.getUiPreferences() }
                verifySettingsFlow(dark)
                assertEquals(preferences, runBlocking { service.getUiPreferences() }, "The settings flow must not write preferences")
                // Passkeys/categories belong to their own destinations. Quick setup is a wizard;
                // CLI authorization uses dedicated synthetic gateway tests, not host configuration.
                val pages = SettingsPage.entries.filterNot { it in setOf(SettingsPage.PASSKEY,
                    SettingsPage.CATEGORIES, SettingsPage.QUICK_SETUP, SettingsPage.CLI_CENTER) }
                for (page in pages) {
                    runOnIdle { width.value = 1240; app!!.openSettingsPage(page.name) }
                    waitUntil(timeoutMillis = 15_000) { app!!.requestedSettingsPage == null }
                    waitForIdle()
                    onNodeWithTag("desktop_master_list").assertIsDisplayed()
                    onNodeWithTag("desktop_master_detail").assertIsDisplayed()
                    val title = runBlocking { getString(if (page == SettingsPage.NAVIGATION) Res.string.bottom_nav_settings else page.label) }
                    val heading = hasText(title) and hasAnyAncestor(hasTestTag("desktop_master_detail"))
                    assertTrue(onAllNodes(heading).fetchSemanticsNodes().any { it.boundsInRoot.height > 0 }, "${page.name}: visible title in detail")
                    capture("${page.name.lowercase()}-${if (dark) "dark" else "light"}-$scale")
                    runOnIdle { width.value = 860 }
                    waitForIdle()
                    onNodeWithTag("desktop_master_list").assertDoesNotExist()
                    onNodeWithTag("desktop_master_detail").assertIsDisplayed()
                    assertTrue(onAllNodes(heading).fetchSemanticsNodes().any { it.boundsInRoot.height > 0 }, "${page.name}: route survives compact resize")
                    assertEquals(preferences, runBlocking { service.getUiPreferences() }, "${page.name}: browsing/resizing must not save settings")
                }
                runOnIdle { app!!.lock() }
                waitUntil(timeoutMillis = 15_000) { !app!!.isUnlocked }
                onNodeWithTag("desktop_master_detail").assertDoesNotExist()
            }
        } finally { service.close(); java.util.Locale.setDefault(previousLocale) }
    }

    private fun ComposeUiTest.verifySettingsFlow(reduceMotion: Boolean) {
        val suffix = if (reduceMotion) "dark-large" else "light-normal"
        onNodeWithTag("dock_settings").assertIsDisplayed().performMouseInput { click() }
        val rail = onNodeWithTag("desktop_dock").assertIsDisplayed()
        val index = onNodeWithTag("desktop_master_list").assertIsDisplayed()
        val railBounds = rail.fetchSemanticsNode().boundsInRoot
        val indexBounds = index.fetchSemanticsNode().boundsInRoot
        val inIndex = hasAnyAncestor(hasTestTag("desktop_master_list"))
        val inDetail = hasAnyAncestor(hasTestTag("desktop_master_detail"))
        val about = runBlocking { getString(SettingsPage.ABOUT.label) }
        val trash = runBlocking { getString(SettingsPage.TRASH.label) }
        fun item(label: String) = onNode(inIndex and hasText(label) and hasClickAction())
        capture("01-index-$suffix", "settings-flow")
        item(about).performScrollTo().assertIsDisplayed().performMouseInput { click() }
        onNode(inDetail and hasText(about)).assertIsDisplayed()
        capture("02-about-$suffix", "settings-flow")

        val trashItem = item(trash).performScrollTo().assertIsDisplayed()
        mainClock.autoAdvance = false
        try {
            trashItem.performMouseInput { click() }
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            waitForIdle()
            onNode(inDetail and hasText(about)).assertDoesNotExist()
            val trashHeading = onNode(inDetail and hasText(trash))
            val early = trashHeading.fetchSemanticsNode().boundsInRoot
            assertEquals(railBounds, rail.fetchSemanticsNode().boundsInRoot)
            assertEquals(indexBounds, index.fetchSemanticsNode().boundsInRoot)
            mainClock.advanceTimeBy(900L)
            waitForIdle()
            val settled = trashHeading.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val movement = kotlin.math.abs(early.top - settled.top) + kotlin.math.abs(early.left - settled.left)
            if (reduceMotion) assertTrue(movement < 0.75f, "Reduce Animations should settle on the first frame")
            else assertTrue(movement >= 0.75f, "Settings detail should transition without moving the shell")
        } finally { mainClock.autoAdvance = true }

        capture("03-recycle-bin-$suffix", "settings-flow")
        val back = runBlocking { getString(Res.string.back) }
        onNode(inDetail and hasContentDescription(back)).assertIsDisplayed().performMouseInput { click() }
        onNode(inDetail and hasText(trash)).assertDoesNotExist()
        onNode(inDetail and hasText(about)).assertDoesNotExist()
        assertEquals(railBounds, rail.fetchSemanticsNode().boundsInRoot)
        assertEquals(indexBounds, index.fetchSemanticsNode().boundsInRoot)
        capture("04-return-$suffix", "settings-flow")
    }

    private fun ComposeUiTest.capture(name: String, folder: String = "settings-pages") {
        val root = System.getProperty("monica.kmp.uiEvidenceDir") ?: return
        val file = File(root, "$folder/$name.png").apply { parentFile.mkdirs() }
        val bitmap = onNodeWithTag("workspace-status-host").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(ImageIO.write(image, "png", file))
    }

    companion object { private const val MASTER = "Synthetic-Settings-Page-Coverage!" }
}
