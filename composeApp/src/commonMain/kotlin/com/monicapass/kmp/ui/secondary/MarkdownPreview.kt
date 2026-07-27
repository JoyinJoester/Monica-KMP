package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons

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
) {
    val blocks = remember(content) { parseMarkdown(content) }
    val visibleBlocks = remember(blocks, maxBlocks) { blocks.take(maxBlocks.coerceAtLeast(0)) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        visibleBlocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> Text(
                    highlightedMarkdown(block.text, searchQuery),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleLarge
                        else -> MaterialTheme.typography.titleMedium
                    },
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

                is MarkdownBlock.Code -> Text(
                    block.text,
                    modifier = Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                is MarkdownBlock.Image -> {
                    val bitmap = imageBitmaps[block.imageId]
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = block.alt.ifBlank { "笔记图片" },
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
                                    Text(block.alt.ifBlank { "笔记图片" })
                                    Text(
                                        "图片数据暂不可用",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                is MarkdownBlock.Paragraph -> Text(highlightedMarkdown(block.text, searchQuery))
                MarkdownBlock.Divider -> HorizontalDivider()
                MarkdownBlock.Spacer -> Spacer(Modifier.height(4.dp))
            }
        }
        if (blocks.size > visibleBlocks.size) {
            Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Bullet(val text: String) : MarkdownBlock
    data class Ordered(val number: Int, val text: String) : MarkdownBlock
    data class Check(val lineIndex: Int, val checked: Boolean, val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    data class Image(val imageId: String, val alt: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data object Divider : MarkdownBlock
    data object Spacer : MarkdownBlock
}

private val imageLineRegex = Regex("^!\\[([^\\]]*)]\\(monica-image://([^\\)\\s]+)\\)$")
private val taskLineRegex = Regex("^(?:[-*+]\\s+)?\\[\\s*([xX ])\\s*]\\s*(.*)$")
private val orderedLineRegex = Regex("^(\\d+)\\.\\s+(.*)$")

private fun parseMarkdown(content: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val codeLines = mutableListOf<String>()
    var inCode = false
    content.lines().forEachIndexed { lineIndex, raw ->
        val line = raw.trimEnd()
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                result += MarkdownBlock.Code(codeLines.joinToString("\n"))
                codeLines.clear()
            }
            inCode = !inCode
            return@forEachIndexed
        }
        if (inCode) {
            codeLines += raw
            return@forEachIndexed
        }
        val trimmed = line.trimStart()
        val imageMatch = imageLineRegex.matchEntire(trimmed)
        val taskMatch = taskLineRegex.matchEntire(trimmed)
        val orderedMatch = orderedLineRegex.matchEntire(trimmed)
        result += when {
            trimmed.isBlank() -> MarkdownBlock.Spacer
            imageMatch != null -> MarkdownBlock.Image(
                imageId = imageMatch.groupValues[2].trim(),
                alt = imageMatch.groupValues[1].trim(),
            )
            trimmed.matches(Regex("^([-*_])\\1{2,}$")) -> MarkdownBlock.Divider
            trimmed.startsWith("### ") -> MarkdownBlock.Heading(3, trimmed.removePrefix("### "))
            trimmed.startsWith("## ") -> MarkdownBlock.Heading(2, trimmed.removePrefix("## "))
            trimmed.startsWith("# ") -> MarkdownBlock.Heading(1, trimmed.removePrefix("# "))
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
            trimmed.startsWith("> ") -> MarkdownBlock.Quote(trimmed.drop(2))
            else -> MarkdownBlock.Paragraph(trimmed)
        }
    }
    if (codeLines.isNotEmpty()) result += MarkdownBlock.Code(codeLines.joinToString("\n"))
    return result
}

@Composable
private fun inlineMarkdown(text: String): AnnotatedString {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHighest
    return buildAnnotatedString {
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
                    if (end > index) {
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
                        pushStyle(SpanStyle(color = primary, textDecoration = TextDecoration.Underline))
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
}

internal fun highlightSearchText(text: String, query: String, active: Boolean = true): AnnotatedString {
    if (!active || query.isBlank()) return AnnotatedString(text)
    val builder = AnnotatedString.Builder(text)
    val normalizedQuery = query.trim()
    var start = text.indexOf(normalizedQuery, ignoreCase = true)
    while (start >= 0) {
        builder.addStyle(
            SpanStyle(background = Color(0x66FFD54F)),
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
    val builder = AnnotatedString.Builder()
    builder.append(base)
    val normalizedQuery = query.trim()
    var start = base.text.indexOf(normalizedQuery, ignoreCase = true)
    while (start >= 0) {
        builder.addStyle(
            SpanStyle(background = Color(0x66FFD54F)),
            start = start,
            end = start + normalizedQuery.length,
        )
        val nextStart = start + normalizedQuery.length
        start = if (nextStart < base.text.length) base.text.indexOf(normalizedQuery, nextStart, ignoreCase = true) else -1
    }
    return builder.toAnnotatedString()
}
