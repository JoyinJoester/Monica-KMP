package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.presentation.filterSecureItems
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class NoteContentCodecTest {
    @Test
    fun imageReferencesAreStableAndDeduplicated() {
        val content = "正文\n\n${buildNoteInlineImageMarkdown("a")}"
        assertEquals(listOf("a"), extractNoteInlineImageIds(content))
        assertEquals(content, appendMissingNoteImageReferences(content, listOf("a", " a ")))
        assertEquals(
            "$content\n\n${buildNoteInlineImageMarkdown("b")}",
            appendMissingNoteImageReferences(content, listOf("a", "b")),
        )
    }

    @Test
    fun imageReferenceCanBeInsertedAndRemovedAtCursor() {
        val insertion = insertNoteImageReference("标题\n正文", "photo", 2)
        assertEquals("标题\n${buildNoteInlineImageMarkdown("photo")}\n正文", insertion.text)
        assertEquals(3 + buildNoteInlineImageMarkdown("photo").length, insertion.cursor)
        assertEquals("标题\n正文", removeNoteImageReference(insertion.text, "photo"))
        assertEquals("正文", removeNoteImageReference("正文\n![预览](monica-image://photo)", "photo"))
    }

    @Test
    fun titleFallsBackToReadableMarkdownText() {
        assertEquals("Heading", resolveNoteTitle("", "# Heading\n\n**body**"))
        assertEquals("Explicit", resolveNoteTitle("  Explicit\nsecond", "ignored"))
        assertEquals("无标题", resolveNoteTitle("", "![img](monica-image://photo)"))
    }

    @Test
    fun taskTogglePreservesListPrefix() {
        val content = "- [ ] first\n[ x ] second"
        assertEquals("- [x] first\n[ x ] second", toggleNoteTaskLine(content, 0, true))
        assertEquals("- [ ] first\n[x] second", toggleNoteTaskLine(content, 1, true))
        assertEquals(null, toggleNoteTaskLine(content, 2, true))
    }

    @Test
    fun markdownActionsKeepSelectionAroundFormattedText() {
        val field = TextFieldValue("hello", TextRange(0, 5))
        val bold = applyMarkdownAction(field, MarkdownEditorAction.BOLD)
        assertEquals("**hello**", bold.text)
        assertEquals(TextRange(2, 7), bold.selection)

        val list = applyMarkdownAction(TextFieldValue("item"), MarkdownEditorAction.CHECKBOX)
        assertEquals("[ ] item", list.text)
        assertNotNull(list.selection)
    }

    @Test
    fun plainPreviewRemovesMarkdownDecoration() {
        assertEquals(
            "Title\nbody\nitem",
            notePlainPreview("# Title\n\n**body**\n\n- [x] item"),
        )
    }

    @Test
    fun noteSearchIncludesEncryptedNoteBody() {
        val note = VaultSecureItem(
            id = "note-1",
            itemType = VaultSecureItemType.NOTE,
            title = "标题",
            note = VaultNoteData("正文里的唯一词"),
        )
        assertEquals(listOf("note-1"), filterSecureItems(listOf(note), "唯一词").map { it.id })
    }

    @Test
    fun detailSearchHighlightFindsEveryCaseInsensitiveMatch() {
        val highlighted = highlightSearchText("Alpha alpha", "ALPHA")
        assertEquals(2, highlighted.spanStyles.size)
        assertEquals(0, highlighted.spanStyles[0].start)
        assertEquals(6, highlighted.spanStyles[1].start)
    }
}
