package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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
class CloudLibraryInteractionTest {
    @Test fun attachRememberPasswordSavedRowAndRefreshReachRealOriginalNativeDatabase() {
        val f = CloudWorkspaceFixture(); val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val app = VaultAppState(f.vault, scope, { 1000 }, backupPayloadStore = f.payloads, cloudGateway = f.gateway)
        val parent = app.providers; val state = parent.cloud
        try {
            runBlocking { f.prepare(); f.prepareNative(); parent.hydrate() }; parent.show()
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
                waitUntil(timeoutMillis = 10_000) { state.entries.isNotEmpty() && !state.busy }
                onNodeWithTag("cloud-file-database").performMouseInput { doubleClick() }
                onNodeWithTag("cloud-library-name").performTextReplacement("Personal")
                onNodeWithTag("cloud-library-description").performTextInput("Synthetic cloud library")
                onNodeWithTag("cloud-unlock-password").performTextInput("synthetic-native-master")
                onNodeWithTag("cloud-remember-password").performScrollTo().performClick()
                onNodeWithTag("cloud-keep-key-copy").assertIsNotEnabled()
                capture("library-attach-runtime")
                onNodeWithTag("cloud-unlock-confirm").performClick()
                waitUntil(timeoutMillis = 20_000) { parent.page == ProviderPage.KEEPASS && !state.busy && parent.keepassWorkspace != null }
                assertEquals("Personal", parent.activeName)
                val saved = runBlocking { f.vault.getProviderConnections().cloudLibraries.single() }
                assertEquals("synthetic-native-master", saved.password); assertEquals("Synthetic cloud library", saved.description)
                onNodeWithText("synthetic-native-master").assertDoesNotExist()
                val reads = f.readCalls
                onNodeWithTag("provider-reload").performClick()
                waitUntil(timeoutMillis = 20_000) { f.readCalls > reads && parent.keepassWorkspace != null && !state.busy }
                assertEquals("Personal", parent.activeName)
                runOnIdle { parent.home() }
                onNodeWithText("Personal").performScrollTo().performMouseInput { click() }
                waitUntil(timeoutMillis = 20_000) { parent.page == ProviderPage.KEEPASS && parent.keepassWorkspace != null && !state.busy }
                assertNull(state.problem)
                runOnIdle { parent.home(); state.showForgetLibrary(f.file.key) }
                waitUntil(timeoutMillis = 10_000) { state.forgettingLibrary != null && !state.busy }
                onNodeWithTag("cloud-forget-confirm").performClick()
                waitUntil(timeoutMillis = 10_000) { state.libraries.isEmpty() && !state.busy }
                assertTrue(runBlocking { f.vault.getProviderConnections().cloudLibraries.isEmpty() })
                assertEquals(2, f.rows.size); assertEquals(0, f.createCalls)
            }
        } finally { parent.lock(); scope.cancel(); runBlocking { f.close() } }
    }

    @Test fun fiveLanguageLargeFontSettingsKeepRememberedSecretHiddenAndBlurRevokesEditor() {
        val f = CloudWorkspaceFixture(); val scope = CoroutineScope(Dispatchers.Default + SupervisorJob()); val state = f.state(scope)
        val locale = Locale.getDefault(); var language by mutableStateOf(VaultLanguage.ENGLISH); var focused by mutableStateOf(true)
        try {
            runBlocking { f.prepare(); f.prepareNative(); f.vault.saveCloudLibrary(SavedCloudLibrary(f.file.key, "Personal", password = "synthetic-native-master"), null, f.vault.sessionGeneration) }
            state.showLibrary(f.file.key, forceCredentials = true)
            runDesktopComposeUiTest(width = 760, height = 1000) {
                setContent {
                    val base = LocalWindowInfo.current
                    val window = remember(base) { object : WindowInfo by base { override val isWindowFocused get() = focused } }
                    CompositionLocalProvider(LocalWindowInfo provides window, LocalAppResumed provides focused, LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { CloudWorkspaceScreen(state, reduceAnimations = true) } }
                    }
                }
                waitUntil(timeoutMillis = 10_000) { state.savedOpening != null && !state.busy }
                for (lang in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
                    val changed = language != lang
                    runOnIdle { language = lang }
                    if (changed) {
                        // Language changes rebuild the page and revoke the previous editor.
                        waitUntil(timeoutMillis = 10_000) { state.savedOpening == null && !state.busy }
                        onNodeWithTag("cloud-unlock-password").assertDoesNotExist()
                        runOnIdle { state.showLibrary(f.file.key, forceCredentials = true) }
                        waitUntil(timeoutMillis = 10_000) { state.savedOpening != null && !state.busy }
                    }
                    onNodeWithTag("cloud-save-connection").performScrollTo().assertIsDisplayed().assertIsOn()
                    onNodeWithTag("cloud-remember-password").performScrollTo().assertIsDisplayed().assertIsOn()
                    onNodeWithTag("cloud-remember-password").performMouseInput { click() }
                    waitForIdle()
                    onNodeWithTag("cloud-remember-password").assertIsOff().performMouseInput { click() }
                    waitForIdle()
                    onNodeWithTag("cloud-remember-password").assertIsOn()
                    onNodeWithTag("cloud-keep-key-copy").performScrollTo().assertIsNotEnabled()
                    onNodeWithText("synthetic-native-master").assertDoesNotExist()
                    onNodeWithTag("cloud-unlock-confirm").assertIsEnabled()
                }
                capture("library-large-font-runtime")
                runOnIdle { focused = false }
                waitUntil(timeoutMillis = 10_000) { state.savedOpening == null }
                onNodeWithTag("cloud-unlock-password").assertDoesNotExist()
                runOnIdle { focused = true }
                waitUntil(timeoutMillis = 10_000) { !state.busy }
                onNodeWithTag("cloud-library-database").performScrollTo().assertIsDisplayed()
                assertEquals(0, f.readCalls)
                val expected = runBlocking { f.vault.getProviderConnections().cloudLibraries.single() }
                assertEquals("synthetic-native-master", expected.password)
            }
        } finally { Locale.setDefault(locale); state.lock(); scope.cancel(); runBlocking { f.close() } }
    }

    private fun ComposeUiTest.capture(name: String) {
        val roots = onAllNodes(isRoot()).fetchSemanticsNodes().size
        val pixels = onAllNodes(isRoot())[roots - 1].captureToImage().toPixelMap()
        val image = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) image.setRGB(x, y, pixels[x,y].toArgb())
        val cwd = File(".").canonicalFile
        val project = if (File(cwd,"composeApp").isDirectory) cwd else cwd.parentFile
        val path = File(project, "docs/design/20261119-complete-pc/cloud/runtime-$name.png")
        path.parentFile.mkdirs(); ImageIO.write(image,"png",path)
    }
}
