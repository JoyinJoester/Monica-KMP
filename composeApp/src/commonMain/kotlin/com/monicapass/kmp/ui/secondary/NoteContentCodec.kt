package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

private const val NOTE_INLINE_IMAGE_SCHEME = "monica-image://"
private val NOTE_INLINE_IMAGE_REGEX = Regex("!\\[([^\\]]*)]\\(monica-image://([^\\)\\s]+)\\)")

internal data class NoteTextInsertion(
    val text: String,
    val cursor: Int,
)

internal enum class MarkdownEditorAction {
    LIST,
    CHECKBOX,
    HEADING,
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKE,
    QUOTE,
    CODE_BLOCK,
    IMAGE,
}

internal fun buildNoteInlineImageMarkdown(imageId: String, alt: String = ""): String {
    val normalizedId = imageId.trim()
    if (normalizedId.isEmpty()) return ""
    val normalizedAlt = alt.replace("]", "").trim()
    return "![$normalizedAlt]($NOTE_INLINE_IMAGE_SCHEME$normalizedId)"
}

internal fun extractNoteInlineImageIds(content: String): List<String> = NOTE_INLINE_IMAGE_REGEX
    .findAll(content)
    .map { match -> match.groupValues[2].trim() }
    .filter(String::isNotBlank)
    .distinct()
    .toList()

internal fun appendMissingNoteImageReferences(content: String, imageIds: List<String>): String {
    val existing = extractNoteInlineImageIds(content).toSet()
    val missing = imageIds.map(String::trim).filter(String::isNotBlank).distinct().filterNot(existing::contains)
    if (missing.isEmpty()) return content
    return buildString {
        append(content.trimEnd())
        if (isNotEmpty()) append("\n\n")
        missing.forEachIndexed { index, imageId ->
            if (index > 0) append('\n')
            append(buildNoteInlineImageMarkdown(imageId))
        }
    }
}

internal fun insertNoteImageReference(content: String, imageId: String, insertionIndex: Int?): NoteTextInsertion {
    val marker = buildNoteInlineImageMarkdown(imageId)
    if (marker.isEmpty() || imageId in extractNoteInlineImageIds(content)) {
        return NoteTextInsertion(content, content.length)
    }
    if (insertionIndex == null) {
        val updated = appendMissingNoteImageReferences(content, listOf(imageId))
        return NoteTextInsertion(updated, updated.length)
    }

    val cursor = insertionIndex.coerceIn(0, content.length)
    val before = content.substring(0, cursor)
    val after = content.substring(cursor)
    val prefix = if (before.isNotEmpty() && !before.endsWith('\n')) "\n" else ""
    val suffix = if (after.isNotEmpty() && !after.startsWith('\n')) "\n" else ""
    val inserted = prefix + marker + suffix
    val updated = before + inserted + after
    return NoteTextInsertion(updated, before.length + prefix.length + marker.length)
}

internal fun removeNoteImageReference(content: String, imageId: String): String {
    val normalizedId = imageId.trim()
    if (normalizedId.isEmpty()) return content
    val escapedId = Regex.escape(normalizedId)
    val markerPattern = "!\\[[^\\]]*]\\(monica-image://$escapedId\\)"
    return content
        .replaceFirst(Regex("\\n?$markerPattern\\n?"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trimEnd()
}

internal fun notePlainPreview(content: String): String = content
    .replace(Regex("```[\\s\\S]*?```"), " ")
    .replace(Regex("`([^`]*)`"), "$1")
    .replace(NOTE_INLINE_IMAGE_REGEX, " ")
    .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
    .replace(Regex("^(#{1,6})\\s*", setOf(RegexOption.MULTILINE)), "")
    .replace(Regex("^\\s*(?:[-*+]\\s+)?\\[\\s*[xX ]\\s*]\\s*", setOf(RegexOption.MULTILINE)), "")
    .replace(Regex("^\\s*[-*+]\\s+", setOf(RegexOption.MULTILINE)), "")
    .replace(Regex("^\\s*\\d+\\.\\s+", setOf(RegexOption.MULTILINE)), "")
    .replace(Regex("^\\s*>\\s?", setOf(RegexOption.MULTILINE)), "")
    .replace(Regex("[*_~]"), "")
    .replace(Regex("[ \\t]+"), " ")
    .replace(Regex("\\n{2,}"), "\n")
    .trim()

internal fun resolveNoteTitle(title: String, content: String, untitled: String = "无标题"): String {
    val explicit = title.lineSequence().map(String::trim).firstOrNull(String::isNotBlank)
    if (explicit != null) return explicit
    return notePlainPreview(content)
        .lineSequence()
        .map(String::trim)
        .firstOrNull(String::isNotBlank)
        ?.take(100)
        .orEmpty()
        .ifBlank { untitled }
}

internal fun toggleNoteTaskLine(content: String, lineIndex: Int, checked: Boolean): String? {
    if (lineIndex < 0) return null
    val lines = content.lines().toMutableList()
    if (lineIndex >= lines.size) return null
    val pattern = Regex("^(\\s*(?:[-*+]\\s+)?)\\[\\s*([xX ])\\s*]((?:\\s.*)?)$")
    val match = pattern.find(lines[lineIndex]) ?: return null
    val marker = if (checked) "[x]" else "[ ]"
    lines[lineIndex] = match.groupValues[1] + marker + match.groupValues[3]
    return lines.joinToString("\n")
}

internal fun applyMarkdownAction(field: TextFieldValue, action: MarkdownEditorAction): TextFieldValue = when (action) {
    MarkdownEditorAction.LIST -> insertMarkdownPrefix(field, "- ")
    MarkdownEditorAction.CHECKBOX -> insertMarkdownPrefix(field, "[ ] ")
    MarkdownEditorAction.HEADING -> insertMarkdownPrefix(field, "# ")
    MarkdownEditorAction.QUOTE -> insertMarkdownPrefix(field, "> ")
    MarkdownEditorAction.BOLD -> wrapMarkdownSelection(field, "**", "**")
    MarkdownEditorAction.ITALIC -> wrapMarkdownSelection(field, "*", "*")
    MarkdownEditorAction.UNDERLINE -> wrapMarkdownSelection(field, "_", "_")
    MarkdownEditorAction.STRIKE -> wrapMarkdownSelection(field, "~~", "~~")
    MarkdownEditorAction.CODE_BLOCK -> wrapMarkdownSelection(field, "```\n", "\n```")
    MarkdownEditorAction.IMAGE -> field
}

private fun insertMarkdownPrefix(field: TextFieldValue, prefix: String): TextFieldValue {
    val start = field.selection.start.coerceIn(0, field.text.length)
    val end = field.selection.end.coerceIn(0, field.text.length)
    val replacement = prefix + field.text.substring(start, end)
    val updated = field.text.substring(0, start) + replacement + field.text.substring(end)
    return field.copy(text = updated, selection = TextRange(start + replacement.length))
}

private fun wrapMarkdownSelection(field: TextFieldValue, prefix: String, suffix: String): TextFieldValue {
    val start = field.selection.start.coerceIn(0, field.text.length)
    val end = field.selection.end.coerceIn(0, field.text.length)
    val selected = field.text.substring(start, end).ifBlank { "text" }
    val replacement = prefix + selected + suffix
    val updated = field.text.substring(0, start) + replacement + field.text.substring(end)
    return field.copy(
        text = updated,
        selection = TextRange(start + prefix.length, start + prefix.length + selected.length),
    )
}
