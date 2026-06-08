package org.twonote.plugins.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * RED phase tests for [InlineRenderer].
 *
 * These tests define the expected behavior of InlineRenderer.render() which
 * does not exist yet. They will fail to compile until the implementation is
 * written in a subsequent task.
 *
 * InlineRenderer.render(text: String, blockType: BlockType): AnnotatedString
 * must handle **bold** and `code` inline formatting, with block-level styles
 * varying by [BlockType].
 */
class InlineRendererTest {

    @Test
    fun `plain text paragraph renders without any inline styles`() {
        val result = InlineRenderer.render("Hello", BlockType.PARAGRAPH)
        assertEquals("Hello", result.text)
        // No bold or code spans — just plain bodyLarge text
        assertTrue(result.spanStyles.none { it.item.fontWeight == FontWeight.Bold })
        assertTrue(result.spanStyles.none { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `bold text in paragraph`() {
        val result = InlineRenderer.render("**bold** text", BlockType.PARAGRAPH)
        // Delimiters stripped; "bold" gets Bold weight
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun `code snippet in paragraph`() {
        val result = InlineRenderer.render("`code` snippet", BlockType.PARAGRAPH)
        // "code" gets Monospace font + background
        assertTrue(result.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `bold text in heading1`() {
        val result = InlineRenderer.render("**bold**", BlockType.HEADING1)
        assertEquals("bold", result.text)
        // Bold applied from both inline formatting and block-level heading style
        val boldSpans = result.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
        assertTrue(boldSpans.isNotEmpty())
    }

    @Test
    fun `nested bold containing inline code`() {
        val result = InlineRenderer.render("**bold and `code`**", BlockType.PARAGRAPH)
        // The outer bold wraps everything including the inner code span
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(result.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `unmatched bold delimiter degrades gracefully`() {
        val result = InlineRenderer.render("unmatched **bold", BlockType.PARAGRAPH)
        assertEquals("unmatched **bold", result.text)
        // Stray ** is rendered literally — no bold applied
        assertTrue(result.spanStyles.none { it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun `unmatched code delimiter degrades gracefully`() {
        val result = InlineRenderer.render("`unmatched code", BlockType.PARAGRAPH)
        assertEquals("`unmatched code", result.text)
        // Stray backtick is rendered literally — no code span
        assertTrue(result.spanStyles.none { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `blockquote text renders with italic`() {
        val result = InlineRenderer.render("> quote", BlockType.BLOCKQUOTE)
        // Block-level italic style applied per existing MarkdownLayer behavior
        assertTrue(result.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
    }

    @Test
    fun `multiple bold segments`() {
        val result = InlineRenderer.render("**two** **bold**", BlockType.PARAGRAPH)
        assertEquals("two bold", result.text)
        // Two separate bold spans, not one merged span
        val boldSpans = result.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
        assertEquals(2, boldSpans.size)
    }

    @Test
    fun `double backtick renders literally`() {
        val result = InlineRenderer.render("``code``", BlockType.PARAGRAPH)
        assertEquals("``code``", result.text)
        // Double backtick pair does NOT create a code span
        assertTrue(result.spanStyles.none { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `bullet list style preserves inline formatting`() {
        val result = InlineRenderer.render("- **bold** item", BlockType.BULLET_LIST)
        // Inline bold still works within a bullet list block
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
    }
}
