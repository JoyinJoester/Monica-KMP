package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextRange
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.desktop.DesktopCommandHost
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopNoteWorkspaceInteractionTest {
    @Test fun previewEntryKeepsTheFirstFrameBoundedForALongDocument() {
        val content = (1..2000).joinToString("\n") { "Paragraph $it: **bold** and `inline code`." }
        fixture(initialSource = content) { f ->
            mainClock.autoAdvance = false
            onNodeWithText("First note").performMouseInput { click() }
            val start = System.nanoTime()
            var frames = 0
            while (f.state.secondaryDetailItemId == null && frames++ < 40) { mainClock.advanceTimeByFrame(); waitForIdle() }
            mainClock.advanceTimeByFrame(); waitForIdle()
            println("[note-entry] activationFrames=$frames")
            assertTrue(frames <= 1, "Single-click preview must not wait for the double-click timeout")
            val firstFrameMillis = (System.nanoTime() - start) / 1_000_000
            onNodeWithTag("note_detail_title").assertTextEquals("First note")
            val nodes = onAllNodes(hasAnyAncestor(hasTestTag("note_preview_canvas")), useUnmergedTree = true).fetchSemanticsNodes().size
            println("[note-entry] firstFrameMillis=$firstFrameMillis previewNodes=$nodes lines=2000")
            capture("entry-first-frame")
            assertTrue(nodes < 120, "Opening a long note must not lay out the complete document in its first frame; found $nodes")
            mainClock.autoAdvance = true
            waitUntil(timeoutMillis = 20_000) {
                onAllNodes(hasText("Paragraph 2000:", substring = true) and hasAnyAncestor(hasTestTag("note_preview_canvas"))).fetchSemanticsNodes().isNotEmpty()
            }
            val text = onAllNodes(hasAnyAncestor(hasTestTag("note_preview_canvas")), useUnmergedTree = true).fetchSemanticsNodes()
                .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
                .filter { it.startsWith("Paragraph ") }.joinToString("\n")
            assertEquals((1..2000).joinToString("\n") { "Paragraph $it: bold and inline code." }, text)
            f.cold { saved -> assertEquals(content, saved.getSecureItems().single { it.id == "one" }.note!!.content) }
        }
    }

    @Test fun repeatedPreviewEntryMeasuresShortAndLongNotesThroughTheListClick() {
        for (lines in listOf(40, 400, 2000)) {
            val content = (1..lines).joinToString("\n") { "Paragraph $it: **bold** and `inline code`." }
            fixture(initialSource = content) { f ->
                val firstFrames = mutableListOf<Long>()
                val complete = mutableListOf<Long>()
                repeat(4) {
                    mainClock.autoAdvance = false
                    val opened = System.nanoTime()
                    onNodeWithText("First note").performMouseInput { click() }
                    val frameStart = System.nanoTime()
                    var frames = 0
                    while (f.state.secondaryDetailItemId == null && frames++ < 40) { mainClock.advanceTimeByFrame(); waitForIdle() }
                    mainClock.advanceTimeByFrame(); waitForIdle()
                    println("[note-entry] lines=$lines activationFrames=$frames")
                    assertTrue(frames <= 1, "Single-click preview must activate immediately")
                    firstFrames += (System.nanoTime() - frameStart) / 1_000_000
                    onNodeWithTag("note_detail_title").assertTextEquals("First note")
                    mainClock.autoAdvance = true
                    waitUntil(timeoutMillis = 20_000) {
                        onAllNodes(hasText("Paragraph $lines:", substring = true) and hasAnyAncestor(hasTestTag("note_preview_canvas"))).fetchSemanticsNodes().isNotEmpty()
                    }
                    complete += (System.nanoTime() - opened) / 1_000_000
                    onNodeWithContentDescription("Back to notes").performClick()
                    waitUntil(timeoutMillis = 20_000) { f.state.secondaryDetailItemId == null }
                    onNodeWithText("First note").assertExists()
                }
                println("[note-entry] lines=$lines firstFrames=$firstFrames complete=$complete")
            }
        }
    }

    @Test fun immediatePreviewStillAcceptsDoubleClickAcrossTheMountedPage() {
        for (grid in listOf(false, true)) fixture { f ->
            runOnIdle { f.state.updateNoteGridMode(grid) }
            val row = onNode(hasText("First note") and hasClickAction())
            val position = row.fetchSemanticsNode().boundsInRoot.center
            row.performMouseInput { click() }
            assertEquals("one", f.state.secondaryDetailItemId)
            onNodeWithTag("note_detail_title").assertTextEquals("First note")
            onRoot().performMouseInput { advanceEventTime(90); click(position) }
            waitUntil(timeoutMillis = 20_000) { f.state.isSecondaryEditorOpen }
            assertEquals("one", f.state.secondaryEditorItemId)
            source("primary").assertTextEquals(SOURCE_A)
            f.cold { saved -> assertEquals(SOURCE_A, saved.getSecureItems().single { it.id == "one" }.note!!.content) }
        }
    }

    @Test fun doubleClickCandidateRejectsDraggingModifiersExpiredClicksAndOtherDocuments() {
        for (action in listOf("drag", "modified", "expired", "other")) fixture { f ->
            val row = onNode(hasText("First note") and hasClickAction())
            val position = row.fetchSemanticsNode().boundsInRoot.center
            row.performMouseInput { click() }
            assertEquals("one", f.state.secondaryDetailItemId)
            when (action) {
                "drag" -> onRoot().performMouseInput { moveTo(position); advanceEventTime(90); press(); moveBy(Offset(40f, 0f)); release() }
                "modified" -> onRoot().performMultiModalInput {
                    key { keyDown(Key.CtrlLeft) }; mouse { advanceEventTime(90); click(position) }; key { keyUp(Key.CtrlLeft) }
                }
                "expired" -> onRoot().performMouseInput { advanceEventTime(1000); click(position) }
                else -> {
                    runOnIdle { f.state.openSecondaryDetail("two") }
                    onRoot().performMouseInput { advanceEventTime(90); click(position) }
                    onNodeWithTag("note_detail_title").assertTextEquals("Second note")
                }
            }
            waitForIdle()
            assertFalse(f.state.isSecondaryEditorOpen, action)
            f.cold { saved -> assertEquals(listOf(SOURCE_A, SOURCE_B), saved.getSecureItems().sortedBy { it.id }.map { it.note!!.content }) }
        }
    }

    @Test fun stagedTablePreparationPreservesCellsAndLateSearchWithoutBlockingEntry() {
        val content = "| Name | Value |\n| --- | --- |\n" + (1..300).joinToString("\n") { "| Row $it | **Value $it** |" } + "\n\n- [ ] Final task"
        fixture(initialSource = content) { f ->
            mainClock.autoAdvance = false
            onNode(hasText("First note") and hasClickAction()).performMouseInput { click() }
            mainClock.advanceTimeByFrame(); waitForIdle()
            onNodeWithTag("note_detail_title").assertTextEquals("First note")
            val nodes = onAllNodes(hasAnyAncestor(hasTestTag("note_preview_canvas")), useUnmergedTree = true).fetchSemanticsNodes().size
            assertTrue(nodes < 120, "A table must not bypass the entry layout budget: $nodes")
            mainClock.autoAdvance = true
            onNodeWithTag("note_tool_FIND").performClick()
            onNodeWithTag("note_read_find").performTextReplacement("Value 300")
            onNode(hasText("Value 300") and hasAnyAncestor(hasTestTag("note_preview_canvas"))).assertExists()
            onNode(hasText("Final task") and hasAnyAncestor(hasTestTag("note_preview_canvas"))).assertExists()
            val texts = onAllNodes(hasAnyAncestor(hasTestTag("note_preview_canvas")), useUnmergedTree = true).fetchSemanticsNodes()
                .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
            for (index in 1..300) { assertTrue("Row $index" in texts); assertTrue("Value $index" in texts) }
            onNodeWithTag("note_preview_preparing").assertDoesNotExist()
            capture("staged-table-complete")
            f.cold { saved -> assertEquals(content, saved.getSecureItems().single { it.id == "one" }.note!!.content) }
        }
    }

    @Test fun changingAndLockingDuringPreviewPreparationRejectsTheOldDocument() {
        val content = (1..2000).joinToString("\n") { "Private paragraph $it" }
        fixture(initialSource = content) { f ->
            mainClock.autoAdvance = false
            onNode(hasText("First note") and hasClickAction()).performMouseInput { click() }
            mainClock.advanceTimeByFrame(); waitForIdle()
            runOnIdle { f.state.openSecondaryDetail("two") }
            mainClock.autoAdvance = true
            onNodeWithTag("note_detail_title").assertTextEquals("Second note")
            onNodeWithText("Original second note").assertExists()
            onNodeWithText("Private paragraph 2000").assertDoesNotExist()
            runOnIdle { f.state.lock() }
            onNodeWithTag("desktop_note_workspace").assertDoesNotExist()
            assertEquals(0, f.state.desktopWorkspace.retainedValueCount)
            onNodeWithText("Private paragraph 1").assertDoesNotExist()
            f.cold { saved -> assertEquals(content, saved.getSecureItems().single { it.id == "one" }.note!!.content) }
        }
    }

    @Test fun gutterRendersWrappedAndScrolledSourceAtLargeFontScale() {
        val source = (1..120).joinToString("\n") { "Line $it: " + "synthetic wrapped text ".repeat(8) }
        fixture(width = 760, initialSource = source, fontScale = 1.5f) { f ->
            runOnIdle { f.state.openSecondaryEditor("one") }
            onNodeWithTag("note_source_gutter").assertIsDisplayed()
            source("primary").assertTextEquals(source)
            capture("performance-scaled-wrapped-top")
            source("primary").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.MoveEnd) } }
            assertEquals(source.length, source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].end)
            capture("performance-scaled-wrapped-end")
            source("primary").performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.MoveHome) } } }
            assertEquals(androidx.compose.ui.text.TextRange(source.length, 0), source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
            source("primary").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.MoveHome) } }
            assertEquals(androidx.compose.ui.text.TextRange.Zero, source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        }
    }

    @Test fun longNoteKeepsTheSourceTreeBoundedAndSavesTheLastLine() {
        val original = (1..2000).joinToString("\n") { "Line $it: synthetic Markdown performance text" }
        fixture(initialSource = original) { f ->
            val started = System.nanoTime()
            runOnIdle { f.state.openSecondaryEditor("one") }
            source("primary").assertTextEquals(original)
            val nodes = onAllNodes(hasAnyAncestor(hasTestTag("note_source_canvas")), useUnmergedTree = true).fetchSemanticsNodes().size
            println("[note-performance] lines=2000 sourceNodes=$nodes openMillis=${(System.nanoTime()-started)/1_000_000}")
            assertTrue(nodes < 80, "Source gutter must not create a semantics/layout node per line; found $nodes")
            val editStarted = System.nanoTime()
            repeat(20) { edit ->
                source("primary").performTextReplacement(original + "\nSynthetic edit $edit")
                source("primary").assertTextEquals(original + "\nSynthetic edit $edit")
            }
            println("[note-performance] repeatedEdits=20 totalMillis=${(System.nanoTime()-editStarted)/1_000_000}")
            val edited = original + "\nLast line edited and saved"
            source("primary").performClick().performTextReplacement(edited)
            source("primary").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.MoveEnd); pressKey(Key.S) } }
            waitUntil(timeoutMillis = 20_000) { !f.state.editorSaveBusy && runBlocking {
                f.fixture.service.getSecureItems().single { it.id == "one" }.note!!.content == edited
            } }
            f.cold { saved ->
                assertEquals(edited, saved.getSecureItems().single { it.id == "one" }.note!!.content)
                assertEquals(SOURCE_B, saved.getSecureItems().single { it.id == "two" }.note!!.content)
            }
        }
    }

    @Test fun noteReadingAndEditingFillThePageAndSourcePreviewIsOptIn() = fixture { f ->
        onNodeWithText("All").assertExists()
        runOnIdle { f.state.openSecondaryDetail("one") }
        waitForIdle()
        onNodeWithTag("desktop_note_workspace").assertExists()
        onNodeWithText("All").assertDoesNotExist()
        onNodeWithTag("desktop_master_list").assertDoesNotExist()
        onNodeWithTag("note_detail_title").assertTextEquals("First note")
        onNodeWithTag("note_primary_SOURCE").performClick()
        source("primary").performTextReplacement("# Edited heading\n\nActual Markdown body")
        onNodeWithTag("note_primary_COMPARE").performClick()
        onNodeWithTag("note_source_preview_split").assertExists()
        onNode(hasText("Edited heading") and hasAnyAncestor(hasTestTag("note_preview_canvas"))).assertExists()
        onNodeWithTag("note_primary_READ").performClick()
        source("primary").assertDoesNotExist()
        onNode(hasText("Edited heading") and hasAnyAncestor(hasTestTag("note_preview_canvas"))).assertExists()
        assertEquals(SOURCE_A, runBlocking { f.fixture.service.getSecureItems().single { it.id == "one" }.note!!.content })
        capture("single-reading-edited")
    }

    @Test fun controlSSavesOnlyTheSingleOpenNoteAndOtherNotesRemainIndependent() = fixture { f ->
        runOnIdle { f.state.openSecondaryEditor("one") }
        onNodeWithTag("note_open_second").assertDoesNotExist()
        onNodeWithTag("note_pane_secondary").assertDoesNotExist()
        source("primary").performClick().performTextReplacement("# First saved\n\nalpha saved")
        source("primary").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        waitUntil(timeoutMillis = 20_000) { !f.state.editorSaveBusy && runBlocking {
            f.fixture.service.getSecureItems().single { it.id == "one" }.note!!.content.contains("alpha saved")
        } }
        onNodeWithContentDescription("Back to notes").performClick()
        runOnIdle { f.state.openSecondaryEditor("two") }
        source("primary").assertTextEquals(SOURCE_B)
        source("primary").performClick().performTextReplacement("# Second saved\n\nbeta saved")
        source("primary").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        waitUntil(timeoutMillis = 20_000) { !f.state.editorSaveBusy && runBlocking {
            f.fixture.service.getSecureItems().single { it.id == "two" }.note!!.content.contains("beta saved")
        } }
        f.cold { cold ->
            assertEquals("# First saved\n\nalpha saved", cold.getSecureItems().single { it.id == "one" }.note!!.content)
            assertEquals("# Second saved\n\nbeta saved", cold.getSecureItems().single { it.id == "two" }.note!!.content)
        }
    }

    @Test fun returningFromTheSingleEditorCheckpointsItsDraftAndReopeningRestoresIt() = fixture { f ->
        runOnIdle { f.state.openSecondaryEditor("one") }
        source("primary").performTextReplacement("single unsaved draft")
        onNodeWithTag("note_primary_COMPARE").performClick()
        onNodeWithContentDescription("Back to notes").performClick()
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("desktop_note_workspace").fetchSemanticsNodes().isEmpty() }
        assertEquals("single unsaved draft", runBlocking { f.fixture.service.getNoteDrafts().single { it.key == "one" }.item.note!!.content })
        runOnIdle { f.state.openSecondaryEditor("one") }
        source("primary").assertTextEquals("single unsaved draft")
        onNodeWithTag("note_pane_secondary").assertDoesNotExist()
        f.cold { cold -> assertEquals(listOf(SOURCE_A, SOURCE_B), cold.getSecureItems().sortedBy { it.id }.map { it.note!!.content }) }
    }

    @Test fun onlySourceAndPreviewSplitResizesAndChangesOrientationWithoutLosingInput() = fixture { f ->
        runOnIdle { f.state.openSecondaryEditor("one") }
        source("primary").performTextReplacement("# Keep this draft\n\nsource and live preview")
        onNodeWithTag("note_primary_COMPARE").performClick()
        val before = onNodeWithTag("note_source_canvas").fetchSemanticsNode().boundsInRoot.width
        onNodeWithTag("note_source_preview_split_handle").performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(10f, 0f), delayMillis = 1) }
            release()
        }
        val after = onNodeWithTag("note_source_canvas").fetchSemanticsNode().boundsInRoot.width
        assertTrue(after > before + 70f)
        onNodeWithTag("note_compare_orientation").performClick()
        source("primary").assertTextEquals("# Keep this draft\n\nsource and live preview")
        val a = onNodeWithTag("note_source_canvas").fetchSemanticsNode().boundsInRoot
        val b = onNodeWithTag("note_preview_canvas").fetchSemanticsNode().boundsInRoot
        assertTrue(b.top > a.top && kotlin.math.abs(a.width - b.width) < 2)
        onNodeWithTag("note_source_preview_split_handle").performMouseInput {
            moveTo(center)
            press()
            repeat(10) { moveBy(Offset(0f, -8f), delayMillis = 1) }
            release()
        }
        val resized = onNodeWithTag("note_source_canvas").fetchSemanticsNode().boundsInRoot
        assertTrue(resized.height < a.height - 60f)
        onNodeWithTag("note_compare_orientation").performClick()
        val left = onNodeWithTag("note_source_canvas").fetchSemanticsNode().boundsInRoot
        val right = onNodeWithTag("note_preview_canvas").fetchSemanticsNode().boundsInRoot
        assertTrue(right.left > left.left)
        onNodeWithTag("note_pane_secondary").assertDoesNotExist()
        onNodeWithTag("note_open_second").assertDoesNotExist()
        onNodeWithTag("note_document_orientation").assertDoesNotExist()
        capture("single-source-preview-horizontal")
    }

    @Test fun findReplaceUndoAndOutlineOperateOnTheActiveSource() = fixture { f ->
        runOnIdle { f.state.openSecondaryEditor("one") }
        source("primary").performTextReplacement("# First\n\nneedle needle\n\n## Second")
        onNodeWithTag("note_tool_FIND").performClick()
        onNodeWithTag("note_find_query").performTextReplacement("needle")
        onNodeWithTag("note_replace_text").performTextReplacement("updated")
        onNodeWithTag("note_replace_all").performClick()
        source("primary").assertTextEquals("# First\n\nupdated updated\n\n## Second")
        source("primary").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        source("primary").assertTextEquals("# First\n\nneedle needle\n\n## Second")
        onNodeWithTag("note_tool_OUTLINE").performClick()
        onNodeWithTag("note_outline_24").performClick()
        assertEquals(24,source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].start)
        source("primary").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.B) } }
        assertTrue(source("primary").fetchSemanticsNode().config[SemanticsProperties.EditableText].text.contains("**text**"))
        capture("source-tools-outline")
    }

    @Test fun lockClearsTheSingleNoteAndColdStorageRetainsOnlyItsEncryptedDraft() = fixture { f ->
        runOnIdle { f.state.openSecondaryEditor("one") }
        source("primary").performTextReplacement("private single draft")
        onNodeWithTag("note_primary_COMPARE").performClick()
        runOnIdle { f.state.lock() }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("desktop_note_workspace").fetchSemanticsNodes().isEmpty() }
        onNodeWithText("private single draft").assertDoesNotExist()
        assertEquals(0, f.state.desktopWorkspace.retainedValueCount)
        // Lock removes the UI immediately, then saves the encrypted draft on the fixture's
        // single storage worker. Queue a read through that worker before inspecting raw bytes.
        assertTrue(runBlocking { f.fixture.service.hasVault() })
        assertFalse(f.fixture.vaultFile.readBytes().toString(Charsets.ISO_8859_1).contains("private single draft"))
        var persisted = emptySet<String>()
        waitUntil(timeoutMillis = 20_000) {
            f.cold { cold -> persisted = cold.getNoteDrafts().map { it.item.note!!.content }.toSet() }
            persisted == setOf("private single draft")
        }
        f.cold { cold -> assertEquals(SOURCE_B, cold.getSecureItems().single { it.id == "two" }.note!!.content) }
    }

    @Test fun darkSingleDocumentWorkspaceAndNarrowToolsRenderWithoutReturningToTheList() {
        fixture(width = 1440, theme = VaultThemeMode.DARK, language = VaultLanguage.CHINESE) { f ->
            runOnIdle { f.state.openSecondaryEditor("one") }
            onNodeWithTag("note_primary_COMPARE").performClick()
            onNodeWithTag("note_tool_FORMAT").performClick()
            capture("single-source-preview-dark")
        }
        fixture(width = 760, language = VaultLanguage.CHINESE) { f ->
            runOnIdle { f.state.openSecondaryEditor("one") }
            onNodeWithTag("note_tool_PROPERTIES").performClick()
            onNodeWithTag("note_tags").assertIsDisplayed()
            onNodeWithTag("desktop_master_list").assertDoesNotExist()
            capture("single-source-narrow-properties")
        }
        fixture { f ->
            runOnIdle { f.state.openSecondaryEditor("one") }
            source("primary").performTextReplacement("# Project notes\n\n## Decisions\n\nReview the note workspace.\n\n- [ ] Check the next step")
            onNodeWithTag("note_primary_COMPARE").performClick()
            for (tool in listOf("FORMAT", "FIND", "ATTACHMENTS", "PROPERTIES", "OUTLINE")) {
                onNodeWithTag("note_tool_$tool").performClick()
                if (tool == "FORMAT") {
                    onNodeWithTag("note_tools_panel").assertDoesNotExist()
                    assertFormatToolbarInHeader()
                    onNodeWithTag("note_format_TABLE").assertIsDisplayed()
                } else {
                    onNodeWithTag("note_format_toolbar").assertDoesNotExist()
                    assertToolPanel(tool)
                    onNodeWithTag("note_tools_panel").assertIsDisplayed()
                }
                source("primary").assertTextEquals("# Project notes\n\n## Decisions\n\nReview the note workspace.\n\n- [ ] Check the next step")
                if (tool == "FIND") onNodeWithTag("note_find_query").performTextReplacement("note")
                capture("m3e-light-${tool.lowercase()}")
            }
            onNodeWithTag("note_primary_READ").performClick()
            capture("m3e-light-reading-draft")
            onNodeWithContentDescription("Back to notes").performClick()
            waitUntil(timeoutMillis = 20_000) { f.state.secondaryDetailItemId == null && !f.state.isSecondaryEditorOpen }
            runOnIdle { f.state.openSecondaryDetail("one") }
            for (tool in listOf("ATTACHMENTS", "PROPERTIES", "FIND", "OUTLINE")) {
                onNodeWithTag("note_tool_$tool").performClick()
                assertToolPanel(tool)
                onNodeWithTag("note_start_editing").assertIsDisplayed()
                capture("m3e-read-${tool.lowercase()}")
            }
        }
        fixture(width = 760, language = VaultLanguage.RUSSIAN, fontScale = 1.5f) { f ->
            runOnIdle { f.state.openSecondaryEditor("one") }
            onNodeWithTag("note_tool_FIND").performClick()
            onNodeWithTag("note_find_query").performTextReplacement("note")
            onNodeWithTag("note_replace_all").assertIsDisplayed()
            source("primary").assertTextEquals(SOURCE_A)
            val workspaceHeight = onNodeWithTag("desktop_note_workspace").fetchSemanticsNode().boundsInRoot.height
            val canvasHeight = onNodeWithTag("note_source_canvas").fetchSemanticsNode().boundsInRoot.height
            assertTrue(canvasHeight > workspaceHeight * .7f, "Status text must not consume the writing viewport at large font scale")
            capture("m3e-narrow-russian-large-find")
        }
    }

    @Test fun groupedFieldsAndAttachmentMetadataRemainReadableAndProtectedValuesStayMasked() {
        val fields = listOf(VaultSecureField("Project", "Monica notes"),
            VaultSecureField("Protected sample", "synthetic hidden value", VaultSecureFieldType.HIDDEN))
        val file = VaultAttachment("synthetic-m3e-file", VaultAttachment.SOURCE_LOCAL, "Synthetic-project-notes.md",
            mimeType = "text/markdown", sizeBytes = 1440, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        fixture(initialFields = fields, initialAttachments = listOf(file)) { f ->
            runOnIdle { f.state.openSecondaryDetail("one") }
            onNodeWithTag("note_tool_PROPERTIES").performClick()
            assertToolPanel("PROPERTIES")
            onNodeWithText("Monica notes").assertIsDisplayed()
            onNodeWithText("synthetic hidden value").assertDoesNotExist()
            capture("m3e-read-grouped-fields-masked")
            onNodeWithContentDescription("Show content").performClick()
            onNodeWithText("synthetic hidden value").assertIsDisplayed()
            onNodeWithTag("note_start_editing").performClick()
            onNodeWithText("synthetic hidden value").assertDoesNotExist()
            onNodeWithText("Protected sample").assertIsDisplayed()
            capture("m3e-edit-grouped-fields")
            onNodeWithTag("note_tool_ATTACHMENTS").performClick()
            assertToolPanel("ATTACHMENTS")
            onNodeWithText(file.fileName).assertIsDisplayed()
            onNodeWithTag("note_add_file").assertIsDisplayed()
            capture("m3e-edit-attachment-metadata")
            onNodeWithContentDescription("Back to notes").performClick()
            waitUntil(timeoutMillis = 20_000) { !f.state.isSecondaryEditorOpen && f.state.secondaryDetailItemId == null }
            runOnIdle { f.state.openSecondaryDetail("one") }
            onNodeWithTag("note_tool_ATTACHMENTS").performClick()
            assertToolPanel("ATTACHMENTS")
            onNodeWithTag("note_file_${file.id}").assertIsDisplayed()
            capture("m3e-read-attachment-metadata")
            f.cold { saved ->
                val note = saved.getSecureItems().single { it.id == "one" }
                assertEquals(fields, note.note!!.customFields)
                assertEquals(SOURCE_A, note.note!!.content)
                assertEquals(listOf(file), note.attachments)
            }
        }
    }

    @Test fun aVisibleNoteTooltipDoesNotConsumeTheNextMouseClickOnTheToolRail() = fixture { f ->
        runOnIdle { f.state.openSecondaryDetail("one") }
        onNodeWithTag("note_tool_FIND").performClick()
        assertToolPanel("FIND")
        mainClock.autoAdvance = false
        onNodeWithTag("note_tool_FIND").performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(800)
        waitForIdle()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Find and replace").fetchSemanticsNodes().size >= 2 }
        onNodeWithTag("note_tool_OUTLINE").performMouseInput { click() }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        assertToolPanel("OUTLINE")
        mainClock.autoAdvance = true
        onNodeWithTag("note_detail_title").assertTextEquals("First note")
        assertFalse(f.state.isSecondaryEditorOpen)
        f.cold { saved -> assertEquals(SOURCE_A, saved.getSecureItems().single { it.id == "one" }.note!!.content) }
    }

    @Test fun formattingRetainsTheSelectionAndExposesOverflowAtLargeText() =
        fixture(width = 580, fontScale = 1.5f, language = VaultLanguage.CHINESE) { f ->
            runOnIdle { f.state.openSecondaryEditor("one") }
            source("primary").performTextReplacement("Project notes")
            source("primary").performTextInputSelection(TextRange(0, 7))
            assertEquals(TextRange(0, 7), source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
            onNodeWithTag("note_tool_FORMAT").performClick()
            assertFormatToolbarInHeader()
            assertEquals(TextRange(0, 7), source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
            onNodeWithTag("note_tools_panel").assertDoesNotExist()
            onNodeWithTag("note_format_BOLD").performClick().assertIsSelected()
            source("primary").assertTextEquals("**Project** notes")
            capture("m3e-format-narrow")
            onNodeWithTag("note_format_BOLD").performClick().assertIsNotSelected()
            source("primary").assertTextEquals("Project notes")
            onNodeWithTag("note_format_undo").performClick()
            source("primary").assertTextEquals("**Project** notes")
            onNodeWithTag("note_format_redo").performClick()
            onNodeWithTag("note_format_headings").performClick()
            onNodeWithTag("note_format_HEADING_2").performClick()
            source("primary").assertTextEquals("## Project notes")
            onNodeWithTag("note_format_more").performClick()
            onNodeWithTag("note_format_TABLE").assertExists()
            onNodeWithTag("note_format_QUOTE").performClick()
            source("primary").assertTextEquals("> ## Project notes")
            onNodeWithTag("note_tool_FORMAT").performClick()
            onNodeWithTag("note_format_toolbar").assertDoesNotExist()
        }

    @Test fun narrowLargeTextToolsLeaveTheDraftAndCursorIntactAndCloseOnLock() =
        fixture(width = 580, language = VaultLanguage.RUSSIAN, fontScale = 1.5f) { f ->
            runOnIdle { f.state.openSecondaryEditor("one") }
            onNodeWithTag("note_tools_panel").assertDoesNotExist()
            source("primary").performTextReplacement("# Draft\n\nneedle needle")
            source("primary").performClick().performKeyInput { pressKey(Key.MoveHome) }
            val selection = source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]
            source("primary").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
            onNodeWithTag("desktop-modal-panel").assertIsDisplayed()
            onNodeWithTag("note_find_query").performTextReplacement("needle")
            onNodeWithTag("note_replace_all").assertIsDisplayed()
            capture("refined-narrow-russian-tools")
            onNodeWithTag("desktop-modal-close").performClick()
            source("primary").assertTextEquals("# Draft\n\nneedle needle")
            assertEquals(selection, source("primary").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
            onNodeWithTag("note_tool_FIND").performClick()
            runOnIdle { f.state.lock() }
            onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
            onNodeWithText("# Draft\n\nneedle needle").assertDoesNotExist()
        }

    private fun fixture(width: Int = 1440, theme: VaultThemeMode = VaultThemeMode.LIGHT, language: VaultLanguage = VaultLanguage.ENGLISH,
        initialSource: String = SOURCE_A, fontScale: Float = 1f,
        initialFields: List<VaultSecureField> = emptyList(), initialAttachments: List<VaultAttachment> = emptyList(),
        block: ComposeUiTest.(Fixture) -> Unit) {
        MigrationInteractionFixture().use { vault ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(vault.service.create(MASTER))
                vault.service.saveSecureItem(VaultSecureItem("one",VaultSecureItemType.NOTE,"First note",note=VaultNoteData(initialSource,isMarkdown=true,customFields=initialFields),attachments=initialAttachments),1)
                vault.service.saveSecureItem(VaultSecureItem("two",VaultSecureItemType.NOTE,"Second note",note=VaultNoteData(SOURCE_B,isMarkdown=true)),1)
                vault.service.lock()
            }
            val f = Fixture(vault)
            runDesktopComposeUiTest(width = width,height = 900) {
                setContent {
                    f.state = vault.rememberState(); f.state.desktopWorkspace.enabled = true
                    LaunchedEffect(f.state.isInitialized) { if(f.state.isInitialized) f.state.unlock(MASTER) }
                    CompositionLocalProvider(LocalDesktopWorkspace provides f.state.desktopWorkspace,
                        LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        MonicaResourceProvider(language) { MonicaTheme(theme) {
                            DesktopCommandHost(enabled = f.state.isUnlocked) {
                                Surface(Modifier.fillMaxSize()) { if(f.state.isUnlocked) NoteVaultScreen(f.state) }
                            }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { f.state.isUnlocked && !f.state.isBusy }
                runOnIdle { f.state.selectDestination(VaultDestination.NOTES) }
                block(f)
            }
        }
    }
    private fun ComposeUiTest.source(pane: String) = onNode(hasTestTag("note_editor_source") and hasAnyAncestor(hasTestTag("note_pane_$pane")))
    private fun ComposeUiTest.assertFormatToolbarInHeader() {
        val toolbar = onNodeWithTag("note_format_toolbar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val views = onNodeWithTag("note_primary_SOURCE").fetchSemanticsNode().boundsInRoot
        val title = onNodeWithTag("note_editor_title").fetchSemanticsNode().boundsInRoot
        assertTrue(toolbar.right <= views.left && toolbar.bottom <= title.top)
        assertTrue(kotlin.math.abs(toolbar.center.y - views.center.y) <= 1f)
        val redo = onNodeWithTag("note_format_redo").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(kotlin.math.abs(redo.center.y - views.center.y) <= 1f)
    }
    private fun ComposeUiTest.assertToolPanel(tool: String) {
        val label = when (tool) { "FIND" -> "Find and replace"; "ATTACHMENTS" -> "Attachments"; "PROPERTIES" -> "Properties"; else -> "Outline" }
        onNodeWithTag("note_tools_title").assertTextEquals(label).assertIsDisplayed()
    }
    private fun ComposeUiTest.capture(name: String) {
        mainClock.advanceTimeByFrame()
        waitForIdle()
        val bitmap = if (onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) onNode(isDialog()).captureToImage()
            else onNodeWithTag("desktop_note_workspace").captureToImage(); val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for(y in 0 until bitmap.height) for(x in 0 until bitmap.width) image.setRGB(x,y,pixels[x,y].toArgb())
        val root = File(System.getProperty("monica.kmp.uiEvidenceDir"),"markdown-workspace-20261124").apply { mkdirs() }
        ImageIO.write(image,"png",File(root,"$name.png"))
    }
    private class Fixture(val fixture: MigrationInteractionFixture) {
        lateinit var state: VaultAppState
        fun cold(block: suspend (SecureVaultService) -> Unit) = runBlocking {
            val cold = fixture.newService()
            try { assertEquals(VaultOpenResult.Success,cold.unlock(MASTER)); block(cold) } finally { cold.close() }
        }
    }
    companion object {
        const val MASTER = "Synthetic desktop Markdown workspace master!"
        const val SOURCE_A = "# Heading A\n\nOriginal first note\n\n- [ ] Task A"
        const val SOURCE_B = "# Heading B\n\nOriginal second note\n\n- [ ] Task B"
    }
}
