package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultNoteDraft
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.DesktopLocalKeePassGateway
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.SavedWebDavConnection
import com.monicapass.kmp.providers.webdav.WebDavAccount
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.settings.SettingsPage
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.*
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.jetbrains.compose.resources.getString
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.*

/** Exercise the production backup route with a temporary vault and a loopback-only WebDAV listing. */
@OptIn(ExperimentalTestApi::class)
class WebDavBackupPageInteractionTest {
    @Test fun connectedBackupWorkflowAtDesktopWidth() = workflow(1280, 900, 1f, false, "wide")
    @Test fun connectedBackupWorkflowAtLargeTextAndNarrowWidth() = workflow(900, 860, 1.5f, true, "narrow-large")

    private fun workflow(width: Int, height: Int, scale: Float, reduceMotion: Boolean, variant: String) {
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val previousLocale = Locale.getDefault()
        val workspace = Files.createTempDirectory("monica-webdav-page-proof-").toFile()
        MockWebServer().use { server ->
            try {
                val writes = AtomicInteger()
                val reads = AtomicInteger()
                val backup = runBlocking {
                    assertEquals(VaultCreateResult.Success, vault.create(MASTER))
                    vault.exportEncryptedBackup()
                }
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        if (request.method == "GET" && request.path == "/dav/Monthly%20snapshot.mkv-backup") {
                            reads.incrementAndGet()
                            return MockResponse().setBody(okio.Buffer().write(backup))
                        }
                        if (request.method != "PROPFIND") {
                            writes.incrementAndGet()
                            return MockResponse().setResponseCode(405)
                        }
                        val body = if (request.path == "/dav/") {
                            davResponse("/dav/", true) +
                                davResponse("/dav/Device%20archives/", true) +
                                davResponse("/dav/Monthly%20snapshot.mkv-backup", false, backup.size)
                        } else davResponse("/dav/Device%20archives/", true)
                        return MockResponse().setResponseCode(207).setHeader("Content-Type", "application/xml")
                            .setBody("<D:multistatus xmlns:D=\"DAV:\">$body</D:multistatus>")
                    }
                }
                val account = WebDavAccount(server.url("/dav/").toString(), "", "", allowInsecureHttp = true)
                runBlocking {
                    vault.saveProviderConnections(ProviderConnections(webDav = listOf(SavedWebDavConnection("proof", FIXTURE_NAME, account))),
                        vault.sessionGeneration, expected = vault.getProviderConnections())
                    vault.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, language = "en", themeMode = "DARK",
                        quickSetupCompleted = true, reduceAnimations = reduceMotion))
                    vault.lock()
                }
                runDesktopComposeUiTest(width = width, height = height) {
                    val keePass = DesktopLocalKeePassGateway(DesktopExchangeFileGateway(java.awt.Panel()))
                    var app: VaultAppState? = null
                    setContent {
                        CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                            Box(Modifier.fillMaxSize().testTag("backup-evidence-window")) {
                                App(vault, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory,
                                    System::currentTimeMillis, desktopWorkspaceEnabled = true,
                                    localKeePassGateway = keePass,
                                    backupPayloadStore = JvmBackupPayloadStore(workspace), onStateReady = { app = it })
                            }
                        }
                    }
                    waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                    val state = checkNotNull(app)
                    runOnIdle { state.unlock(MASTER) }
                    waitUntil(timeoutMillis = 20_000) { state.isUnlocked && !state.isBusy }
                    val dock = onNodeWithTag("desktop_dock")
                    val dockBounds = dock.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                    val settings = onNodeWithTag("dock_settings")
                    settings.assertIsDisplayed().performMouseInput { click() }
                    if (variant == "wide") {
                        onNode(hasTestTag("settings-overview-search")).performTextInput("WebDAV")
                    } else {
                        onNode(hasText(label(SettingsPage.DATA.label)) and hasClickAction()).performScrollTo().performClick()
                    }
                    onNode(hasText(label(Res.string.webdav_backup)) and hasClickAction()).performScrollTo().performClick()
                    val connection = onNode(hasText(FIXTURE_NAME) and hasClickAction()).performScrollTo().assertIsDisplayed()
                    snapshot(variant, "01-connection")
                    connection.performMouseInput { click() }
                    waitUntil(timeoutMillis = 20_000) { !state.providers.busy && state.providers.activeWebDavAccount != null }
                    onNodeWithTag("auto-backup-panel").assertIsDisplayed()
                    snapshot(variant, "02-workspace")
                    onNodeWithTag("webdav-more").performScrollToIfNeeded().performClick()
                    onNodeWithText(label(Res.string.providers_create_keepass)).assertIsDisplayed()
                    onNodeWithText(label(Res.string.providers_new_folder)).performClick()
                    onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).assertIsDisplayed()
                    onNode(hasText(label(Res.string.providers_cancel)) and hasAnyAncestor(isDialog())).performClick()
                    val configure = onNodeWithTag("auto-backup-settings").performScrollToIfNeeded()
                    configure.assertIsEnabled().performMouseInput { click() }
                    onNodeWithTag("auto-backup-hours").assertIsDisplayed()
                    onNodeWithTag("auto-backup-hours").performTextReplacement("12")
                    snapshot(variant, "03-schedule")
                    onNode(hasText(label(Res.string.providers_cancel)) and hasClickAction())
                        .assertIsDisplayed().performClick()
                    onNodeWithTag("auto-backup-hours").assertDoesNotExist()
                    assertFalse(runBlocking { vault.getAutomaticBackupConfig() }.enabled)
                    onNode(hasText("Device archives") and hasClickAction()).performScrollToIfNeeded().performClick()
                    waitUntil(timeoutMillis = 20_000) {
                        !state.providers.busy && state.providers.directory.value == "Device archives"
                    }
                    onNodeWithText(label(Res.string.webdav_no_backups)).performScrollToIfNeeded().assertIsDisplayed()
                    snapshot(variant, "04a-empty-directory")
                    onNode(hasContentDescription(label(Res.string.providers_parent)) and hasClickAction())
                        .performScrollToIfNeeded().assertIsEnabled().performClick()
                    waitUntil(timeoutMillis = 20_000) {
                        !state.providers.busy && state.providers.directory.value.isEmpty()
                    }
                    snapshot(variant, "04-return-workspace")
                    mainClock.autoAdvance = false
                    try {
                        onNode(hasContentDescription(label(Res.string.back)) and hasClickAction()).assertIsDisplayed().performClick()
                        mainClock.advanceTimeByFrame()
                        mainClock.advanceTimeByFrame()
                        waitForIdle()
                        onNodeWithTag("auto-backup-panel").assertDoesNotExist()
                        val returned = onNode(hasText(FIXTURE_NAME) and hasClickAction())
                        val start = returned.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                        mainClock.advanceTimeBy(64)
                        waitForIdle()
                        val middle = returned.fetchSemanticsNode().boundsInRoot
                        snapshot(variant, "05a-return-middle")
                        mainClock.advanceTimeBy(900)
                        waitForIdle()
                        val end = returned.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                        assertTrue(kotlin.math.abs(start.top - end.top) < .75f,
                            "The horizontal entrance must not turn into a vertical entrance during recomposition")
                        if (reduceMotion) {
                            assertTrue(kotlin.math.abs(start.left - end.left) < .75f)
                        } else {
                            assertTrue(start.left < end.left - .75f, "Back must enter from the preceding page direction")
                            assertTrue(middle.left > start.left && middle.left <= end.left + 1f,
                                "Back must render intermediate positions: $start -> $middle -> $end")
                        }
                    } finally { mainClock.autoAdvance = true }
                    assertEquals(dockBounds, dock.fetchSemanticsNode().boundsInRoot)
                    snapshot(variant, "05-return-connections")
                    assertEquals(0, reads.get())
                    if (variant == "wide") {
                        onNode(hasText(FIXTURE_NAME) and hasClickAction()).performClick()
                        waitUntil(timeoutMillis = 20_000) { !state.providers.busy && state.providers.activeWebDavAccount != null }
                        fun openRestore() {
                            onNode(hasContentDescription(label(Res.string.providers_actions)) and hasClickAction())
                                .performScrollToIfNeeded().performClick()
                            onNode(hasText(label(Res.string.providers_restore_backup)) and hasClickAction()).performClick()
                            waitUntil(timeoutMillis = 20_000) { !state.providers.busy && state.providers.remoteBackupReview != null }
                        }
                        val confirm = onNode(hasText(label(Res.string.providers_restore)) and hasClickAction())
                        openRestore()
                        confirm.assertIsNotEnabled()
                        onNode(hasText(label(Res.string.providers_cancel)) and hasClickAction()).performClick()
                        runOnIdle { assertNull(state.providers.remoteBackupReview) }
                        assertEquals(1, reads.get())
                        assertTrue(state.isUnlocked)
                        assertEquals(1, runBlocking { vault.getProviderConnections() }.webDav.size)
                        runOnIdle {
                            val sourceNote = VaultSecureItem("old-note", VaultSecureItemType.NOTE, "Previous vault", note = VaultNoteData("Draft"))
                            state.cacheNoteDraft(VaultNoteDraft(VaultNoteDraft.NEW_NOTE_KEY, sourceNote))
                        }
                        openRestore()
                        onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput(MASTER)
                        confirm.assertIsEnabled().performClick()
                        waitUntil(timeoutMillis = 20_000) { !state.isUnlocked && !vault.isUnlocked }
                        assertEquals(3, reads.get())
                        assertNull(state.providers.remoteBackupReview)
                        runOnIdle { state.unlock(MASTER) }
                        waitUntil(timeoutMillis = 20_000) { state.isUnlocked && !state.isBusy }
                        assertTrue(runBlocking { vault.getProviderConnections() }.webDav.isEmpty())
                        assertTrue(runBlocking { vault.getNoteDrafts() }.isEmpty())
                    }
                    assertEquals(0, writes.get(), "Browsing and restoring must not write to WebDAV")
                }
            } finally {
                vault.close()
                check(workspace.name.startsWith("monica-webdav-page-proof-"))
                workspace.deleteRecursively()
                Locale.setDefault(previousLocale)
            }
        }
    }

    private fun SemanticsNodeInteraction.performScrollToIfNeeded() = apply {
        if (!isDisplayed()) performScrollTo()
    }

    private fun label(resource: org.jetbrains.compose.resources.StringResource) = runBlocking { getString(resource) }

    private fun ComposeUiTest.snapshot(variant: String, name: String) {
        val output = System.getProperty("monica.kmp.uiEvidenceDir") ?: return
        val directory = File(output, "webdav-flow/$variant").apply { mkdirs() }
        store(onNodeWithTag("backup-evidence-window").captureToImage(), File(directory, "$name.png"))
        onAllNodes(isDialog()).let { dialogs ->
            if (dialogs.fetchSemanticsNodes().size == 1) {
                store(dialogs[0].captureToImage(), File(directory, "$name-overlay.png"))
            }
        }
    }

    private fun store(image: ImageBitmap, file: File) {
        val pixels = IntArray(image.width * image.height).also { image.readPixels(it) }
        val raster = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        raster.setRGB(0, 0, image.width, image.height, pixels, 0, image.width)
        check(ImageIO.write(raster, "png", file))
    }

    private fun davResponse(path: String, folder: Boolean, size: Int = 0): String {
        val type = if (folder) "<D:collection/>" else ""
        return """<D:response><D:href>$path</D:href><D:propstat><D:prop><D:resourcetype>$type</D:resourcetype><D:getcontentlength>$size</D:getcontentlength></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>"""
    }

    private companion object {
        const val MASTER = "Synthetic-WebDAV-layout-proof!"
        const val FIXTURE_NAME = "Personal backups"
    }
}
