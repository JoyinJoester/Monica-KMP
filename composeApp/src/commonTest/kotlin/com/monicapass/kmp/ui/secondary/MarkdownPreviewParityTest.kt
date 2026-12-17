package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MarkdownPreviewParityTest {
    @Test fun allSixHeadingLevelsAndNoSpaceMatchAndroid() {
        val blocks = parseMarkdown((1..6).joinToString("\n") { "#".repeat(it) + "Level $it" })
        assertEquals((1..6).map { MarkdownBlock.Heading(it, "Level $it") }, blocks)
        assertEquals(listOf(MarkdownBlock.Heading(6, "# Capped")), parseMarkdown("####### Capped"))
    }

    @Test fun repeatedQuoteMarkersAreRemovedWithoutRequiringASpace() {
        assertEquals(listOf(MarkdownBlock.Quote("Quote"), MarkdownBlock.Quote("Compact")),
            parseMarkdown(">>> Quote\n>Compact"))
    }

    @Test fun unfinishedFenceRemainsLiteralAndDoesNotEatLaterBlocks() {
        assertEquals(listOf(MarkdownBlock.Paragraph("  ```kotlin  "), MarkdownBlock.Heading(4, "Heading"),
            MarkdownBlock.Check(2, true, "Task")), parseMarkdown("  ```kotlin  \n#### Heading\n- [x] Task"))
        assertEquals("  ```kotlin  ", inline("  ```kotlin  ").text)
    }

    @Test fun closedFenceRetainsWhitespaceAndTaskUsesOriginalSourceLine() {
        assertEquals(listOf(MarkdownBlock.Code("  val x = 1  \n\n# literal"), MarkdownBlock.Check(5, false, "Later")),
            parseMarkdown("```kotlin\n  val x = 1  \n\n# literal\n```\n- [ ] Later"))
        assertEquals(listOf(MarkdownBlock.Paragraph("  plain  ")), parseMarkdown("  plain  "))
    }

    @Test fun bareUrlsExcludeTrailingPunctuationAndUseRenderedTextOffsets() {
        val text = inline("**See** https://example.com/path, then http://example.org/help.")
        assertEquals("See https://example.com/path, then http://example.org/help.", text.text)
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(listOf("https://example.com/path", "http://example.org/help"), links.map { assertIs<LinkAnnotation.Url>(it.item).url })
        links.forEach { assertEquals(assertIs<LinkAnnotation.Url>(it.item).url, text.text.substring(it.start, it.end)) }
    }

    @Test fun explicitUrlLabelsDoNotReceiveADuplicateBareLink() {
        val text = inline("[https://example.com/a](https://other.example/b) and [Mail](mailto:hello@example.com)")
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(2, links.size)
        assertEquals("https://other.example/b", assertIs<LinkAnnotation.Url>(links.first().item).url)
        assertEquals("mailto:hello@example.com", assertIs<LinkAnnotation.Url>(links.last().item).url)
    }

    @Test fun orderedItemsImagesAndCheckedTaskRemainAvailable() {
        val blocks = parseMarkdown("2. Second\n![Alt](monica-image://image-id)\n- [X] Done")
        assertEquals(MarkdownBlock.Ordered(2, "Second"), blocks[0])
        assertEquals(MarkdownBlock.Image("image-id", "Alt"), blocks[1])
        assertTrue(assertIs<MarkdownBlock.Check>(blocks[2]).checked)
    }

    @Test fun bareUrlsUseThemePrimaryColor() {
        val customPrimary = Color(0xFF1F6E43)
        val text = buildInlineMarkdown("Visit https://example.com/docs now", Color.Black, customPrimary, Color.LightGray)
        val link = assertIs<LinkAnnotation.Url>(text.getLinkAnnotations(0, text.length).single().item)
        assertEquals("https://example.com/docs", link.url)
        assertEquals(customPrimary, link.styles?.style?.color)
    }

    @Test fun highlightSearchTextAppliesThemeColorsAndKeepsDefaultCompatibility() {
        val customBg = Color(0xFFEADDFF)
        val customFg = Color(0xFF21005D)
        val themed = highlightSearchText("Alpha beta ALPHA", "alpha", highlightBackground = customBg, highlightForeground = customFg)
        assertEquals(2, themed.spanStyles.size)
        themed.spanStyles.forEach { range ->
            assertEquals(customBg, range.item.background)
            assertEquals(customFg, range.item.color)
        }
        val fallback = highlightSearchText("Alpha", "alpha")
        assertEquals(1, fallback.spanStyles.size)
    }

    private fun inline(text: String) = buildInlineMarkdown(text, Color.Black, Color.Blue, Color.LightGray)
}
