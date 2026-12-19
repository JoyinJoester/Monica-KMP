package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Test
import kotlin.test.*

class DesktopMarkdownEditingTest {
    @Test fun inlineStylesToggleOnlyAroundAnExactSelection() {
        val plain = TextFieldValue("Hello world", TextRange(0, 5))
        val bold = insertDesktopMarkdown(plain, DesktopMarkdownInsert.BOLD)
        assertFalse(hasDesktopMarkdownStyle(bold, DesktopMarkdownInsert.ITALIC))
        val both = insertDesktopMarkdown(bold, DesktopMarkdownInsert.ITALIC)
        assertEquals("***Hello*** world", both.text)
        assertEquals(bold, insertDesktopMarkdown(both, DesktopMarkdownInsert.ITALIC))
        assertEquals(plain, insertDesktopMarkdown(bold, DesktopMarkdownInsert.BOLD))
        assertFalse(hasDesktopMarkdownStyle(bold.copy(selection = TextRange(2, 5)), DesktopMarkdownInsert.BOLD))
        assertFalse(hasDesktopMarkdownStyle(TextFieldValue("`x`", TextRange(1)), DesktopMarkdownInsert.INLINE_CODE))
        assertFalse(hasDesktopMarkdownStyle(TextFieldValue("\\*x*", TextRange(2, 3)), DesktopMarkdownInsert.ITALIC))
    }

    @Test fun gutterOffsetsKeepBlankLinesAndUtf16SelectionPositions() {
        val source = "标题😀\n\nwrapped text\n"
        val starts = desktopNoteLineStarts(source)
        assertContentEquals(intArrayOf(0, 5, 6, source.length), starts)
        // The text renderer supplies UTF-16 offsets, including those inside soft wraps.
        assertEquals(2, starts.binarySearch(source.indexOf("wrapped")))
        assertTrue(starts.binarySearch(source.indexOf("text")) < 0)
        assertContentEquals(intArrayOf(0), desktopNoteLineStarts(""))
    }

    @Test fun desktopTablesPreserveEscapedPipesAndTaskLineNumbersWhileTheMobileParserStaysLiteral() {
        val source = "| Name | Code |\n| --- | --- |\n| A\\|B | `x|y` |\n\n- [ ] After table"
        val desktop = parseMarkdown(source, desktopExtensions = true)
        val table = desktop.filterIsInstance<MarkdownBlock.Table>().single()
        assertEquals(listOf("A|B", "`x|y`"), table.rows.single())
        assertEquals(4, desktop.filterIsInstance<MarkdownBlock.Check>().single().lineIndex)
        assertTrue(parseMarkdown(source).none { it is MarkdownBlock.Table })
        assertEquals("- [x] After table", toggleNoteTaskLine(source,4,true)!!.lines().last())
    }
    @Test fun outlineTracksExactSourceOffsetsAndIgnoresCodeHeadings() {
        val text = "# 中文标题\n\n```md\n# not a heading\n```\n## Second\n~~~\n### code\n~~~\n### Third"
        val headings = desktopNoteOutline(text)
        assertEquals(listOf("中文标题", "Second", "Third"), headings.map { it.text })
        assertEquals(listOf(1,2,3), headings.map { it.level })
        assertEquals(listOf(0, text.indexOf("## Second"), text.indexOf("### Third")), headings.map { it.offset })
    }
    @Test fun reversedSelectionsAndMultipleLinesKeepTheTextOutsideTheSelection() {
        val input = TextFieldValue("before text after", TextRange(11,7))
        val bold = insertDesktopMarkdown(input, DesktopMarkdownInsert.BOLD)
        assertEquals("before **text** after", bold.text)
        assertEquals("text", bold.text.substring(bold.selection.min, bold.selection.max))
        val numbered = insertDesktopMarkdown(TextFieldValue("alpha\nbeta\nuntouched", TextRange(10,0)), DesktopMarkdownInsert.NUMBERED)
        assertEquals("1. alpha\n2. beta\nuntouched", numbered.text)
        val link = insertDesktopMarkdown(input, DesktopMarkdownInsert.LINK)
        assertEquals("before [text](https://) after", link.text)
    }
    @Test fun replacementIsLiteralCaseInsensitiveAndDoesNotSearchItsOwnOutput() {
        val input = TextFieldValue("$[x] $[X] end", TextRange(5))
        assertEquals(listOf(TextRange(0,4), TextRange(5,9)), desktopNoteMatches(input.text,"$[x]"))
        assertEquals("$[x] literal end", replaceDesktopNoteMatches(input,"$[x]","literal",false).text)
        assertEquals("$[x]$[x] $[x]$[x] end", replaceDesktopNoteMatches(input,"$[x]","$[x]$[x]",true).text)
        assertEquals(input, replaceDesktopNoteMatches(input,"","ignored",true))
    }
    @Test fun composingChineseTextFormsOneUndoAndRedoStep() {
        val history = DesktopNoteHistory()
        val base = TextFieldValue("before ")
        val composition = TextFieldValue("before ni", TextRange(9), TextRange(7,9))
        history.record(base,composition)
        val composingMore = TextFieldValue("before nihao",TextRange(12),TextRange(7,12))
        history.record(composition,composingMore)
        assertNull(history.undo(composingMore))
        val committed = TextFieldValue("before 你好",TextRange(9))
        history.record(composingMore,committed)
        assertEquals(base,history.undo(committed))
        assertEquals(committed,history.redo(base))
    }
}
