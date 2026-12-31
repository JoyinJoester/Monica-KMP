package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.attachments.AttachmentCarousel
import com.monicapass.kmp.ui.attachments.prepareAttachmentThumbnail
import kotlinx.coroutines.*
import org.junit.Test
import java.awt.image.BufferedImage
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class AttachmentCarouselInteractionTest {
    @Test fun narrowLtrDraggingUpdatesTheRealCurrentItemAndOpensItsTile() = assertDragging(width = 320, rtl = false)

    @Test fun narrowRtlDraggingUpdatesTheRealCurrentItemAndOpensItsTile() = assertDragging(width = 320, rtl = true)

    @Test fun wideMultipleLargeCardsKeepCounterAndFilenameTogetherInBothDirections() {
        assertDragging(width = 1180, rtl = false)
        assertDragging(width = 1180, rtl = true)
    }

    @Test fun onlyDownloadedLocalImagesReadThumbnailsAndEveryOtherTileKeepsItsOwnAction() {
        val bytes = PhotoImportProcessorTest.fixture()
        val files = listOf(file("cached", "image/png", bytes.size),
            file("pending", "image/png", bytes.size).copy(downloadState = VaultAttachment.DOWNLOAD_PENDING),
            file("remote", "image/png", bytes.size).copy(source = VaultAttachment.SOURCE_BITWARDEN),
            file("document", "application/pdf", 18),
            file("deleted", "image/png", bytes.size).copy(isDeleted = true))
        withCarousel(files, width = 1180, source = bytes) { f ->
            awaitThumbnail("cached")
            assertEquals(listOf("cached"), f.reads.map { it.second })
            assertPixels("cached", blue = false)
            onNodeWithTag("attachment_tile_remote").assertIsNotEnabled()
            onNodeWithTag("attachment_tile_deleted").assertDoesNotExist()
            onNodeWithTag("attachment_carousel_position").assertTextEquals("1 / 4")
            onNodeWithTag("attachment_tile_document").assertIsEnabled().performClick()
            assertEquals(listOf("document"), f.opened)
            onNodeWithTag("attachment_tile_pending").assertIsEnabled().performClick()
            assertEquals(listOf("document", "pending"), f.opened)
            onNodeWithTag("attachment_carousel_track").assertHeightIsEqualTo(216.dp)
            onNodeWithContentDescription("Save to device").assertDoesNotExist()
            onNodeWithContentDescription("Delete").assertDoesNotExist()
            waitUntil { f.returned.all { value -> value.all { it == 0.toByte() } } }
            assertContentEquals(bytes, f.source)
        }
    }

    @Test fun desktopContextOpensOnlyTheChosenLocalAttachment() {
        withCarousel(listOf(file("document", "application/pdf", 18))) { f ->
            onNodeWithTag("attachment_tile_document").performMouseInput { click(button = MouseButton.Secondary) }
            onNode(hasText("Open") and hasAnyAncestor(isPopup())).performClick()
            assertEquals(listOf("document"), f.opened)
        }
    }

    @Test fun sameIdWithAReplacedFullOwnerRejectsDelayedOldBytesAndPublishesOnlyNewPixels() {
        val bytes = PhotoImportProcessorTest.fixture()
        withCarousel(listOf(file("same-image", "image/png", bytes.size)), source = bytes, delayed = true) { f ->
            waitUntil { f.started.isCompleted }
            runOnIdle { f.owner = Owner("same-parent", 2) }
            awaitThumbnail("same-image")
            assertPixels("same-image", blue = true)
            f.release.complete(Unit)
            waitUntil { f.returned.size == 2 && f.returned.all { value -> value.all { it == 0.toByte() } } }
            assertPixels("same-image", blue = true)
            assertEquals(listOf(1, 2), f.reads.map { it.first.revision })
            onNodeWithTag("attachment_tile_same-image").performClick()
            assertEquals(listOf("same-image"), f.opened)
        }
    }

    @Test fun lockCancelsTheCarouselAndWipesAReadThatReturnsAfterDisposal() {
        val bytes = PhotoImportProcessorTest.fixture()
        withCarousel(listOf(file("late-image", "image/png", bytes.size)), source = bytes, delayed = true) { f ->
            waitUntil { f.started.isCompleted }
            runOnIdle { f.unlocked = false }
            onNodeWithTag("attachment_carousel").assertDoesNotExist()
            f.release.complete(Unit)
            waitUntil { f.returned.isNotEmpty() && f.returned.all { value -> value.all { it == 0.toByte() } } }
            onNodeWithTag("attachment_thumbnail_late-image", useUnmergedTree = true).assertDoesNotExist()
            assertTrue(f.opened.isEmpty())
        }
    }

    @Test fun retainedThumbnailIsBoundedTo768AndMalformedImagesStayPlaceholders() = runBlocking {
        val bytes = PhotoImportProcessorTest.fixture(4096, 1024)
        val original = bytes.copyOf()
        try {
            val thumbnail = assertNotNull(prepareAttachmentThumbnail(bytes))
            assertEquals(768, thumbnail.width); assertEquals(192, thumbnail.height)
            val pixels = IntArray(thumbnail.width * thumbnail.height).also { thumbnail.readPixels(it) }
            try { assertTrue(pixels.count { (it and 0xff0000) > 0x800000 } > pixels.size / 2) }
            finally { pixels.fill(0) }
            assertContentEquals(original, bytes)
            assertNull(prepareAttachmentThumbnail(bytes.copyOf(bytes.size / 2)))
        } finally { original.fill(0); bytes.fill(0) }
    }

    private fun assertDragging(width: Int, rtl: Boolean) {
        val files = (0..8).map { file("item-$it", "text/plain", 1300 + it) }
        withCarousel(files, width = width, rtl = rtl, largeFont = true) { f ->
            assertPosition(files, 0)
            onNodeWithTag("attachment_carousel_track").assertHeightIsEqualTo(216.dp)
            var previous = 0
            var advanced = false
            repeat(14) {
                drag(forward = true, rtl = rtl)
                val current = selectedIndex()
                assertTrue(current >= previous, "Forward drag moved from $previous to $current")
                assertPosition(files, current)
                advanced = advanced || current > previous
                previous = current
            }
            assertTrue(advanced, "Real dragging never advanced the carousel")
            // A wide end layout has several focal items. Upstream currentItem follows the
            // closest keyline snap, so the last visible tile need not be the current one.
            if (width == 320) assertEquals(files.lastIndex, previous)
            repeat(2) {
                drag(forward = true, rtl = rtl)
                assertEquals(previous, selectedIndex(), "The end position must stay stable")
                assertPosition(files, previous)
            }
            onNodeWithTag("attachment_tile_${files.last().id}").assertIsDisplayed().performTouchInput { click() }
            assertEquals(listOf(files.last().id), f.opened)
            repeat(14) { drag(forward = false, rtl = rtl) }
            assertPosition(files, 0)
            assertTrue(f.reads.isEmpty(), "Text carousel must not load thumbnail bytes")
        }
    }

    private fun ComposeUiTest.drag(forward: Boolean, rtl: Boolean) {
        onNodeWithTag("attachment_carousel_track").performTouchInput {
            val distance = minOf(width * .7f, 300f) * if (forward != rtl) -1f else 1f
            val start = Offset(if (distance < 0) width * .85f else width * .15f, center.y)
            swipe(start, start + Offset(distance, 0f), durationMillis = 450)
        }
        waitForIdle()
    }

    private fun ComposeUiTest.selectedIndex(): Int = onNodeWithTag("attachment_carousel_position")
        .fetchSemanticsNode().config[SemanticsProperties.Text].single().text.substringBefore(" / ").toInt() - 1

    private fun ComposeUiTest.assertPosition(files: List<VaultAttachment>, index: Int) {
        onNodeWithTag("attachment_carousel_position").assertTextEquals("${index + 1} / ${files.size}")
        onNodeWithTag("attachment_carousel_name").assertTextEquals(files[index].fileName).assertIsDisplayed()
        onNodeWithTag("attachment_carousel_secondary").assertTextEquals("Local · 2 KB")
    }

    private fun ComposeUiTest.awaitThumbnail(id: String) = waitUntil(timeoutMillis = 15_000) {
        onAllNodesWithTag("attachment_thumbnail_$id", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.assertPixels(id: String, blue: Boolean) {
        val bitmap = onNodeWithTag("attachment_thumbnail_$id", useUnmergedTree = true).captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        try {
            assertTrue(pixels.count { if (blue) (it and 0xff) > 128 && (it and 0xff0000) < 0x200000
                else (it and 0xff0000) > 0x800000 && (it and 0xff) < 32 } > pixels.size / 4)
        } finally { pixels.fill(0) }
    }

    private fun withCarousel(files: List<VaultAttachment>, width: Int = 480, rtl: Boolean = false,
        largeFont: Boolean = false, source: ByteArray = byteArrayOf(1), delayed: Boolean = false,
        block: ComposeUiTest.(Fixture) -> Unit) {
        val f = Fixture(source.copyOf(), delayed)
        try { runDesktopComposeUiTest(width = width, height = 700) {
            setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalDensity provides Density(LocalDensity.current.density, if (largeFont) 1.5f else 1f)) {
                    Surface(Modifier.fillMaxSize()) {
                        val owner = f.owner
                        AttachmentCarousel(files, owner, f.unlocked, readThumbnail = { f.read(owner, it) },
                            isCurrent = { f.unlocked && f.owner == owner }, onOpen = { f.opened += it.id })
                    }
                }
            } } }
            try { block(f) }
            catch (failure: Throwable) {
                runCatching { println(onRoot(useUnmergedTree = true).printToString()) }
                throw failure
            }
        } } finally { f.release.complete(Unit); f.source.fill(0); f.blue.fill(0) }
    }

    private data class Owner(val id: String, val revision: Int)
    private class Fixture(val source: ByteArray, val delayed: Boolean) {
        var owner by mutableStateOf(Owner("same-parent", 1))
        var unlocked by mutableStateOf(true)
        val reads = CopyOnWriteArrayList<Pair<Owner, String>>()
        val returned = CopyOnWriteArrayList<ByteArray>()
        val opened = mutableListOf<String>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blue = BufferedImage(128, 80, BufferedImage.TYPE_INT_RGB).let { image ->
            image.createGraphics().let { g -> try { g.color = java.awt.Color.BLUE; g.fillRect(0, 0, 128, 80) } finally { g.dispose() } }
            PhotoImportProcessorTest.png(image)
        }
        suspend fun read(expected: Owner, file: VaultAttachment): ByteArray {
            reads += expected to file.id
            val bytes = (if (expected.revision == 1) source else blue).copyOf()
            returned += bytes
            if (delayed && expected.revision == 1) {
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
            }
            return bytes
        }
    }

    private fun file(id: String, mime: String, size: Int) = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL,
        "$id.${if (mime.startsWith("image/")) "png" else "txt"}", mime, size.toLong(),
        downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
}
