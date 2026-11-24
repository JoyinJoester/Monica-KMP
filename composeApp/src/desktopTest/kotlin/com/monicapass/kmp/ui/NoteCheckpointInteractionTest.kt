package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.secondary.NoteEditor
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NoteCheckpointInteractionTest {
    @Test fun continuousTypingCheckpointsBeforeTheUserPausesAndLeavesTheSavedNoteUnchanged() = fixture { f ->
        mainClock.autoAdvance = false
        repeat(8) { index ->
            onNode(hasSetTextAction() and hasText(f.text)).performTextReplacement("continuous-$index")
            f.text = "continuous-$index"
            mainClock.advanceTimeBy(500)
        }
        waitUntil(timeoutMillis = 10_000) { runBlocking { f.vault.getNoteDrafts().isNotEmpty() } }
        f.cold { cold ->
            assertEquals("original", cold.getSecureItems().single().note!!.content)
            assertTrue(cold.getNoteDrafts().single().item.note!!.content.startsWith("continuous-"))
        }
    }

    @Test fun focusLossImmediatelyCheckpointsInputBeforeThePeriodicDeadlineAndColdRestoresIt() = fixture { f ->
        mainClock.autoAdvance = false
        onNode(hasSetTextAction() and hasText("original")).performTextReplacement("background draft")
        runOnIdle { f.focused.value = false }
        mainClock.advanceTimeByFrame()
        waitUntil(timeoutMillis = 10_000) { runBlocking { f.vault.getNoteDrafts().any { it.item.note!!.content == "background draft" } } }
        f.cold { cold ->
            assertEquals("background draft", cold.getNoteDrafts().single().item.note!!.content)
            assertEquals("original", cold.getSecureItems().single().note!!.content)
        }
    }

    private fun fixture(block: ComposeUiTest.(Fixture) -> Unit) {
        val root = Files.createTempDirectory("monica-note-checkpoint-").toFile()
        val vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(10_000), workerContext = Dispatchers.IO)
        val original = VaultSecureItem("note", VaultSecureItemType.NOTE, "Synthetic note", note = VaultNoteData("original", isMarkdown = true))
        try {
            runBlocking { vault.create(MASTER); vault.saveSecureItem(original, 1) }
            val f = Fixture(root, vault)
            runDesktopComposeUiTest(width = 720, height = 950) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
                    state.desktopWorkspace.enabled = true
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    val platformWindow = LocalWindowInfo.current
                    val window = remember { object : WindowInfo by platformWindow { override val isWindowFocused get() = f.focused.value } }
                    CompositionLocalProvider(LocalWindowInfo provides window, LocalDesktopWorkspace provides state.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                            Surface(Modifier.fillMaxSize()) { if (state.isUnlocked) NoteEditor(original, true, state, createId = { "unused" },
                                onBack = {}, onSave = {}, onSaveAndStay = {}, modifier = Modifier) }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction() and hasText("original")).fetchSemanticsNodes().isNotEmpty() }
                block(f)
            }
        } finally { vault.close(); check(root.name.startsWith("monica-note-checkpoint-")); root.deleteRecursively() }
    }
    private class Fixture(val root: File, val vault: SecureVaultService) {
        val focused = mutableStateOf(true)
        var text = "original"
        fun cold(block: suspend (SecureVaultService) -> Unit) = runBlocking {
            val cold = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(10_000))
            try { assertEquals(VaultOpenResult.Success, cold.unlock(MASTER)); block(cold) } finally { cold.close() }
        }
    }
    companion object { const val MASTER = "Synthetic note checkpoint master" }
}
