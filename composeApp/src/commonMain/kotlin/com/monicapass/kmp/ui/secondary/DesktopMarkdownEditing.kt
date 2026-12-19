package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

internal enum class DesktopMarkdownInsert {
    HEADING_1, HEADING_2, HEADING_3, BOLD, ITALIC, STRIKE, INLINE_CODE, CODE_BLOCK,
    LINK, BULLET, NUMBERED, TASK, QUOTE, TABLE, RULE
}
internal data class DesktopNoteHeading(val text: String, val level: Int, val offset: Int)

/** Logical source lines, including an empty final line; soft wrapping is handled by text layout. */
internal fun desktopNoteLineStarts(source: String): IntArray {
    val starts = IntArray(source.count { it == '\n' } + 1)
    var line = 1
    source.forEachIndexed { offset, character -> if (character == '\n') starts[line++] = offset + 1 }
    return starts
}

/** Source offsets, excluding fenced code. No generated IDs or external link requests. */
internal fun desktopNoteOutline(source: String): List<DesktopNoteHeading> {
    val result = mutableListOf<DesktopNoteHeading>()
    var offset = 0
    var fence: Char? = null
    source.lines().forEach { line ->
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            val marker = trimmed.first()
            if (fence == null) fence = marker else if (fence == marker) fence = null
        } else if (fence == null) {
            Regex("^ {0,3}(#{1,6})\\s+(.+?)\\s*#*\\s*$").find(line)?.let {
                result += DesktopNoteHeading(it.groupValues[2], it.groupValues[1].length, offset)
            }
        }
        offset += line.length + 1
    }
    return result
}

internal fun desktopNoteMatches(source: String, query: String): List<TextRange> {
    if (query.isEmpty()) return emptyList()
    val result = mutableListOf<TextRange>()
    var from = 0
    while (from <= source.length - query.length) {
        val found = source.indexOf(query, from, ignoreCase = true)
        if (found < 0) break
        result += TextRange(found, found + query.length)
        from = found + query.length
    }
    return result
}

internal fun replaceDesktopNoteMatches(field: TextFieldValue, query: String, replacement: String, all: Boolean): TextFieldValue {
    val matches = desktopNoteMatches(field.text, query)
    if (matches.isEmpty()) return field
    val chosen = if (all) matches else listOf(matches.firstOrNull { it.start >= field.selection.min } ?: matches.first())
    val result = StringBuilder(field.text)
    chosen.asReversed().forEach { result.replace(it.start, it.end, replacement) }
    val cursor = (chosen.first().start + replacement.length).coerceAtMost(result.length)
    return TextFieldValue(result.toString(), TextRange(cursor))
}

private val inlineMarkers = mapOf(
    DesktopMarkdownInsert.BOLD to "**", DesktopMarkdownInsert.ITALIC to "*",
    DesktopMarkdownInsert.STRIKE to "~~", DesktopMarkdownInsert.INLINE_CODE to "`",
)

// Inspect only the delimiters immediately around the selection. A single '*' must
// never consume half a bold delimiter; three stars represent both styles.
internal fun hasDesktopMarkdownStyle(field: TextFieldValue, action: DesktopMarkdownInsert): Boolean {
    val marker = inlineMarkers[action] ?: return false
    if (field.selection.collapsed) return false
    val start = field.selection.min
    val end = field.selection.max
    val text = field.text
    val ch = marker.first()
    val delimiter = if (ch == '*' && text.startsWith("***", end)) "***" else marker
    val left = start - delimiter.length
    return left >= 0 && text.startsWith(delimiter, left) && text.startsWith(delimiter, end) &&
        text.getOrNull(left - 1) != ch && text.getOrNull(end + delimiter.length) != ch &&
        text.getOrNull(left - 1) != '\\'
}

internal fun insertDesktopMarkdown(field: TextFieldValue, action: DesktopMarkdownInsert): TextFieldValue {
    val start = field.selection.min.coerceIn(0, field.text.length)
    val end = field.selection.max.coerceIn(start, field.text.length)
    if (hasDesktopMarkdownStyle(field, action)) {
        val n = inlineMarkers.getValue(action).length
        return TextFieldValue(field.text.removeRange(end, end + n).removeRange(start - n, start),
            TextRange(field.selection.start - n, field.selection.end - n))
    }
    fun wrap(left: String, right: String, placeholder: String = "text"): TextFieldValue {
        val selected = field.text.substring(start, end).ifEmpty { placeholder }
        val insertion = left + selected + right
        return TextFieldValue(field.text.replaceRange(start, end, insertion), TextRange(start+left.length, start+left.length+selected.length))
    }
    fun prefix(value: String): TextFieldValue {
        val lineStart = field.text.lastIndexOf('\n', (start-1).coerceAtLeast(-1)) + 1
        val lastSelected = if (end > start && field.text.getOrNull(end-1) == '\n') end-1 else end
        val lineEnd = field.text.indexOf('\n', lastSelected).let { if (it < 0) field.text.length else it }
        val lines = field.text.substring(lineStart, lineEnd).lines().mapIndexed { i, line ->
            val body = if (action in setOf(DesktopMarkdownInsert.HEADING_1, DesktopMarkdownInsert.HEADING_2, DesktopMarkdownInsert.HEADING_3))
                line.replaceFirst(Regex("^ {0,3}#{1,6}\\s+"), "") else line
            (if (action == DesktopMarkdownInsert.NUMBERED) "${i+1}. " else value) + body
        }.joinToString("\n")
        return TextFieldValue(field.text.replaceRange(lineStart, lineEnd, lines), TextRange(lineStart, lineStart+lines.length))
    }
    return when (action) {
        DesktopMarkdownInsert.HEADING_1 -> prefix("# ")
        DesktopMarkdownInsert.HEADING_2 -> prefix("## ")
        DesktopMarkdownInsert.HEADING_3 -> prefix("### ")
        DesktopMarkdownInsert.BOLD -> wrap("**", "**")
        DesktopMarkdownInsert.ITALIC -> wrap("*", "*")
        DesktopMarkdownInsert.STRIKE -> wrap("~~", "~~")
        DesktopMarkdownInsert.INLINE_CODE -> wrap("`", "`")
        DesktopMarkdownInsert.CODE_BLOCK -> wrap("```\n", "\n```")
        DesktopMarkdownInsert.LINK -> wrap("[", "](https://)", "link")
        DesktopMarkdownInsert.BULLET -> prefix("- ")
        DesktopMarkdownInsert.NUMBERED -> prefix("1. ")
        DesktopMarkdownInsert.TASK -> prefix("- [ ] ")
        DesktopMarkdownInsert.QUOTE -> prefix("> ")
        DesktopMarkdownInsert.TABLE, DesktopMarkdownInsert.RULE -> {
            val value = if (action == DesktopMarkdownInsert.TABLE) "\n\n| Column | Column |\n| --- | --- |\n|  |  |\n" else "\n\n---\n\n"
            TextFieldValue(field.text.replaceRange(start, end, value), TextRange(start+value.length))
        }
    }
}

/** Bounded, document-owned history; never serialized and never consumes composing IME input. */
internal class DesktopNoteHistory {
    private val undo = ArrayDeque<TextFieldValue>()
    private val redo = ArrayDeque<TextFieldValue>()
    private var composingBase: TextFieldValue? = null
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    fun record(previous: TextFieldValue, next: TextFieldValue) {
        if (next.composition != null) { if (composingBase == null) composingBase = previous.copy(composition = null); return }
        val base = composingBase ?: previous
        composingBase = null
        if (base.text == next.text) return
        if (undo.size == 100) undo.removeFirst()
        undo.addLast(base.copy(composition = null)); redo.clear()
    }
    fun undo(current: TextFieldValue): TextFieldValue? {
        if (current.composition != null || undo.isEmpty()) return null
        redo.addLast(current); return undo.removeLast()
    }
    fun redo(current: TextFieldValue): TextFieldValue? {
        if (current.composition != null || redo.isEmpty()) return null
        undo.addLast(current); return redo.removeLast()
    }
}
