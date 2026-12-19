package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.platform.LocalAppResumed
import kotlinx.coroutines.*
import org.junit.Test
import java.util.Locale
import java.io.File
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class CloudWorkspaceInteractionTest {
    @Test fun leavingCloudAccountRemovesPathImmediatelyAndCollapsesHeaderWithMotionPreference() {
        val fixture = CloudWorkspaceFixture()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val state = fixture.state(scope)
        var reduced by mutableStateOf(false)
        try {
            runBlocking { fixture.prepare() }
            state.show()
            runDesktopComposeUiTest(width = 1100, height = 900) {
                setContent {
                    CompositionLocalProvider(LocalAppResumed provides true) {
                        MonicaTheme(themeMode = VaultThemeMode.LIGHT) { CloudWorkspaceScreen(state, reduceAnimations = reduced) }
                    }
                }
                fun headerHeight() = onNodeWithTag("cloud-browser-header").fetchSemanticsNode().size.height
                waitUntil(timeoutMillis = 10_000) { !state.busy && state.accounts.isNotEmpty() }
                waitForIdle()
                val collapsed = headerHeight()
                for (reduce in listOf(false, true)) {
                    runOnIdle { reduced = reduce }
                    onNodeWithTag("cloud-account-${fixture.account.identity}").performClick()
                    waitUntil(timeoutMillis = 10_000) { state.path.size == 1 && !state.busy }
                    waitForIdle()
                    val expanded = headerHeight()
                    assertTrue(expanded > collapsed)
                    mainClock.autoAdvance = false
                    runOnIdle { state.back() }
                    mainClock.advanceTimeByFrame()
                    onNodeWithText(fixture.root.name).assertDoesNotExist()
                    if (reduce) {
                        assertEquals(collapsed, headerHeight())
                    } else {
                        mainClock.advanceTimeBy(48)
                        val middle = headerHeight()
                        assertTrue(middle in (collapsed + 1) until expanded, "Header height $expanded -> $middle -> $collapsed")
                        mainClock.advanceTimeBy(1000)
                        assertEquals(collapsed, headerHeight())
                    }
                    mainClock.autoAdvance = true
                }
            }
        } finally {
            state.lock()
            scope.cancel()
            runBlocking { fixture.close() }
        }
    }

    @Test fun accountSignInHasOneErrorAndOneCancelActionAcrossDesktopWidths() {
        val fixture = CloudWorkspaceFixture()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val state = fixture.state(scope)
        var narrow by mutableStateOf(false)
        try {
            runBlocking { fixture.prepare() }
            state.show()
            runDesktopComposeUiTest(width = 1100, height = 1000) {
                setContent {
                    CompositionLocalProvider(LocalAppResumed provides true) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) {
                            MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                                CloudWorkspaceScreen(state, Modifier.fillMaxWidth(if (narrow) 0.6f else 1f), reduceAnimations = true)
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 10_000) { !state.busy && state.accounts.isNotEmpty() }
                // The fixture always returns a OneDrive account, even when Google Drive was requested.
                onNodeWithTag("cloud-sign-in-GOOGLE_DRIVE").performClick()
                waitUntil(timeoutMillis = 10_000) { !state.busy && state.problem == CloudUiProblem.ACCOUNT_CHANGED }
                onNodeWithTag("cloud-problem").assertIsDisplayed()
                capture("desktop-account-error")
                runOnIdle { narrow = true }
                onNodeWithTag("cloud-problem").assertIsDisplayed()
                runOnIdle { fixture.authRelease = CompletableDeferred() }
                onNodeWithTag("cloud-sign-in-ONEDRIVE").performClick()
                waitUntil(timeoutMillis = 10_000) { state.authenticating && fixture.authCalls == 2 }
                onNodeWithTag("cloud-problem").assertDoesNotExist()
                onNodeWithText("Cancel").assertDoesNotExist()
                runOnIdle { narrow = false }
                onNodeWithText("Cancel").assertDoesNotExist()
                onNodeWithTag("cloud-cancel").assertIsDisplayed().performClick()
                fixture.authRelease!!.complete(Unit)
                onNodeWithTag("cloud-refresh").assertIsDisplayed()
                assertFalse(state.busy)
                assertNull(state.activeAccount)
            }
        } finally {
            state.lock()
            scope.cancel()
            runBlocking { fixture.close() }
        }
    }

    @Test fun reachableCloudRowsSupportSelectionRightClickDoubleClickKeyboardAndLongList() {
        val f = CloudWorkspaceFixture(); val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val app = VaultAppState(f.vault, scope, { 1000 }, backupPayloadStore = f.payloads, cloudGateway = f.gateway)
        val state = app.providers.cloud
        try {
            runBlocking { f.prepare() }; app.providers.show()
            runDesktopComposeUiTest(width = 1100, height = 1000) {
                setContent {
                    val base = LocalWindowInfo.current
                    val window = remember(base) { object : WindowInfo by base { override val isWindowFocused = true } }
                    CompositionLocalProvider(LocalWindowInfo provides window, LocalAppResumed provides true) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { ProviderWorkspaceScreen(app) } }
                    }
                }
                onNodeWithText("Cloud files").performClick()
                waitUntil(timeoutMillis = 10_000) { state.visible && !state.busy && state.accounts.isNotEmpty() }
                onNodeWithTag("cloud-account-${f.account.identity}").performClick()
                waitUntil(timeoutMillis = 10_000) { state.entries.size == 2 && !state.busy }
                onNodeWithTag("cloud-open-selected").assertIsNotEnabled()
                onNodeWithTag("cloud-file-database").performMouseInput { click() }
                waitUntil(timeoutMillis = 5_000) { state.selection == f.file.key }
                assertEquals(f.file.key, state.selection); onNodeWithTag("cloud-open-selected").assertIsEnabled()
                onNodeWithTag("cloud-file-folder").performMouseInput { click(button = MouseButton.Secondary) }
                assertEquals(f.file.key, state.selection); assertEquals(1, state.path.size)
                onNodeWithText("File details").performClick(); onNodeWithText("folder").assertExists()
                onNodeWithText("Cancel").performClick(); assertEquals(1, state.path.size)
                onNodeWithTag("cloud-file-folder").performMouseInput { doubleClick() }
                waitUntil(timeoutMillis = 10_000) { state.path.size == 2 && !state.busy }
                onNodeWithTag("cloud-back").performClick(); waitUntil(timeoutMillis = 10_000) { state.path.size == 1 && !state.busy }
                onNodeWithTag("cloud-file-database").performMouseInput { click() }
                waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("cloud-file-database") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
                assertEquals(f.file.key, state.selection)
                onNodeWithTag("cloud-file-database").assertIsFocused()
                onNodeWithTag("cloud-file-database").performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("cloud-unlock-password").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("cloud-unlock-password").assertExists()
                onNodeWithTag("cloud-unlock-confirm").assertIsNotEnabled()
                onNodeWithText("Cancel").performClick()
                runOnIdle { f.rows.addAll((1..80).map { f.file.copy(key = f.file.key.copy(itemId = "long-$it"), name = "File $it.kdbx") }); state.refresh() }
                waitUntil(timeoutMillis = 10_000) { state.entries.size == 82 && !state.busy }
                onNodeWithTag("cloud-files").performMouseInput { moveTo(center); scroll(1000f) }
                waitForIdle()
                onNodeWithTag("cloud-file-folder").assertDoesNotExist()
                onNodeWithTag("cloud-files").performMouseInput { moveTo(center); scroll(-1000f) }
                waitForIdle()
                onNodeWithTag("cloud-file-folder").assertIsDisplayed()
                val scrollbar = onAllNodesWithTag("desktop_list_scrollbar")[1]
                scrollbar.performMouseInput {
                    moveTo(Offset(center.x, 4f)); press()
                    moveTo(Offset(center.x, height.toFloat() - 4f), delayMillis = 64); release()
                }
                waitForIdle()
                onNodeWithTag("cloud-file-long-80").assertIsDisplayed()
                capture("desktop-scrollbar-bottom")
                onNodeWithTag("cloud-file-long-80").assertIsDisplayed().performMouseInput { click() }
                waitUntil(timeoutMillis = 5_000) { state.selection?.itemId == "long-80" }
                assertEquals("long-80", state.selection!!.itemId)
                onNodeWithTag("cloud-search").performTextInput("Folder"); assertNull(state.selection)
                onNodeWithTag("cloud-file-folder").assertExists()
                capture("desktop-browser")
                onNodeWithTag("cloud-new-folder").performClick()
                onNodeWithTag("cloud-folder-save").assertIsNotEnabled()
                onNodeWithTag("cloud-folder-name").performTextInput("New folder")
                onNodeWithTag("cloud-folder-save").performClick()
                waitUntil(timeoutMillis = 10_000) { f.createCalls == 1 && !state.busy }
                assertTrue(runBlocking { f.vault.getProviderConnections().pendingCloudFolders.isEmpty() })
            }
        } finally { app.providers.lock(); scope.cancel(); runBlocking { f.close() } }
    }

    @Test fun fiveLanguagesAndLargeFontKeepAccountErrorsBusyCancelAndReviewReachable() {
        val f = CloudWorkspaceFixture(); val scope = CoroutineScope(Dispatchers.Default + SupervisorJob()); val state = f.state(scope)
        val locale = Locale.getDefault(); var language by mutableStateOf(VaultLanguage.ENGLISH); var focused by mutableStateOf(true)
        f.configured = false
        try {
            runBlocking { f.prepare() }; state.show()
            runDesktopComposeUiTest(width = 760, height = 1000) {
                setContent {
                    val base = LocalWindowInfo.current
                    val window = remember(base) { object : WindowInfo by base { override val isWindowFocused get() = focused } }
                    CompositionLocalProvider(LocalWindowInfo provides window, LocalAppResumed provides focused, LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { CloudWorkspaceScreen(state, reduceAnimations = true) } }
                    }
                }
                waitUntil(timeoutMillis = 10_000) { !state.busy && state.accounts.isNotEmpty() }
                for (lang in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
                    runOnIdle { language = lang }
                    onNodeWithTag("cloud-sign-in-ONEDRIVE").assertIsNotEnabled()
                    onNodeWithTag("cloud-account-${f.account.identity}").performScrollTo().assertIsDisplayed()
                }
                runOnIdle { language = VaultLanguage.ENGLISH }
                onNodeWithTag("cloud-account-${f.account.identity}").performClick()
                waitUntil(timeoutMillis = 10_000) { state.folder != null && !state.busy }
                val searchBounds = onNodeWithTag("cloud-search").fetchSemanticsNode().boundsInRoot
                val refreshBounds = onNodeWithTag("cloud-refresh").fetchSemanticsNode().boundsInRoot
                onNodeWithTag("cloud-new-folder").performClick(); onNodeWithTag("cloud-folder-name").performTextInput("Unknown")
                runOnIdle { f.createRelease = CompletableDeferred() }
                onNodeWithTag("cloud-folder-save").performClick()
                waitUntil(timeoutMillis = 10_000) { f.createCalls == 1 }
                onNodeWithTag("cloud-new-folder").assertIsNotEnabled()
                onNodeWithTag("cloud-refresh").assertDoesNotExist()
                assertEquals(searchBounds, onNodeWithTag("cloud-search").fetchSemanticsNode().boundsInRoot)
                assertEquals(refreshBounds, onNodeWithTag("cloud-cancel").fetchSemanticsNode().boundsInRoot)
                onNodeWithTag("cloud-cancel").assertIsDisplayed().performClick()
                runOnIdle { f.createRelease!!.complete(Unit) }
                waitUntil(timeoutMillis = 10_000) { f.rows.any { it.name == "Unknown" } }
                onNodeWithTag("cloud-inspect-folder").performClick()
                waitUntil(timeoutMillis = 10_000) { state.folderReview != null && !state.busy }
                capture("large-font-folder-review")
                onNodeWithTag("cloud-acknowledge-folder").performClick()
                waitUntil(timeoutMillis = 10_000) { state.pendingHere == null && !state.busy }
                onNodeWithTag("cloud-file-database").performMouseInput { doubleClick() }
                onNodeWithTag("cloud-unlock-password").performTextInput("synthetic secret")
                runOnIdle { focused = false }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("cloud-unlock-password").fetchSemanticsNodes().isEmpty() }
                assertTrue(state.entries.isEmpty())
                runOnIdle { focused = true }
                waitUntil(timeoutMillis = 10_000) { !state.busy && state.entries.isNotEmpty() }
                onNodeWithTag("cloud-unlock-password").assertDoesNotExist()
                assertEquals(0, f.readCalls)
            }
        } finally { Locale.setDefault(locale); state.lock(); scope.cancel(); runBlocking { f.close() } }
    }

    private fun ComposeUiTest.capture(name: String) {
        val roots = onAllNodes(isRoot()).fetchSemanticsNodes().size
        val pixels = onAllNodes(isRoot())[roots - 1].captureToImage().toPixelMap()
        val image = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) image.setRGB(x, y, pixels[x,y].toArgb())
        val cwd = File(".").canonicalFile
        val project = if (File(cwd, "composeApp").isDirectory) cwd else cwd.parentFile
        val path = File(project, "docs/design/20261119-complete-pc/cloud/runtime-$name.png")
        path.parentFile.mkdirs(); ImageIO.write(image, "png", path)
    }
}
