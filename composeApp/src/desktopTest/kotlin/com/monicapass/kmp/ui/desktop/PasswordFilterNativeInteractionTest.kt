package com.monicapass.kmp.ui.desktop

import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class PasswordFilterNativeInteractionTest {
    @Test fun nativeMenuCreatesRenamesMovesAndTrashesRealKeePassFolder() {
        val path = Files.createTempDirectory("filter-menu-kdbx-").resolve("synthetic.kdbx")
        val source = JvmLocalKeePassSource(path.toString())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String): KeePassSource { check(location == path.toString()); return source }
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("Synthetic", path.toString(), source)
        }
        val app = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway)
        val p = app.providers
        try {
            runBlocking {
                val native = JvmNativeKeePassSession(source)
                try {
                    val ws = native.create("Synthetic", KdbxCredentials("synthetic-native"))
                    native.createGroup(ws.rootGroupId, "Destination")
                } finally { native.lock() }
                vault.create("synthetic-master"); p.hydrate()
                p.chooseKeePass(false, "Synthetic", "synthetic-native")
                withTimeout(30_000) { while (p.busy) delay(5) }
                assertNull(p.problem)
                app.selectPasswordDatabase(p.loginSources().single().sourceKey, PasswordSourceFilter.KEEPASS)
            }
            runDesktopComposeUiTest(width = 1100, height = 850) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    PasswordFilterMenu(app, rememberNativePasswordIndex(app), true, 420.dp) {}
                } } }
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_${p.keepassWorkspace!!.rootGroupId}").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("filter_new_category").assertIsDisplayed().performClick()
                onNodeWithTag("filter_native_name").performTextInput("Created")
                onNodeWithTag("filter_native_save").performClick()
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.name == "Created" } }
                assertNull(p.problem)
                val id = p.keepassWorkspace!!.groups.single { it.name == "Created" }.id
                onNodeWithTag("filter_edit").assertIsDisplayed().performClick()
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_$id").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("filter_native_folder_$id").performScrollTo().performClick()
                onNodeWithTag("filter_native_name").performTextReplacement("Renamed")
                onNodeWithTag("filter_native_save").performClick()
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.id == id && it.name == "Renamed" } }
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_$id").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("filter_native_folder_$id").performScrollTo().performClick()
                onNodeWithText("Move Folder").performScrollTo().performClick()
                onNode(hasText("Synthetic / Destination") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
                onNodeWithTag("filter_native_save").performClick()
                val destination = p.keepassWorkspace!!.groups.single { it.name == "Destination" }.id
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.id == id && it.parentId == destination } }
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_$id").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("filter_native_folder_$id").performScrollTo().performClick()
                onNodeWithTag("filter_native_delete").performClick()
                onNodeWithTag("filter_native_save").performClick()
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.id == id && it.recycled } }
                assertNull(p.problem)
            }
            runBlocking {
                val native = JvmNativeKeePassSession(source)
                try {
                    val ws = native.open(KdbxCredentials("synthetic-native"))
                    assertTrue(ws.groups.any { it.name == "Renamed" && it.recycled })
                    assertTrue(ws.groups.any { it.name == "Destination" && !it.recycled })
                } finally { native.lock() }
            }
        } finally { p.lock(); scope.cancel(); vault.close() }
    }
}
