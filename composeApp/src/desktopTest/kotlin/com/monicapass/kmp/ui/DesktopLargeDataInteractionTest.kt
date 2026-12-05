package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Large synthetic encrypted dataset; Compose scaling is distinct from native Windows DPI. */
@OptIn(ExperimentalTestApi::class)
class DesktopLargeDataInteractionTest {
    @Test fun twelveHundredEntriesRemainVirtualizedAndSearchableWhileWidthAndDensityChange() {
        val directory = Files.createTempDirectory("monica-desktop-large-data-").toFile()
        val service = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")),
            JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO.limitedParallelism(1))
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(MASTER))
                service.importPortableData(PortableVaultData(exportedAtEpochMillis = 1, entries = (0 until 1200).map { index ->
                    VaultEntry("large-$index", "Large synthetic %04d".format(index), "synthetic-$index", "synthetic-secret-$index", sortOrder = index)
                }), PortableImportMode.MERGE, 1)
                service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true,
                    language = "en", reduceAnimations = true))
                service.lock()
            }
            val before = File(directory, "vault.mkv").readBytes()
            runDesktopComposeUiTest(width = 1440, height = 1100) {
                val scale = mutableStateOf(1f)
                val width = mutableStateOf(1200)
                lateinit var state: VaultAppState
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { VaultAppState(service, scope, System::currentTimeMillis) }
                    LaunchedEffect(state) { state.initialize() }
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    val original = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(original.density * scale.value, original.fontScale)) {
                        MaterialTheme {
                            Box(Modifier.width(width.value.dp).fillMaxHeight()) {
                                if (state.isUnlocked) PasswordVaultScreen(state)
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && state.entries.size == 1200 }
                listOf(1f to 1200, 1.25f to 1050, 1.5f to 960, 2f to 700, 1f to 1200).forEach { (density, widthDp) ->
                    val start = System.nanoTime()
                    runOnIdle { scale.value = density; width.value = widthDp }
                    // LazyColumn has one count header before the 1200 unique project rows.
                    // Jump near the end through its real scroll semantics rather than
                    // exhaustively scanning all 1200 rows at every density change.
                    onNodeWithTag("password_list").performScrollToIndex(1198)
                    onNodeWithTag("password_list").performScrollToNode(hasText("Large synthetic 1198"))
                    onNodeWithText("Large synthetic 1198").assertIsDisplayed()
                    val rows = onAllNodes(hasText("Large synthetic", substring = true) and hasClickAction()).fetchSemanticsNodes().size
                    assertTrue(rows in 1..99, "Only viewport rows should be materialized; observed=$rows")
                    assertEquals(1200, state.entries.size)
                    println("SYNTHETIC_LARGE_LIST density=$density widthDp=$widthDp visibleRows=$rows elapsedMs=${(System.nanoTime() - start) / 1_000_000}")
                }
                runOnIdle { state.searchQuery = "1199" }
                waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Large synthetic 1199")).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Large synthetic 1199").assertIsDisplayed()
                onNodeWithText("Large synthetic 1198").assertDoesNotExist()
                assertContentEquals(before, File(directory, "vault.mkv").readBytes())
            }
        } finally {
            service.close()
            Locale.setDefault(locale)
            check(directory.name.startsWith("monica-desktop-large-data-"))
            directory.deleteRecursively()
        }
    }

    @Test fun changingPasswordRowsDoesNotAnalyzeTheVaultOnTheClickPath() {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val onDemandReports = AtomicInteger()
        val clock = {
            if (Thread.currentThread().stackTrace.any {
                    it.className == VaultAppState::class.java.name && it.methodName == "getPasswordSecurityReport"
                }) onDemandReports.incrementAndGet()
            System.currentTimeMillis()
        }
        try {
            runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(MASTER))
                service.importPortableData(PortableVaultData(exportedAtEpochMillis = 1, entries = (0 until 1200).map { index ->
                    VaultEntry("switch-$index", "Switch %04d".format(Locale.ROOT, index), "account-$index", "weak", sortOrder = index)
                }), PortableImportMode.MERGE, 1)
                service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 5, quickSetupCompleted = true,
                    language = "en", reduceAnimations = true))
                service.lock()
            }
            runDesktopComposeUiTest(width = 1440, height = 1050) {
                lateinit var state: VaultAppState
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { VaultAppState(service, scope, clock) }
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    MonicaResourceProvider(com.monicapass.kmp.presentation.VaultLanguage.ENGLISH) {
                        MonicaTheme { if (state.isUnlocked) PasswordVaultScreen(state) }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 1200 }
                val inList = hasAnyAncestor(hasTestTag("password_list"))
                val inDetail = hasAnyAncestor(hasTestTag("password_detail_list"))
                onNodeWithTag("password_list").assertIsDisplayed()
                val warnings = hasText("Security Analysis") and inDetail
                waitUntil(timeoutMillis = 10_000) { onAllNodes(warnings).fetchSemanticsNodes().isNotEmpty() }

                fun clickAndCheck(index: Int): Long {
                    val title = "Switch %04d".format(Locale.ROOT, index)
                    val start = System.nanoTime()
                    onNode(hasText(title) and hasClickAction() and inList).performMouseInput { click() }
                    runOnIdle { assertEquals("switch-$index", state.selectedEntryId, "Single click must not wait for a second click") }
                    onNode(hasText(title) and inDetail).assertIsDisplayed()
                    return (System.nanoTime() - start) / 1_000_000
                }

                clickAndCheck(1)
                clickAndCheck(0)
                val before = onDemandReports.get()
                val samples = List(12) { clickAndCheck((it + 1) % 2) }
                val repeatedReports = onDemandReports.get() - before
                println("PASSWORD_SWITCH samplesMs=$samples onDemandReports=$repeatedReports")
                assertEquals(0, repeatedReports, "Selection must not request a synchronous full-vault security report")
                onNode(warnings).assertExists()

                onNode(hasText("Switch 0001") and hasClickAction() and inList).performMouseInput {
                    advanceEventTime(500)
                    doubleClick()
                }
                runOnIdle {
                    assertEquals("switch-1", state.selectedEntryId)
                    assertTrue(state.isAddDialogOpen, "Double-click must still open the selected row for editing")
                }
                onNodeWithTag("password_detail_list").assertDoesNotExist()
            }
        } finally { service.close() }
    }

    private companion object { const val MASTER = "Synthetic-Large-Desktop-Master!" }
}
