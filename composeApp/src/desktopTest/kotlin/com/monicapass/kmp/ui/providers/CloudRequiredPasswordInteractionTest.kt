package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.platform.LocalAppResumed
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.*

@OptIn(ExperimentalTestApi::class, ExperimentalEncodingApi::class)
class CloudRequiredPasswordInteractionTest {
    @Test fun rememberedKeyDoesNotReplaceRequiredPasswordAndMouseOpenReadsOnlyAfterPassword() {
        val f = CloudWorkspaceFixture()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val state = f.state(scope)
        val key = ByteArray(32) { 7 }
        try {
            runBlocking {
                f.prepare(); f.prepareNative(key)
                f.vault.saveCloudLibrary(SavedCloudLibrary(f.file.key, "Composite", keyFileBase64 = Base64.encode(key), keyFileRequired = true), null, f.vault.sessionGeneration)
            }
            state.showLibrary(f.file.key, forceCredentials = true)
            runDesktopComposeUiTest(width = 900, height = 1000) {
                setContent {
                    val base = LocalWindowInfo.current
                    val window = remember(base) { object : WindowInfo by base { override val isWindowFocused = true } }
                    CompositionLocalProvider(LocalWindowInfo provides window, LocalAppResumed provides true) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { CloudWorkspaceScreen(state, reduceAnimations = true) } }
                    }
                }
                waitUntil(timeoutMillis = 10_000) {
                    state.savedOpening != null && !state.busy &&
                        onAllNodesWithTag("cloud-unlock-confirm").fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue(state.savedOpening!!.needsPassword)
                assertFalse(state.savedOpening!!.needsKeyFile)
                onNodeWithTag("cloud-unlock-confirm").assertIsNotEnabled()
                assertEquals(0, f.readCalls)
                runOnIdle { state.unlockSaved(state.savedOpening!!, "") }
                waitForIdle()
                assertFalse(state.busy); assertNotNull(state.savedOpening); assertEquals(0, f.readCalls)
                onNodeWithTag("cloud-unlock-password").performTextInput("synthetic-native-master")
                onNodeWithTag("cloud-unlock-confirm").assertIsEnabled().performMouseInput { click() }
                waitUntil(timeoutMillis = 20_000) { state.savedOpening == null && !state.busy }
                assertNull(state.problem); assertTrue(f.readCalls > 0)
            }
        } finally { key.fill(0); state.lock(); scope.cancel(); runBlocking { f.close() } }
    }
}
