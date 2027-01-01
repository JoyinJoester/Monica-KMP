package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.ui.capturePageDesign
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

    @Test
    fun populatedRecycleBinRestoresProjectAndRequiresConfirmationBeforeClearing() {
        val previousLocale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val entries = listOf(
            VaultEntry("recycle-a", "Archive accounts", "work account", "test-a", passwordGroupId = "recycle-project"),
            VaultEntry("recycle-b", "Archive accounts", "personal account", "test-b", passwordGroupId = "recycle-project"),
        )
        val note = VaultSecureItem("recycle-note", VaultSecureItemType.NOTE, "Travel note", note = VaultNoteData("Synthetic note"))
        try {
            runBlocking {
                assertEquals(VaultCreateResult.Success, service.create(MASTER))
                entries.forEach { service.saveEntry(it, 100); service.softDelete(it.id, 200) }
                service.saveSecureItem(note, 100)
                service.softDeleteSecureItem(note.id, 200)
                service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, language = "en",
                    quickSetupCompleted = true, reduceAnimations = true, themeMode = "DARK"))
                service.lock()
            }
            runDesktopComposeUiTest(width = 1120, height = 900) {
                var app: VaultAppState? = null
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                        App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory,
                            System::currentTimeMillis, desktopWorkspaceEnabled = true, onStateReady = { app = it })
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                val state = checkNotNull(app)
                runOnIdle { state.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { state.isUnlocked && !state.isBusy }
                val detail = hasAnyAncestor(hasTestTag("desktop_master_detail"))
                val dialog = hasAnyAncestor(isDialog())
                fun action(text: String, scope: SemanticsMatcher = detail) = onNode(scope and hasText(text) and hasClickAction())
                fun label(resource: org.jetbrains.compose.resources.StringResource) = runBlocking { getString(resource) }
                fun deletedNote() = runBlocking { service.getSecureItems().singleOrNull { it.id == note.id }?.isDeleted == true }

                onNodeWithTag("dock_settings").assertIsDisplayed().performMouseInput { click() }
                onNode(hasAnyAncestor(hasTestTag("desktop_master_list")) and hasText(label(SettingsPage.TRASH.label)) and hasClickAction())
                    .performScrollTo().performClick()
                onNode(detail and hasText(note.title)).performScrollTo().assertIsDisplayed()
                assertEquals(onNodeWithTag("settings-overview-toolbar").getUnclippedBoundsInRoot().bottom,
                    onNodeWithTag("settings-detail-toolbar").getUnclippedBoundsInRoot().bottom)
                capture("01-populated", "trash-flow")
                action(label(Res.string.expand)).performScrollTo().performClick()
                entries.forEach { onNode(detail and hasText(it.username)).performScrollTo().assertIsDisplayed() }
                capture("02-project-members", "trash-flow")

                val cancel = label(Res.string.attachment_move_dialog_cancel)
                val delete = label(Res.string.timeline_permanent_delete_title)
                action(label(Res.string.collapse)).performScrollTo().performClick()
                entries.forEach { onNode(detail and hasText(it.username)).assertDoesNotExist() }
                action(label(Res.string.expand)).performScrollTo().performClick()
                onAllNodes(detail and hasText(delete) and hasClickAction()).onFirst().performScrollTo().performClick()
                action(delete, dialog).assertIsDisplayed()
                action(cancel, dialog).performClick()
                assertEquals(entries.map { it.id }.toSet(), runBlocking { service.getAll().filter { it.isDeleted }.map { it.id }.toSet() })
                entries.forEach { onNode(detail and hasText(it.username)).assertExists() }

                val restore = runBlocking { getString(Res.string.ux_restore_project, entries.size) }
                action(restore).performScrollTo().performClick()
                waitUntil(timeoutMillis = 15_000) {
                    !state.exchangeBusy && runBlocking { service.getAll().let { it.size == entries.size && it.none { row -> row.isDeleted } } }
                }
                val restored = runBlocking { service.getAll().associate { it.id to it.password } }
                assertEquals(entries.associate { it.id to it.password }, restored)
                assertTrue(deletedNote())

                action(delete).performScrollTo().performClick()
                action(delete, dialog).assertIsDisplayed()
                onNode(isDialog()).capturePageDesign("trash-flow/03-permanent-delete")
                action(cancel, dialog).performClick()
                assertTrue(deletedNote())

                val empty = label(Res.string.timeline_empty_action)
                action(empty).assertIsDisplayed().performClick()
                action(empty, dialog).assertIsDisplayed()
                onNode(isDialog()).capturePageDesign("trash-flow/04-confirm-empty")
                assertTrue(deletedNote())
                action(cancel, dialog).performClick()
                assertTrue(deletedNote())
                action(empty).performClick()
                action(empty, dialog).performClick()
                waitUntil(timeoutMillis = 15_000) { !state.exchangeBusy && !deletedNote() }
                assertTrue(runBlocking { service.getSecureItems().none { it.id == note.id } })
                onNode(detail and hasText(label(Res.string.timeline_trash_empty_title))).assertIsDisplayed()
                action(empty).assertDoesNotExist()
                capture("05-empty-after-confirmation", "trash-flow")
            }
        } finally { service.close(); java.util.Locale.setDefault(previousLocale) }
    }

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
                    val title = runBlocking { getString(page.label) }
                    val heading = hasText(title) and hasAnyAncestor(hasTestTag("desktop_master_detail"))
                    assertTrue(onAllNodes(heading).fetchSemanticsNodes().any { it.boundsInRoot.height > 0 }, "${page.name}: visible title in detail")
                    capture("${page.name.lowercase()}-${if (dark) "dark" else "light"}-$scale")
                    if (page == SettingsPage.PASSWORD_LIST_CUSTOMIZATION) {
                        val filters = onNodeWithText(runBlocking { getString(Res.string.password_list_quick_filters_content_title) })
                        val favorites = onNode(hasText(runBlocking { getString(Res.string.password_list_quick_filter_favorite) }) and
                            hasAnyAncestor(hasTestTag("desktop_master_detail")))
                        favorites.assertDoesNotExist()
                        filters.performScrollTo().performClick()
                        favorites.performScrollTo().assertIsDisplayed().assertIsOn()
                        filters.performScrollTo().performClick()
                        favorites.assertDoesNotExist()
                    }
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
        item(about).performScrollTo().assertIsDisplayed().assertTextEquals(about).performMouseInput { click() }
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
