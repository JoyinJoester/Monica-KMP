package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun MarkdownPreview(content: String, modifier: Modifier = Modifier) {
    val blocks = remember(content) { parseMarkdown(content) }
    Column(
        modifier = modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> Text(
                    inlineMarkdown(block.text),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleLarge
                        else -> MaterialTheme.typography.titleMedium
                    },
                    fontWeight = FontWeight.SemiBold,
                )
                is MarkdownBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("•", color = MaterialTheme.colorScheme.primary)
                    Text(inlineMarkdown(block.text), modifier = Modifier.weight(1f))
                }
                is MarkdownBlock.Check -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = block.checked, onCheckedChange = null, enabled = false)
                    Text(inlineMarkdown(block.text), modifier = Modifier.weight(1f))
                }
                is MarkdownBlock.Quote -> Text(
                    inlineMarkdown(block.text),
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
                is MarkdownBlock.Paragraph -> Text(inlineMarkdown(block.text))
                MarkdownBlock.Spacer -> androidx.compose.foundation.layout.Spacer(Modifier.padding(2.dp))
            }
        }
    }
}

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Bullet(val text: String) : MarkdownBlock
    data class Check(val checked: Boolean, val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data object Spacer : MarkdownBlock
}

private fun parseMarkdown(content: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val codeLines = mutableListOf<String>()
    var inCode = false
    content.lines().forEach { raw ->
        val line = raw.trimEnd()
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                result += MarkdownBlock.Code(codeLines.joinToString("\n"))
                codeLines.clear()
            }
            inCode = !inCode
            return@forEach
        }
        if (inCode) {
            codeLines += raw
            return@forEach
        }
        val trimmed = line.trimStart()
        result += when {
            trimmed.isBlank() -> MarkdownBlock.Spacer
            trimmed.startsWith("### ") -> MarkdownBlock.Heading(3, trimmed.removePrefix("### "))
            trimmed.startsWith("## ") -> MarkdownBlock.Heading(2, trimmed.removePrefix("## "))
            trimmed.startsWith("# ") -> MarkdownBlock.Heading(1, trimmed.removePrefix("# "))
            trimmed.startsWith("- [x] ", true) -> MarkdownBlock.Check(true, trimmed.drop(6))
            trimmed.startsWith("- [ ] ") -> MarkdownBlock.Check(false, trimmed.drop(6))
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> MarkdownBlock.Bullet(trimmed.drop(2))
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
                text[index] == '`' -> {
                    val end = text.indexOf('`', index + 1)
                    if (end > index) {
                        pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground, color = onSurface))
                        append(text.substring(index + 1, end))
                        pop()
                        index = end + 1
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
                else -> append(text[index++])
            }
        }
    }
}
