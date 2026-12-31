package com.monicapass.kmp.ui

import androidx.compose.ui.unit.dp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.secondary.LocalSteamGuardScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.*

/** Actual page actions plus encrypted file/cold-reader assertions; all accounts are synthetic. */
@OptIn(ExperimentalTestApi::class)
class LocalSteamPageInteractionTest {
    @Test fun detailExportShowsResultInPlaceAndCancelOrFailureDoesNotMutateVault() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            val state = content(f)
            openDetail(f)
            val before = f.file.readBytes()
            onNodeWithTag("steam_detail_export").performClick()
            onNodeWithTag("steam_export_warning").assertExists()
            onNodeWithTag("steam_export_cancel").performClick()
            assertEquals(0, f.gateway.calls)
            assertTrue(f.gateway.exported.isEmpty())
            onNodeWithTag("steam_exchange_result").assertDoesNotExist()

            export()
            await("steam_exchange_result")
            onNodeWithText("Data exported successfully").assertExists()
            onNodeWithTag("steam_detail_page").assertExists()
            onNodeWithTag("steam_list_page").assertDoesNotExist()
            assertEquals(1, f.gateway.exported.size)
            val parsed = SteamMaFileParser.parse(f.gateway.exported.single(), "synthetic.maFile")
            assertEquals(STEAM_ID, parsed.steamId)
            assertEquals(SECRET, parsed.sharedSecretBase64)
            capture("steam_exchange_result", "detail-export-success")
            onNodeWithTag("steam_exchange_dismiss").performClick()
            onNodeWithTag("steam_detail_page").assertExists()

            f.gateway.mode = SaveMode.FAIL
            export()
            await("steam_exchange_result")
            onNodeWithText("Export failed").assertExists()
            onNodeWithText("Synthetic export failure").assertExists()
            onNodeWithTag("steam_detail_page").assertExists()
            capture("steam_exchange_result", "detail-export-failure")
            onNodeWithTag("steam_exchange_dismiss").performClick()

            f.gateway.mode = SaveMode.CANCEL
            export()
            waitUntil(timeoutMillis = 30_000) { !state.value!!.exchangeBusy }
            onNodeWithTag("steam_exchange_result").assertDoesNotExist()
            onNodeWithTag("steam_detail_page").assertExists()
            assertEquals(3, f.gateway.calls)
            assertEquals(1, f.gateway.exported.size)
            assertTrue(f.gateway.buffers.all { bytes -> bytes.all { it == 0.toByte() } })
            assertContentEquals(before, f.file.readBytes())
        }
        assertEquals(listOf(f.initial), f.coldItems())
    }

    @Test fun remarkCancelReopensOriginalAndWriteFailureRetainsDraftUntilSuccessfulColdSave() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f); openDetail(f)
            val before = f.file.readBytes()
            onNodeWithTag("steam_edit_remark").performClick()
            onNodeWithTag("steam_remark_input").performTextReplacement("Discarded draft")
            onNodeWithTag("steam_remark_cancel").performClick()
            onNodeWithTag("steam_edit_remark").performClick()
            assertEquals(f.initial.title, onNodeWithTag("steam_remark_input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            assertContentEquals(before, f.file.readBytes())
            onNodeWithTag("steam_remark_input").performTextReplacement("Retained local remark")
            f.storage.failBefore = true
            onNodeWithTag("steam_remark_confirm").performClick()
            await("steam_remark_error")
            onNodeWithTag("steam_remark_dialog").assertExists()
            assertEquals("Retained local remark", onNodeWithTag("steam_remark_input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            assertContentEquals(before, f.file.readBytes())
            assertEquals(listOf(f.initial), f.coldItems())
            capture("steam_remark_dialog", "remark-failure-retains-draft")
            f.storage.failBefore = false
            onNodeWithTag("steam_remark_confirm").performClick()
            awaitGone("steam_remark_dialog")
            onNodeWithTag("steam_detail_page").assertExists()
            onNodeWithTag("steam_edit_remark").performClick()
            assertEquals("Retained local remark", onNodeWithTag("steam_remark_input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            onNodeWithTag("steam_remark_cancel").performClick()
        }
        val cold = f.coldItems().single()
        assertEquals("Retained local remark", cold.title)
        assertEquals(f.initial, cold.copy(title = f.initial.title, updatedAtEpochMillis = f.initial.updatedAtEpochMillis))
        assertEquals("PV9M4", generateVaultOtp(cold.authenticator!!, 59))
    }

    @Test fun detailHidesEmptyMenuWhileListSelectionRemainsFunctional() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f); await("authenticator_item_actions_${f.initial.id}")
            val before = f.file.readBytes()
            onNodeWithTag("authenticator_item_actions_${f.initial.id}").performClick()
            onNodeWithText("Select").performClick()
            onNodeWithTag("steam_selection_count").assertExists()
            onNodeWithTag("steam_selection_exit").performClick()
            openDetail(f)
            onNodeWithTag("authenticator_item_actions_${f.initial.id}").assertDoesNotExist()
            onNodeWithText("Select").assertDoesNotExist()
            capture("steam_detail_page", "detail-no-empty-actions")
            onNodeWithTag("steam_detail_back").performClick()
            await("authenticator_item_actions_${f.initial.id}")
            assertContentEquals(before, f.file.readBytes())
        }
    }

    @Test fun keyOnlyUiValidatesRetainsFailureAndRepeatsWithoutAnotherRecordOrWrite() = Fixture(empty = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            val state = content(f); await("steam_add")
            val before = f.file.readBytes()
            keyOnly()
            onNodeWithTag("steam_key_only_account").performTextInput("synthetic")
            onNodeWithTag("steam_key_only_secret").performTextInput("short")
            onNodeWithTag("steam_key_only_save").assertIsNotEnabled()
            onNodeWithTag("steam_key_only_cancel").performClick()
            assertContentEquals(before, f.file.readBytes())
            keyOnly()
            assertEquals("", onNodeWithTag("steam_key_only_account").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            fillKeyOnly()
            f.storage.failBefore = true
            onNodeWithTag("steam_key_only_save").performClick()
            await("steam_key_only_error")
            onNodeWithTag("steam_key_only_account").assertTextContains("synthetic")
            onNodeWithTag("steam_key_only_remark").assertTextContains("Code only")
            // A successful retry without retyping also proves the masked secret remains available.
            assertContentEquals(before, f.file.readBytes())
            assertTrue(f.coldItems().isEmpty())
            capture("steam_key_only_dialog", "key-only-failure-retains-input")
            f.storage.failBefore = false
            onNodeWithTag("steam_key_only_save").performClick()
            awaitGone("steam_key_only_dialog")
            val saved = state.value!!.secureItems.single()
            assertEquals(LOCAL_ID, saved.authenticator!!.steamId)
            val committedBytes = f.file.readBytes(); val writes = f.storage.writes
            keyOnly(); fillKeyOnly()
            onNodeWithTag("steam_key_only_save").performClick()
            awaitGone("steam_key_only_dialog")
            assertEquals(listOf(saved), state.value!!.secureItems)
            assertEquals(listOf(saved), f.coldItems())
            assertEquals(writes, f.storage.writes)
            assertContentEquals(committedBytes, f.file.readBytes())
            assertEquals("PV9M4", generateVaultOtp(f.coldItems().single().authenticator!!, 59))
        }
    }

    @Test fun detailAndBackRenderOnlyCurrentPageWithDesktopTranslation() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f, motionColors = true); await("authenticator_card_${f.initial.id}")
            mainClock.autoAdvance = false
            onNodeWithTag("authenticator_card_${f.initial.id}").performClick()
            assertMotion("steam_detail_page", "steam_list_page", "list-to-detail")
            onNodeWithTag("steam_detail_back").performClick()
            assertMotion("steam_list_page", "steam_detail_page", "detail-to-list")
        }
    }

    @Test fun reducedMotionShowsCurrentDetailAtFullSizeOnItsFirstFrame() = Fixture(reducedMotion = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(f, motionColors = true); await("authenticator_card_${f.initial.id}")
            mainClock.autoAdvance = false
            onNodeWithTag("authenticator_card_${f.initial.id}").performClick()
            mainClock.advanceTimeByFrame(); waitForIdle()
            onNodeWithTag("steam_list_page").assertDoesNotExist()
            val bounds = onNodeWithTag("steam_detail_page").fetchSemanticsNode().boundsInRoot
            assertTrue(abs(bounds.width - 440f) < .1f)
            assertTrue(pageRed() > .98f)
        }
    }

    private fun ComposeUiTest.assertMotion(current: String, previous: String, label: String) {
        mainClock.advanceTimeByFrame(); waitForIdle()
        onNodeWithTag(previous).assertDoesNotExist()
        val firstBounds = onNodeWithTag(current).getUnclippedBoundsInRoot()
        val firstRed = pageRed()
        assertEquals(440.dp, firstBounds.right - firstBounds.left)
        assertTrue(firstBounds.top > 0.dp && firstBounds.top <= 7.dp, "Desktop page starts with a short vertical offset")
        assertTrue(firstRed > .98f, "Desktop pages remain opaque during navigation")
        mainClock.advanceTimeBy(48); waitForIdle()
        val middleBounds = onNodeWithTag(current).getUnclippedBoundsInRoot()
        val middleRed = pageRed()
        assertTrue(middleBounds.top < firstBounds.top && middleBounds.top > 0.dp, "Actual page geometry must have an intermediate offset")
        assertTrue(middleRed > .98f)
        onNodeWithTag(previous).assertDoesNotExist()
        capture("steam_motion_host", "$label-intermediate")
        mainClock.advanceTimeBy(1000); waitForIdle()
        assertTrue(abs(onNodeWithTag(current).fetchSemanticsNode().boundsInRoot.width - 440f) < .1f)
        assertEquals(0.dp, onNodeWithTag(current).getUnclippedBoundsInRoot().top)
        assertTrue(pageRed() > .98f)
    }

    // Sample the page gutter: detail content may extend to this height as parity cards are added.
    private fun ComposeUiTest.pageRed() = onNodeWithTag("steam_motion_host").captureToImage().toPixelMap()[4, 1000].red
    private fun ComposeUiTest.export() { onNodeWithTag("steam_detail_export").performClick(); onNodeWithTag("steam_export_confirm").performClick() }
    private fun ComposeUiTest.openDetail(f: Fixture) { await("authenticator_card_${f.initial.id}"); onNodeWithTag("authenticator_card_${f.initial.id}").performClick(); await("steam_detail_page") }
    private fun ComposeUiTest.keyOnly() { onNodeWithTag("steam_add").performClick(); onNodeWithTag("steam_choose_key_only").performClick(); await("steam_key_only_dialog") }
    private fun ComposeUiTest.fillKeyOnly() {
        onNodeWithTag("steam_key_only_remark").performTextReplacement("Code only")
        onNodeWithTag("steam_key_only_account").performTextReplacement("synthetic")
        onNodeWithTag("steam_key_only_secret").performTextReplacement(SECRET)
    }
    private fun ComposeUiTest.await(tag: String) = waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitGone(tag: String) = waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    private fun ComposeUiTest.content(f: Fixture, motionColors: Boolean = false): State<VaultAppState?> {
        val published = mutableStateOf<VaultAppState?>(null)
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(f.service, scope, System::currentTimeMillis, fileGateway = f.gateway) }
            SideEffect { published.value = state }
            LaunchedEffect(Unit) { state.initialize() }
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
            MaterialTheme(colorScheme = if (motionColors) lightColorScheme(background = Color.Red, surface = Color.Red) else lightColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color.Black).testTag("steam_motion_host")) {
                    if (state.isUnlocked) LocalSteamGuardScreen(state)
                }
            }
        }
        return published
    }
    private fun ComposeUiTest.capture(tag: String, checkpoint: String) {
        val node = onNodeWithTag(tag, useUnmergedTree = true)
        val bitmap = node.captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir", "build/reports/ui-evidence"), "local-steam-pages").apply { mkdirs() }
        val name = "$checkpoint-${System.nanoTime()}"
        ImageIO.write(image, "png", File(directory, "$name.png"))
        File(directory, "$name.txt").writeText("Compose raster test host; not a MuMu/native OS screenshot.\n" + node.printToString())
    }

    private class Fixture(empty: Boolean = false, reducedMotion: Boolean = false) : AutoCloseable {
        val directory = Files.createTempDirectory("monica-kmp-steam-page-").toFile()
        val file = File(directory, "vault.mkv")
        val storage = FaultStorage(JvmFileVaultStorage(file))
        val gateway = FileGateway()
        val service = service(storage)
        val initial: VaultSecureItem
        private val locale = Locale.getDefault()
        init {
            Locale.setDefault(Locale.US)
            initial = runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
                val parsed = SteamMaFileParser.parse(MAFILE.encodeToByteArray(), "synthetic.maFile")
                val item = if (empty) VaultSecureItem("unused", VaultSecureItemType.AUTHENTICATOR, "Unused") else {
                    val imported = service.upsertLocalSteamImport(parsed, emptyList(), service.sessionGeneration, 1_000)
                    service.saveSecureItem(imported.copy(notes = "Preserved synthetic notes", isFavorite = true, categoryId = "synthetic-local"), 2_000)
                    service.getSecureItems().single()
                }
                if (reducedMotion) service.saveUiPreferences(service.getUiPreferences().copy(reduceAnimations = true))
                service.lock()
                item
            }
        }
        fun coldItems(): List<VaultSecureItem> {
            val cold = service(JvmFileVaultStorage(file))
            return try { runBlocking { assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD)); cold.getSecureItems() } } finally { cold.close() }
        }
        private fun service(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO.limitedParallelism(1))
        override fun close() { service.close(); Locale.setDefault(locale); check(directory.name.startsWith("monica-kmp-steam-page-")); directory.deleteRecursively() }
    }
    private class FaultStorage(delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        @Volatile var failBefore = false
        var writes = 0
        override suspend fun intercept(commit: suspend () -> Unit) {
            check(!failBefore) { "Synthetic save failure" }
            writes++
            commit()
        }
    }
    private enum class SaveMode { SUCCESS, FAIL, CANCEL }
    private class FileGateway : ExchangeFileGateway {
        var mode = SaveMode.SUCCESS
        var calls = 0
        val exported = mutableListOf<ByteArray>()
        val buffers = mutableListOf<ByteArray>()
        override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = null
        override suspend fun save(request: ExchangeSaveRequest): String? {
            calls++; buffers.add(request.bytes)
            return when (mode) {
                SaveMode.SUCCESS -> { exported.add(request.bytes.copyOf()); "synthetic.maFile" }
                SaveMode.FAIL -> error("Synthetic export failure")
                SaveMode.CANCEL -> null
            }
        }
    }
    private companion object {
        const val PASSWORD = "Steam-Page-Synthetic!"
        const val SECRET = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
        const val STEAM_ID = "76561198000000000"
        const val LOCAL_ID = "monica-missing-steamid-edbd8d16a7cb0f85e79a2f18"
        const val MAFILE = """{"steamid":"76561198000000000","account_name":"synthetic","monica_display_name":"Synthetic Steam","shared_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","vendor_extension":{"preserve":"local"}}"""
    }
}
