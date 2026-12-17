package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.ui.icons.MonicaIcons

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MarkdownPreview(
    content: String,
    modifier: Modifier = Modifier,
    imageBitmaps: Map<String, ImageBitmap> = emptyMap(),
    onInlineImageClick: ((String) -> Unit)? = null,
    onTaskItemToggle: ((lineIndex: Int, checked: Boolean) -> Unit)? = null,
    searchQuery: String = "",
    maxBlocks: Int = Int.MAX_VALUE,
    imageHeight: Dp = 240.dp,
    desktopExtensions: Boolean = false,
    preparedBlocks: List<MarkdownBlock>? = null,
) {
    val bring = remember { BringIntoViewRequester() }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val blocks = preparedBlocks ?: remember(content, desktopExtensions) { parseMarkdown(content, desktopExtensions) }
    val visibleBlocks = remember(blocks, maxBlocks) { blocks.take(maxBlocks.coerceAtLeast(0)) }
    val firstMatch = remember(visibleBlocks, searchQuery) { if (searchQuery.isBlank()) -1 else visibleBlocks.indexOfFirst { it.searchText().contains(searchQuery, ignoreCase = true) } }
    LaunchedEffect(content, searchQuery, firstMatch) { if (firstMatch >= 0) { delay(120); bring.bringIntoView() } }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        visibleBlocks.forEachIndexed { index, block ->
            Box(if (index == firstMatch) Modifier.bringIntoViewRequester(bring) else Modifier) {
            when (block) {
                is MarkdownBlock.Heading -> Text(
                    highlightedMarkdown(block.text, searchQuery),
                    style = MaterialTheme.typography.titleLarge,
                    fontSize = (28 - 2 * block.level).coerceAtLeast(16).sp,
                    fontWeight = FontWeight.SemiBold,
                )

                is MarkdownBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("•", color = MaterialTheme.colorScheme.primary)
                    Text(highlightedMarkdown(block.text, searchQuery), modifier = Modifier.weight(1f))
                }

                is MarkdownBlock.Ordered -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${block.number}.", color = MaterialTheme.colorScheme.primary)
                    Text(highlightedMarkdown(block.text, searchQuery), modifier = Modifier.weight(1f))
                }

                is MarkdownBlock.Check -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = block.checked,
                        onCheckedChange = onTaskItemToggle?.let { callback ->
                            { checked -> callback(block.lineIndex, checked) }
                        },
                        enabled = onTaskItemToggle != null,
                        // A null callback leaves Material3's visual checkbox without semantics.
                        // Expose the saved state without installing a write or click action.
                        modifier = if (onTaskItemToggle == null) Modifier.semantics {
                            role = Role.Checkbox
                            toggleableState = if (block.checked) ToggleableState.On else ToggleableState.Off
                            disabled()
                        } else Modifier,
                    )
                    Text(
                        highlightedMarkdown(block.text, searchQuery),
                        modifier = Modifier.weight(1f),
                        textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (block.checked) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }

                is MarkdownBlock.Quote -> Text(
                    highlightedMarkdown(block.text, searchQuery),
                    modifier = Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontStyle = FontStyle.Italic,
                )

                is MarkdownBlock.Code -> {
                    var expanded by remember(block.text) { mutableStateOf(false) }
                    val lines = block.text.lines()
                    val collapsible = lines.size > 6 || block.text.length > 260
                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(Res.string.migration_notes_legacy_ui_code_block_lines, lines.size), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                TextButton(onClick = { scope.launch { clipboard.copySensitive(block.text) } }) { Text(stringResource(Res.string.migration_notes_copy)) }
                                if (collapsible) TextButton(onClick = { expanded = !expanded }) { Text(stringResource(if (expanded) Res.string.migration_notes_collapse else Res.string.migration_notes_expand)) }
                            }
                            val colors = MaterialTheme.colorScheme
                            Text(
                                highlightSearchText(
                                    text = if (collapsible && !expanded) lines.take(4).joinToString("\n").take(260) else block.text,
                                    query = searchQuery,
                                    highlightBackground = colors.tertiaryContainer,
                                    highlightForeground = colors.onTertiaryContainer,
                                ),
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurface,
                            )
                        }
                    }
                }

                is MarkdownBlock.Image -> {
                    val bitmap = imageBitmaps[block.imageId]
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = block.alt.ifBlank { stringResource(Res.string.migration_notes_section_photos) },
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(max = imageHeight)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable(enabled = onInlineImageClick != null) {
                                    onInlineImageClick?.invoke(block.imageId)
                                },
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    MonicaIcons.Action.image,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(block.alt.ifBlank { stringResource(Res.string.migration_notes_section_photos) })
                                    Text(
                                        stringResource(Res.string.migration_notes_photo_file_missing_or_empty),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                is MarkdownBlock.Paragraph -> Text(highlightedMarkdown(block.text, searchQuery))
                is MarkdownBlock.Table -> {
                    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        (listOf(block.header) + block.rows).forEachIndexed { rowIndex, cells ->
                            Row(Modifier.background(if (rowIndex == 0) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)) {
                                cells.forEach { cell ->
                                    Text(highlightedMarkdown(cell, searchQuery), Modifier.width(160.dp).padding(10.dp),
                                        fontWeight = if (rowIndex == 0) FontWeight.SemiBold else FontWeight.Normal)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
                MarkdownBlock.Divider -> HorizontalDivider()
                MarkdownBlock.Spacer -> Spacer(Modifier.height(4.dp))
            }
            }
        }
        if (blocks.size > visibleBlocks.size) {
            Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Bullet(val text: String) : MarkdownBlock
    data class Ordered(val number: Int, val text: String) : MarkdownBlock
    data class Check(val lineIndex: Int, val checked: Boolean, val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    data class Image(val imageId: String, val alt: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data object Divider : MarkdownBlock
    data object Spacer : MarkdownBlock
}

private val imageLineRegex = Regex("^!\\[([^\\]]*)]\\(monica-image://([^\\)\\s]+)\\)$")
private val taskLineRegex = Regex("^(?:[-*+]\\s+)?\\[\\s*([xX ])\\s*]\\s*(.*)$")
private val orderedLineRegex = Regex("^(\\d+)\\.\\s+(.*)$")
private val dividerLineRegex = Regex("^([-*_])\\1{2,}$")
private val tableSeparatorRegex = Regex(":?-{3,}:?")

internal fun parseMarkdown(content: String, desktopExtensions: Boolean = false): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val lines = content.lines()
    var lineIndex = 0
    while (lineIndex < lines.size) {
        val raw = lines[lineIndex]
        val trimmed = raw.trim()
        if (trimmed.startsWith("```") || desktopExtensions && trimmed.startsWith("~~~")) {
            val fence = if (trimmed.startsWith("~~~")) "~~~" else "```"
            var closing = lineIndex + 1
            while (closing < lines.size && !lines[closing].trim().startsWith(fence)) closing++
            if (closing == lines.size) {
                // Like Android, an unfinished fence stays literal and later lines still parse.
                result += MarkdownBlock.Paragraph(raw)
                lineIndex++
            } else {
                result += MarkdownBlock.Code(lines.subList(lineIndex + 1, closing).joinToString("\n"))
                lineIndex = closing + 1
            }
            continue
        }
        if (desktopExtensions && '|' in raw && lineIndex+1 < lines.size) {
            val header = splitDesktopMarkdownTableRow(raw)
            val separator = splitDesktopMarkdownTableRow(lines[lineIndex+1])
            if (header.size in 1..64 && header.size == separator.size && separator.all { it.matches(tableSeparatorRegex) }) {
                val rows = mutableListOf<List<String>>()
                lineIndex += 2
                while (lineIndex < lines.size && '|' in lines[lineIndex] && lines[lineIndex].isNotBlank()) {
                    val values = splitDesktopMarkdownTableRow(lines[lineIndex])
                    rows += List(header.size) { values.getOrElse(it) { "" } }
                    lineIndex++
                }
                result += MarkdownBlock.Table(header, rows)
                continue
            }
        }
        val imageMatch = imageLineRegex.matchEntire(trimmed)
        val taskMatch = taskLineRegex.matchEntire(trimmed)
        val orderedMatch = orderedLineRegex.matchEntire(trimmed)
        result += when {
            trimmed.isBlank() -> MarkdownBlock.Spacer
            imageMatch != null -> MarkdownBlock.Image(
                imageId = imageMatch.groupValues[2].trim(),
                alt = imageMatch.groupValues[1].trim(),
            )
            dividerLineRegex.matches(trimmed) -> MarkdownBlock.Divider
            trimmed.startsWith("#") -> {
                val level = trimmed.takeWhile { it == '#' }.length.coerceIn(1, 6)
                MarkdownBlock.Heading(level, trimmed.drop(level).trim())
            }
            taskMatch != null -> MarkdownBlock.Check(
                lineIndex = lineIndex,
                checked = taskMatch.groupValues[1].equals("x", ignoreCase = true),
                text = taskMatch.groupValues[2],
            )
            orderedMatch != null -> MarkdownBlock.Ordered(
                number = orderedMatch.groupValues[1].toIntOrNull() ?: 1,
                text = orderedMatch.groupValues[2],
            )
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> {
                MarkdownBlock.Bullet(trimmed.drop(2))
            }
            trimmed.startsWith(">") -> MarkdownBlock.Quote(trimmed.dropWhile { it == '>' }.trim())
            else -> MarkdownBlock.Paragraph(raw)
        }
        lineIndex++
    }
    return result
}

@Composable
private fun inlineMarkdown(text: String): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return remember(text, colors.onSurface, colors.primary, colors.surfaceContainerHighest) {
        buildInlineMarkdown(text, colors.onSurface, colors.primary, colors.surfaceContainerHighest)
    }
}

private val bareMarkdownUrl = Regex("(https?://[\\w-]+(\\.[\\w-]+)+[\\w.,@?^=%&:/~+#-]*[\\w@?^=%&/~+#-])")

internal fun buildInlineMarkdown(text: String, onSurface: Color, primary: Color, codeBackground: Color): AnnotatedString {
    val base = buildAnnotatedString {
        var index = 0
        while (index < text.length) {
            when {
                text.startsWith("**", index) -> {
                    val end = text.indexOf("**", index + 2)
                    if (end > index) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(text.substring(index + 2, end))
                        pop()
                        index = end + 2
                    } else append(text[index++])
                }
                text.startsWith("~~", index) -> {
                    val end = text.indexOf("~~", index + 2)
                    if (end > index) {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                        append(text.substring(index + 2, end))
                        pop()
                        index = end + 2
                    } else append(text[index++])
                }
                text[index] == '`' -> {
                    val end = text.indexOf('`', index + 1)
                    if (end > index + 1) {
                        pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground, color = onSurface))
                        append(text.substring(index + 1, end))
                        pop()
                        index = end + 1
                    } else append(text[index++])
                }
                text[index] == '[' -> {
                    val labelEnd = text.indexOf(']', index + 1)
                    val targetStart = if (labelEnd >= 0) text.indexOf('(', labelEnd + 1) else -1
                    val targetEnd = if (targetStart >= 0) text.indexOf(')', targetStart + 1) else -1
                    if (labelEnd > index && targetStart == labelEnd + 1 && targetEnd > targetStart) {
                        val target = text.substring(targetStart + 1, targetEnd)
                        val supported = target.startsWith("https://", true) || target.startsWith("http://", true) || target.startsWith("mailto:", true)
                        if (supported) pushLink(LinkAnnotation.Url(target, TextLinkStyles(style = SpanStyle(color = primary, textDecoration = TextDecoration.Underline))))
                        else pushStyle(SpanStyle(color = primary, textDecoration = TextDecoration.Underline))
                        append(text.substring(index + 1, labelEnd))
                        pop()
                        index = targetEnd + 1
                    } else append(text[index++])
                }
                text[index] == '*' -> {
                    val end = text.indexOf('*', index + 1)
                    if (end > index) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(text.substring(index + 1, end))
                        pop()
                        index = end + 1
                    } else append(text[index++])
                }
                text[index] == '_' -> {
                    val end = text.indexOf('_', index + 1)
                    if (end > index) {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                        append(text.substring(index + 1, end))
                        pop()
                        index = end + 1
                    } else append(text[index++])
                }
                else -> append(text[index++])
            }
        }
    }
    val builder = AnnotatedString.Builder(base)
    bareMarkdownUrl.findAll(base.text).forEach { match ->
        val start = match.range.first
        val end = match.range.last + 1
        if (base.getLinkAnnotations(start, end).isEmpty()) {
            builder.addLink(LinkAnnotation.Url(match.value,
                TextLinkStyles(style = SpanStyle(color = primary, textDecoration = TextDecoration.Underline))), start, end)
        }
    }
    return builder.toAnnotatedString()
}

internal fun highlightSearchText(
    text: String,
    query: String,
    active: Boolean = true,
    highlightBackground: Color = Color(0x66FFD54F),
    highlightForeground: Color = Color.Unspecified,
): AnnotatedString {
    if (!active || query.isBlank()) return AnnotatedString(text)
    val builder = AnnotatedString.Builder(text)
    val normalizedQuery = query.trim()
    var start = text.indexOf(normalizedQuery, ignoreCase = true)
    while (start >= 0) {
        builder.addStyle(
            SpanStyle(background = highlightBackground, color = highlightForeground),
            start = start,
            end = start + normalizedQuery.length,
        )
        val nextStart = start + normalizedQuery.length
        start = if (nextStart < text.length) text.indexOf(normalizedQuery, nextStart, ignoreCase = true) else -1
    }
    return builder.toAnnotatedString()
}

@Composable
private fun highlightedMarkdown(text: String, query: String): AnnotatedString {
    val base = inlineMarkdown(text)
    if (query.isBlank()) return base
    val colors = MaterialTheme.colorScheme
    val builder = AnnotatedString.Builder()
    builder.append(base)
    val normalizedQuery = query.trim()
    var start = base.text.indexOf(normalizedQuery, ignoreCase = true)
    while (start >= 0) {
        builder.addStyle(
            SpanStyle(background = colors.tertiaryContainer, color = colors.onTertiaryContainer),
            start = start,
            end = start + normalizedQuery.length,
        )
        val nextStart = start + normalizedQuery.length
        start = if (nextStart < base.text.length) base.text.indexOf(normalizedQuery, nextStart, ignoreCase = true) else -1
    }
    return builder.toAnnotatedString()
}

private fun MarkdownBlock.searchText(): String = when (this) {
    is MarkdownBlock.Heading -> text
    is MarkdownBlock.Bullet -> text
    is MarkdownBlock.Ordered -> text
    is MarkdownBlock.Check -> text
    is MarkdownBlock.Quote -> text
    is MarkdownBlock.Code -> text
    is MarkdownBlock.Image -> alt
    is MarkdownBlock.Paragraph -> text
    is MarkdownBlock.Table -> (header + rows.flatten()).joinToString(" ")
    else -> ""
}

/** Pipes inside inline code or escaped with a backslash belong to the cell. */
internal fun splitDesktopMarkdownTableRow(line: String): List<String> {
    val text = line.trim().removePrefix("|").removeSuffix("|")
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var index = 0
    var codeTicks = 0
    while (index < text.length) {
        when {
            text[index] == '\\' && text.getOrNull(index+1) == '|' -> { cell.append('|'); index += 2 }
            text[index] == '`' -> {
                var end = index
                while (end < text.length && text[end] == '`') end++
                val ticks = end-index
                if (codeTicks == 0) codeTicks = ticks else if (codeTicks == ticks) codeTicks = 0
                cell.append(text.substring(index,end)); index = end
            }
            text[index] == '|' && codeTicks == 0 -> { cells += cell.toString().trim(); cell.clear(); index++ }
            else -> { cell.append(text[index]); index++ }
        }
    }
    cells += cell.toString().trim()
    return cells
}
