package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.navigation.VaultShellDialogs
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen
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
import kotlin.math.roundToInt
import kotlin.test.*

/** Real Compose pointer delivery and production encrypted storage; only synthetic records. */
@OptIn(ExperimentalTestApi::class)
class MigrationAuthenticatorGestureInteractionTest {
    @Test fun draggedTileKeepsRoundedCornersInBothThemes() = Fixture(tile = true).use { fixture ->
        for (dark in listOf(false, true)) {
            runDesktopComposeUiTest(width = 440, height = 760) {
                content(fixture, dark = dark)
                await(hasTestTag("authenticator_card_a"))
                dragFirstOntoSecond()
                mainClock.advanceTimeBy(500)
                waitForIdle()
                val tile = onNodeWithTag("authenticator_card_a").fetchSemanticsNode().boundsInRoot
                val pixels = capture(if (dark) "drag-dark" else "drag-light").toPixelMap()
                val background = pixels[pixels.width - 8, tile.center.y.roundToInt()].luminance()
                // At 18 dp radius these samples lie outside the card, in the soft shadow only.
                for (top in listOf(true, false)) {
                    val edge = if (top) tile.top.roundToInt() else tile.bottom.roundToInt() - 1
                    val inset = if (top) 1 else -1
                    val shadow = pixels[tile.center.x.roundToInt(), edge - inset].luminance()
                    for (x in listOf(tile.left.roundToInt() + 3, tile.right.roundToInt() - 4)) {
                        val corner = pixels[x, edge + 3 * inset].luminance()
                        assertTrue(corner in (shadow - .001f)..(background + .001f),
                            "Unexpected corner fill at x=$x, edge=$edge: $corner, shadow=$shadow, background=$background")
                    }
                }
                cancelMouseGesture()
            }
        }
    }

    @Test fun steamSwipeFramesThresholdAndRealPointerCancellationDoNotWriteOrSelect() = Fixture(steam = true).use { fixture ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture)
            await(hasTestTag("swipe_foreground_a"))
            val bytes = fixture.file.readBytes()
            val resting = foregroundLeft("a")
            mainClock.autoAdvance = false
            startSwipe("a", fraction = .5f)
            mainClock.advanceTimeBy(16)
            assertTrue(foregroundLeft("a") > resting + 25f, "Actual foreground must translate before release")
            onNodeWithTag("swipe_action_a", useUnmergedTree = true).assertExists()
            capture("swipe-intermediate")
            onNodeWithTag("authenticator_selection_count").assertDoesNotExist()
            cancelActiveGesture()
            mainClock.advanceTimeBy(2_000)
            assertNear(resting, foregroundLeft("a"))
            onNodeWithTag("authenticator_selection_count").assertDoesNotExist()
            assertContentEquals(bytes, fixture.file.readBytes())

            startSwipe("a", fraction = .15f)
            onRoot().performTouchInput { up() }
            mainClock.advanceTimeBy(2_000)
            onNodeWithTag("authenticator_selection_count").assertDoesNotExist()
            assertNear(resting, foregroundLeft("a"))

            startSwipe("a", fraction = .5f)
            onRoot().performTouchInput { up() }
            mainClock.advanceTimeBy(16)
            assertTrue(foregroundLeft("a") > resting + 5f, "Released swipe must animate rather than jump")
            onNodeWithTag("authenticator_selection_count").assertDoesNotExist()
            mainClock.advanceTimeBy(2_000)
            onNodeWithTag("authenticator_select_a", useUnmergedTree = true).assertIsOn()
            assertNear(resting, foregroundLeft("a"))
            assertContentEquals(bytes, fixture.file.readBytes())
        }
        assertEquals(listOf("a", "b", "c"), fixture.coldOrder())
    }

    @Test fun authenticatorExitsSelectionAndHidesBatchActionsWhenAllAreDeselected() = Fixture().use { fixture ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture)
            await(hasTestTag("authenticator_card_a"))
            val bytes = fixture.file.readBytes()
            selectFromMenu("a")
            selectFromMenu("b")
            onNodeWithTag("authenticator_select_a", useUnmergedTree = true).assertIsOn()
            onNodeWithTag("authenticator_select_b", useUnmergedTree = true).assertIsOn()
            onNodeWithTag("authenticator_selection_all").performClick()
            onNodeWithTag("authenticator_select_c", useUnmergedTree = true).assertIsOn()
            onNodeWithTag("authenticator_selection_count").assertTextEquals("3 items selected")
            onNodeWithTag("authenticator_selection_all").performClick()
            onNodeWithTag("authenticator_selection_count").assertDoesNotExist()
            for (action in listOf("favorite", "move", "delete")) {
                onNodeWithTag("authenticator_selection_$action").assertDoesNotExist()
            }
            onNodeWithTag("authenticator_item_actions_a").assertExists()
            assertContentEquals(bytes, fixture.file.readBytes())
        }
    }

    @Test fun contextDeleteShowsExistingConfirmationAndCancelPreservesCardAndFile() = Fixture().use { fixture ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture)
            await(hasTestTag("authenticator_card_a"))
            val bytes = fixture.file.readBytes()
            onNodeWithTag("authenticator_card_a").performMouseInput { click(button = MouseButton.Secondary) }
            onNode(hasText("Delete") and hasAnyAncestor(isPopup())).performClick()
            onNodeWithText("Delete Authenticator").assertIsDisplayed()
            onNodeWithText("Cancel").performClick()
            assertContentEquals(bytes, fixture.file.readBytes())
            onNodeWithTag("authenticator_item_actions_a").assertExists()
        }
        assertEquals(listOf("a", "b", "c"), fixture.coldOrder())
    }

    @Test fun steamKeepsNonemptySelectionRuleAndNeverEnablesLeftSwipeDelete() = Fixture(steam = true).use { fixture ->
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture)
            await(hasTestTag("swipe_foreground_a"))
            val bytes = fixture.file.readBytes()
            swipeAndSettle("a", left = true)
            onNodeWithText("Delete Authenticator").assertDoesNotExist()
            onNodeWithTag("steam_selection_count").assertDoesNotExist()
            swipeAndSettle("a")
            onNodeWithTag("steam_selection_count").assertExists()
            swipeAndSettle("a")
            onNodeWithTag("steam_selection_count").assertDoesNotExist()
            assertContentEquals(bytes, fixture.file.readBytes())
        }
    }

    @Test fun gridDragCancelAndWriteFailureRestoreOrderThenSuccessfulReleaseSurvivesColdRead() = Fixture().use { fixture ->
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture) { state = it }
            await(hasTestTag("authenticator_card_a"))
            val bytes = fixture.file.readBytes()
            dragFirstOntoSecond()
            assertVisualOrder(listOf("b", "a", "c"))
            assertEquals(listOf("a", "b", "c"), stateOrder(state))
            assertContentEquals(bytes, fixture.file.readBytes())
            cancelMouseGesture()
            assertVisualOrder(listOf("a", "b", "c"))
            assertContentEquals(bytes, fixture.file.readBytes())

            fixture.storage.failBeforeWrite = true
            dragFirstOntoSecond()
            onRoot().performMouseInput { release() }
            await(hasText(FAILURE))
            assertContentEquals(bytes, fixture.file.readBytes())
            assertEquals(listOf("a", "b", "c"), stateOrder(state))
            onNodeWithText("OK").performClick()
            assertVisualOrder(listOf("a", "b", "c"))
            fixture.storage.failBeforeWrite = false
            dragFirstOntoSecond()
            onRoot().performMouseInput { release() }
            waitUntil(timeoutMillis = 30_000) { stateOrder(state) == listOf("b", "a", "c") }
            assertVisualOrder(listOf("b", "a", "c"))
        }
        assertEquals(listOf("b", "a", "c"), fixture.coldOrder())
    }

    @Test fun gridHasNoSwipeAndReordersWithoutEnteringSelection() = Fixture(tile = true).use { fixture ->
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture) { state = it }
            await(hasTestTag("authenticator_grid"))
            val bytes = fixture.file.readBytes()
            onNodeWithTag("swipe_foreground_a", useUnmergedTree = true).assertDoesNotExist()
            dragFirstOntoSecond()
            onNodeWithTag("authenticator_selection_count").assertDoesNotExist()
            assertContentEquals(bytes, fixture.file.readBytes())
            cancelMouseGesture()
            assertVisualOrder(listOf("a", "b", "c"))
            assertContentEquals(bytes, fixture.file.readBytes())
            dragFirstOntoSecond()
            onRoot().performMouseInput { release() }
            waitUntil(timeoutMillis = 30_000) { stateOrder(state) == listOf("b", "a", "c") }
            assertVisualOrder(listOf("b", "a", "c"))
        }
        assertEquals(listOf("b", "a", "c"), fixture.coldOrder())
    }

    @Test fun backgroundAndSearchChangesInvalidateDragWithoutPersistingPreview() = Fixture().use { fixture ->
        lateinit var state: VaultAppState
        val resumed = mutableStateOf(true)
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture, resumed) { state = it }
            await(hasTestTag("authenticator_card_a"))
            val bytes = fixture.file.readBytes()
            dragFirstOntoSecond()
            runOnIdle { resumed.value = false }
            onRoot().performMouseInput { release() }
            runOnIdle { resumed.value = true }
            assertVisualOrder(listOf("a", "b", "c"))
            assertContentEquals(bytes, fixture.file.readBytes())
            dragFirstOntoSecond()
            runOnIdle { state.searchQuery = "Alpha" }
            onRoot().performMouseInput { release() }
            runOnIdle { state.searchQuery = "" }
            await(hasTestTag("authenticator_row_b"))
            assertVisualOrder(listOf("a", "b", "c"))
            assertContentEquals(bytes, fixture.file.readBytes())
        }
        assertEquals(listOf("a", "b", "c"), fixture.coldOrder())
    }

    @Test fun concurrentSourceUpdateAndLockRejectOutstandingDragPreview() = Fixture().use { fixture ->
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 440, height = 1100) {
            content(fixture) { state = it }
            await(hasTestTag("authenticator_card_a"))
            dragFirstOntoSecond()
            runOnIdle { state.toggleSecureItemFavorite("c") }
            waitUntil(timeoutMillis = 30_000) { state.secureItems.single { it.id == "c" }.isFavorite }
            val changedBytes = fixture.file.readBytes()
            onRoot().performMouseInput { release() }
            assertVisualOrder(listOf("a", "b", "c"))
            assertContentEquals(changedBytes, fixture.file.readBytes())
            dragFirstOntoSecond()
            runOnIdle { state.lock() }
            cancelMouseGesture()
            assertContentEquals(changedBytes, fixture.file.readBytes())
        }
        assertEquals(listOf("a", "b", "c"), fixture.coldOrder())
    }

    private fun ComposeUiTest.startSwipe(id: String, left: Boolean = false, fraction: Float = .5f) {
        val bounds = onNodeWithTag("swipe_container_$id", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val direction = if (left) -1f else 1f
        val start = Offset(bounds.left + bounds.width * (if (left) .8f else .2f), bounds.center.y)
        onRoot().performTouchInput {
            down(start)
            moveTo(start + Offset(32f * direction, 0f), 32)
            moveTo(start + Offset(bounds.width * fraction * direction, 0f), 120)
        }
        mainClock.advanceTimeBy(16)
    }
    private fun ComposeUiTest.swipeAndSettle(id: String, left: Boolean = false) {
        startSwipe(id, left); onRoot().performTouchInput { up() }; mainClock.advanceTimeBy(2_000); waitForIdle()
    }
    private fun ComposeUiTest.foregroundLeft(id: String) =
        onNodeWithTag("swipe_foreground_$id", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
    private fun assertNear(expected: Float, actual: Float) = assertTrue(abs(expected - actual) < 1f, "Expected $expected, actual $actual")
    private fun ComposeUiTest.selectFromMenu(id: String) {
        onNodeWithTag("authenticator_card_$id").performMouseInput { click(button = MouseButton.Secondary) }
        onNode(hasText("Select item") and hasAnyAncestor(isPopup())).performClick()
    }
    private fun ComposeUiTest.dragFirstOntoSecond() {
        val start = onNodeWithTag("authenticator_card_a", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val target = onNodeWithTag("authenticator_card_b", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val auto = mainClock.autoAdvance
        mainClock.autoAdvance = false
        try {
            onRoot().performMouseInput { moveTo(start); press(); moveBy(Offset(0f, 24f), delayMillis = 16) }
            repeat(3) { mainClock.advanceTimeByFrame(); waitForIdle() }
            onRoot().performMouseInput { moveTo(target, delayMillis = 64) }
            repeat(10) {
                mainClock.advanceTimeByFrame(); waitForIdle()
                onRoot().performMouseInput { moveTo(target + Offset(0f, if (it % 2 == 0) 2f else -2f), delayMillis = 8) }
            }
            assertVisualOrder(listOf("b", "a", "c"))
        } finally { mainClock.autoAdvance = auto }
    }
    @OptIn(InternalComposeUiApi::class)
    private fun ComposeUiTest.cancelMouseGesture() {
        runOnUiThread { (this as SkikoComposeUiTest).scene.cancelPointerInput() }
        onRoot().performMouseInput { release() }
        mainClock.advanceTimeBy(2_000); waitForIdle()
    }
    @OptIn(InternalComposeUiApi::class)
    private fun ComposeUiTest.cancelActiveGesture() {
        // CMP 1.8.2 enqueueCancel is empty: send cancellation to the actual production pointer input.
        val desktop = this as SkikoComposeUiTest
        runOnUiThread { desktop.scene.cancelPointerInput() }
        onRoot().performTouchInput { cancel() }
        mainClock.advanceTimeBy(2_000); waitForIdle()
    }
    private fun ComposeUiTest.assertVisualOrder(expected: List<String>) {
        val positions = expected.associateWith { id ->
            onNodeWithTag("authenticator_row_$id", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        }
        // While held, a tile follows the pointer a few pixels above or below the row.
        val remaining = expected.sortedBy { positions.getValue(it).top }.toMutableList()
        val actual = buildList {
            while (remaining.isNotEmpty()) {
                val rowCenter = positions.getValue(remaining.first()).center.y
                val row = remaining.takeWhile { positions.getValue(it).top < rowCenter }
                addAll(row.sortedBy { positions.getValue(it).left })
                remaining.removeAll(row)
            }
        }
        assertEquals(expected, actual)
    }
    private fun ComposeUiTest.capture(checkpoint: String): ImageBitmap {
        val root = onRoot(useUnmergedTree = true)
        val bitmap = root.captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir", "build/reports/ui-evidence"), "authenticator-gestures").apply { mkdirs() }
        val name = "$checkpoint-${System.nanoTime()}"
        ImageIO.write(image, "png", File(directory, "$name.png"))
        File(directory, "$name.txt").writeText("Compose raster test host, not native OS screenshot.\n" + root.printToString())
        return bitmap
    }
    private fun stateOrder(state: VaultAppState) = state.secureItems.sortedWith(compareBy<VaultSecureItem>({ it.sortOrder }, { it.title.lowercase() }, { it.id })).map { it.id }
    private fun ComposeUiTest.content(fixture: Fixture, resumed: State<Boolean> = mutableStateOf(true), dark: Boolean = false, publish: (VaultAppState) -> Unit = {}) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(fixture.service, scope, System::currentTimeMillis) }
            publish(state)
            LaunchedEffect(Unit) { state.initialize() }
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
            CompositionLocalProvider(LocalAppResumed provides resumed.value) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) { if (state.isUnlocked) {
                    Surface { if (fixture.steam) LocalSteamGuardScreen(state) else AuthenticatorVaultScreen(state) }
                    VaultShellDialogs(state)
                } }
            }
        }
    }
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) { onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private class Fixture(val steam: Boolean = false, tile: Boolean = false) : AutoCloseable {
        val directory = Files.createTempDirectory("monica-kmp-auth-gesture-").toFile()
        val file = File(directory, "vault.mkv")
        val storage = FaultFileStorage(JvmFileVaultStorage(file))
        val service = service(storage)
        private val oldLocale = Locale.getDefault()
        init {
            Locale.setDefault(Locale.US)
            runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
                listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma").forEachIndexed { index, (id, title) ->
                    service.saveSecureItem(VaultSecureItem(id, VaultSecureItemType.AUTHENTICATOR, title, sortOrder = index,
                        authenticator = VaultAuthenticatorData(if (steam) "AQIDBAUGBwgJCgsMDQ4PEBESExQ=" else "JBSWY3DPEHPK3PXP",
                            accountName = "$id@example.test", otpType = if (steam) VaultOtpType.STEAM else VaultOtpType.TOTP)), 1_000)
                }
                if (tile) service.saveUiPreferences(service.getUiPreferences().copy(authenticatorLayoutMode = "TILE"))
                service.lock()
            }
        }
        fun coldOrder(): List<String> {
            val cold = service(JvmFileVaultStorage(file))
            return try { runBlocking { assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD)); cold.getSecureItems().sortedBy { it.sortOrder }.map { it.id } } }
            finally { cold.close() }
        }
        private fun service(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.IO.limitedParallelism(1))
        override fun close() {
            service.close(); Locale.setDefault(oldLocale)
            check(directory.name.startsWith("monica-kmp-auth-gesture-")); directory.deleteRecursively()
        }
    }
    private class FaultFileStorage(private val delegate: VaultStorage) : VaultStorage by delegate {
        @Volatile var failBeforeWrite = false
        override suspend fun write(data: ByteArray) { check(!failBeforeWrite) { FAILURE }; delegate.write(data) }
        override suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) {
            check(!failBeforeWrite) { FAILURE }
            delegate.writeIfUnchanged(data, expected)
        }
    }
    private companion object {
        const val PASSWORD = "Authenticator-Gesture-Synthetic!"
        const val FAILURE = "Synthetic authenticator reorder write failure"
    }
}
