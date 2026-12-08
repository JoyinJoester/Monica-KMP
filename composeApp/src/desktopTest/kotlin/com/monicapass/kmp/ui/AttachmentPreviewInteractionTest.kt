package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.platform.AttachmentPdfPreviewTest
import com.monicapass.kmp.platform.ATTACHMENT_TEXT_PREVIEW_MAX_BYTES
import com.monicapass.kmp.platform.ExternalAttachmentGateway
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog
import com.monicapass.kmp.ui.platform.LocalExternalAttachmentGateway
import kotlinx.coroutines.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class AttachmentPreviewInteractionTest {
    @Test fun realPdfPagesSaveAndExternalOpenUseExactOriginalBytes() = withPreview("manual.pdf", "application/pdf", AttachmentPdfPreviewTest.twoPagePdf(), width = 1240) { f ->
        await("attachment_preview_pdf_page")
        onNodeWithTag("attachment_preview_pdf_position").assertTextEquals("1 / 2")
        onNodeWithText("Previous").assertIsNotEnabled()
        assertDominantColor(red = true)
        onNodeWithText("Next").performClick()
        await("attachment_preview_pdf_page")
        onNodeWithTag("attachment_preview_pdf_position").assertTextEquals("2 / 2")
        onNodeWithText("Next").assertIsNotEnabled()
        assertDominantColor(red = false)
        onNodeWithTag("attachment_preview").capturePageDesign("attachment-pdf-wide")
        assertEquals(1, f.reads)
        onNodeWithTag("attachment_preview_save").performClick()
        waitUntil { f.saves == 1 }
        onNodeWithTag("attachment_preview_external").performClick()
        waitUntil { !f.open }
        assertEquals(2, f.reads)
        assertContentEquals(f.source, f.external.bytes)
        waitUntil { f.returned.all { bytes -> bytes.all { it == 0.toByte() } } }
    }

    @Test fun textAndImagePreviewShowContentAndCloseReturnsToHost() {
        withPreview("note.txt", "text/plain", "first\nsecond\nthird".encodeToByteArray()) { f ->
            await("attachment_preview_text")
            onNodeWithTag("attachment_preview_text").assertTextEquals("first\nsecond\nthird")
            onNodeWithTag("attachment_preview").capturePageDesign("attachment-text-narrow")
            onNodeWithTag("attachment_preview_close").performClick()
            waitUntil { !f.open }
            assertEquals(1, f.reads)
        }
        withPreview("red.png", "image/png", PhotoImportProcessorTest.fixture()) { f ->
            await("attachment_preview_image")
            val bitmap = onNodeWithTag("attachment_preview_image").captureToImage()
            val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
            assertTrue(pixels.count { (it and 0xff0000) > 0x800000 && (it and 0xff) < 32 } > 100)
            onNodeWithTag("attachment_preview").capturePageDesign("attachment-image-narrow")
            onNodeWithTag("attachment_preview_close").performClick()
            waitUntil { !f.open }
        }
    }

    @Test fun malformedPdfAndTextLimitKeepSaveAndExternalActionsAvailable() {
        withPreview("broken.pdf", "application/pdf", "%PDF-broken".encodeToByteArray()) { f ->
            waitUntil { onAllNodesWithText("Attachment I/O error.").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("attachment_preview_save").assertIsEnabled().performClick()
            waitUntil { f.saves == 1 }
            onNodeWithTag("attachment_preview_external").assertIsEnabled()
        }
        withPreview("large.txt", "text/plain", ByteArray(ATTACHMENT_TEXT_PREVIEW_MAX_BYTES + 1) { 65 }) { f ->
            waitUntil { onAllNodesWithText("File too large. Limit is 1 MiB.").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(0, f.reads)
            onNodeWithTag("attachment_preview_save").assertIsEnabled()
            onNodeWithTag("attachment_preview_external").performClick()
            waitUntil { !f.open }
            assertContentEquals(f.source, f.external.bytes)
        }
    }

    @Test fun unknownMimeOpensExternallyAndMissingViewerLeavesUsableDialog() = withPreview("blob.bin", "application/octet-stream", byteArrayOf(1, 2, 3), externalFailure = true) { f ->
        waitUntil { f.external.calls == 1 }
        onNodeWithTag("attachment_preview").assertExists()
        onNodeWithText("Attachment I/O error.").assertExists()
        onNodeWithTag("attachment_preview_save").performClick()
        waitUntil { f.saves == 1 }
        assertContentEquals(f.source, f.external.bytes)
    }

    @Test fun lockRejectsDelayedReadAndWipesLateBytesWithoutOpeningOrSaving() = withPreview("delayed.pdf", "application/pdf", AttachmentPdfPreviewTest.twoPagePdf(), delayed = true) { f ->
        waitUntil { f.started.isCompleted }
        runOnIdle { f.unlocked = false }
        onNodeWithTag("attachment_preview").assertDoesNotExist()
        f.release.complete(Unit)
        waitUntil { f.returned.isNotEmpty() && f.returned.all { bytes -> bytes.all { it == 0.toByte() } } }
        assertEquals(0, f.external.calls); assertEquals(0, f.saves)
    }

    @Test fun replacingOwnerRejectsOldReadAndShowsOnlyNewText() = withPreview("owner.txt", "text/plain", "old owner".encodeToByteArray(), delayed = true) { f ->
        waitUntil { f.started.isCompleted }
        runOnIdle { f.owner = "new-owner" }
        await("attachment_preview_text")
        onNodeWithTag("attachment_preview_text").assertTextEquals("new owner")
        f.release.complete(Unit)
        waitUntil { f.returned.all { bytes -> bytes.all { it == 0.toByte() } } }
        onNodeWithTag("attachment_preview_text").assertTextEquals("new owner")
    }

    private fun ComposeUiTest.await(tag: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.assertDominantColor(red: Boolean) {
        val bitmap = onNodeWithTag("attachment_preview_pdf_page").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        val count = pixels.count { if (red) (it and 0xff0000) > 0x800000 && (it and 0xff) < 32 else (it and 0xff) > 128 && (it and 0xff0000) < 0x200000 }
        assertTrue(count > pixels.size / 10)
    }

    private fun withPreview(name: String, mime: String, bytes: ByteArray, delayed: Boolean = false, externalFailure: Boolean = false, width: Int = 480,
        block: ComposeUiTest.(Fixture) -> Unit) {
        val fixture = Fixture(bytes, delayed, externalFailure)
        val file = VaultAttachment("synthetic-attachment", VaultAttachment.SOURCE_LOCAL, name, mime, bytes.size.toLong(), createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        try { runDesktopComposeUiTest(width = width, height = 960) {
            setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                CompositionLocalProvider(LocalExternalAttachmentGateway provides fixture.external) { Surface(Modifier.fillMaxSize()) {
                    val owner = fixture.owner
                    if (fixture.open) AttachmentPreviewDialog(file, owner, fixture.unlocked,
                        read = { fixture.read(owner) }, isCurrent = { fixture.open && fixture.unlocked && fixture.owner == owner },
                        onSave = { fixture.saves++ }, onDismiss = { fixture.open = false })
                } }
            } } }
            try { block(fixture) }
            catch (failure: Throwable) {
                runCatching { println(onAllNodes(isRoot(), useUnmergedTree = true).printToString()) }
                throw failure
            }
        } } finally { fixture.release.complete(Unit); bytes.fill(0); fixture.external.bytes?.fill(0) }
    }

    private class Fixture(val source: ByteArray, val delayed: Boolean, failure: Boolean) {
        var owner by mutableStateOf("old-owner")
        var open by mutableStateOf(true)
        var unlocked by mutableStateOf(true)
        var reads = 0
        var saves = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val returned = CopyOnWriteArrayList<ByteArray>()
        val external = RecordingExternal(failure)
        suspend fun read(owner: String): ByteArray {
            reads++
            val value = if (owner == "old-owner") source.copyOf() else "new owner".encodeToByteArray()
            returned += value
            if (delayed && owner == "old-owner") { started.complete(Unit); withContext(NonCancellable) { release.await() } }
            return value
        }
    }

    private class RecordingExternal(val failure: Boolean) : ExternalAttachmentGateway {
        var calls = 0
        var bytes: ByteArray? = null
        override suspend fun open(fileName: String, mimeType: String, bytes: ByteArray, isCurrent: () -> Boolean): Boolean {
            assertTrue(isCurrent()); calls++; this.bytes = bytes.copyOf()
            if (failure) error("No viewer")
            return true
        }
        override fun updateSession(unlocked: Boolean, resumed: Boolean) = Unit
        override fun close() = Unit
    }
}
