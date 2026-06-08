package org.twonote.plugins.markdown

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkdownLexerTest {

    // ── tokenizeInline ─────────────────────────────────────────────────────────

    @Test
    fun `plain text produces single NORMAL segment`() {
        val result = tokenizeInline("hello")
        assertEquals(listOf(InlineTag.NORMAL to "hello"), result)
    }

    @Test
    fun `bold text produces MUTED BOLD MUTED segments`() {
        val result = tokenizeInline("**bold**")
        assertEquals(
            listOf(
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "bold",
                InlineTag.MUTED to "**",
            ),
            result,
        )
    }

    @Test
    fun `code snippet produces MUTED CODE MUTED segments`() {
        val result = tokenizeInline("`code`")
        assertEquals(
            listOf(
                InlineTag.MUTED to "`",
                InlineTag.CODE to "code",
                InlineTag.MUTED to "`",
            ),
            result,
        )
    }

    @Test
    fun `mixed text with bold and code`() {
        val result = tokenizeInline("a **b** `c` d")
        assertEquals(
            listOf(
                InlineTag.NORMAL to "a ",
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "b",
                InlineTag.MUTED to "**",
                InlineTag.NORMAL to " ",
                InlineTag.MUTED to "`",
                InlineTag.CODE to "c",
                InlineTag.MUTED to "`",
                InlineTag.NORMAL to " d",
            ),
            result,
        )
    }

    @Test
    fun `bold containing inline code`() {
        val result = tokenizeInline("**bold `code` inside**")
        assertEquals(
            listOf(
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "bold ",
                InlineTag.MUTED to "`",
                InlineTag.CODE to "code",
                InlineTag.MUTED to "`",
                InlineTag.BOLD to " inside",
                InlineTag.MUTED to "**",
            ),
            result,
        )
    }

    @Test
    fun `multiple bold segments`() {
        val result = tokenizeInline("**two** **bold**")
        assertEquals(
            listOf(
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "two",
                InlineTag.MUTED to "**",
                InlineTag.NORMAL to " ",
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "bold",
                InlineTag.MUTED to "**",
            ),
            result,
        )
    }

    @Test
    fun `multiple code segments`() {
        val result = tokenizeInline("`a` and `b`")
        assertEquals(
            listOf(
                InlineTag.MUTED to "`",
                InlineTag.CODE to "a",
                InlineTag.MUTED to "`",
                InlineTag.NORMAL to " and ",
                InlineTag.MUTED to "`",
                InlineTag.CODE to "b",
                InlineTag.MUTED to "`",
            ),
            result,
        )
    }

    @Test
    fun `unmatched bold delimiter renders as normal text`() {
        val result = tokenizeInline("unmatched **bold")
        assertEquals(
            listOf(InlineTag.NORMAL to "unmatched **bold"),
            result,
        )
    }

    @Test
    fun `unmatched code delimiter renders as normal text`() {
        val result = tokenizeInline("`unmatched")
        assertEquals(
            listOf(InlineTag.NORMAL to "`unmatched"),
            result,
        )
    }

    @Test
    fun `text starting and ending with bold`() {
        val result = tokenizeInline("**start** middle **end**")
        assertEquals(
            listOf(
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "start",
                InlineTag.MUTED to "**",
                InlineTag.NORMAL to " middle ",
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "end",
                InlineTag.MUTED to "**",
            ),
            result,
        )
    }

    @Test
    fun `double backtick renders literally as normal text`() {
        val result = tokenizeInline("``code``")
        assertEquals(
            listOf(InlineTag.NORMAL to "``code``"),
            result,
        )
    }

    @Test
    fun `empty string produces empty list`() {
        val result = tokenizeInline("")
        assertTrue(result.isEmpty())
    }

    @Test
    fun `segments reconstruct the original text`() {
        val texts = listOf(
            "",
            "hello",
            "**bold**",
            "`code`",
            "a **b** `c` d",
            "**nested `code` inside**",
            "unmatched **bold",
            "`unmatched",
            "``double`` backtick",
            "**two** **bold**",
            "`a` `b` `c`",
        )
        for (text in texts) {
            val joined = tokenizeInline(text).joinToString("") { it.second }
            assertEquals(text, joined, "Concatenating segments must reconstruct original text")
        }
    }

    @Test
    fun `adjacent bold and code`() {
        val result = tokenizeInline("**bold**`code`")
        assertEquals(
            listOf(
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "bold",
                InlineTag.MUTED to "**",
                InlineTag.MUTED to "`",
                InlineTag.CODE to "code",
                InlineTag.MUTED to "`",
            ),
            result,
        )
    }

    @Test
    fun `empty bold content`() {
        val result = tokenizeInline("****")
        val joined = result.joinToString("") { it.second }
        assertEquals("****", joined)
        // **** can be parsed as two empty bold spans or one. Either is fine.
        // Just verify no crash and length preserved.
        assertEquals(4, joined.length)
    }

    @Test
    fun `bold with only punctuation content`() {
        val result = tokenizeInline("**!?.**")
        assertEquals(
            listOf(
                InlineTag.MUTED to "**",
                InlineTag.BOLD to "!?.",
                InlineTag.MUTED to "**",
            ),
            result,
        )
    }

    @Test
    fun `single asterisk renders as normal`() {
        val result = tokenizeInline("a * b")
        assertEquals(listOf(InlineTag.NORMAL to "a * b"), result)
    }

    // ── detectBlockType ────────────────────────────────────────────────────────

    @Test
    fun `detect heading1`() {
        assertEquals(BlockType.HEADING1, detectBlockType("# Heading"))
    }

    @Test
    fun `detect heading2`() {
        assertEquals(BlockType.HEADING2, detectBlockType("## Heading"))
    }

    @Test
    fun `detect heading3`() {
        assertEquals(BlockType.HEADING3, detectBlockType("### Heading"))
    }

    @Test
    fun `specificity prevents false prefix match on heading3 as heading1`() {
        assertEquals(BlockType.HEADING3, detectBlockType("### Heading"))
        // "### Heading" starts with "# " too, but ### is matched first
    }

    @Test
    fun `detect bullet list`() {
        assertEquals(BlockType.BULLET_LIST, detectBlockType("- item"))
    }

    @Test
    fun `detect blockquote`() {
        assertEquals(BlockType.BLOCKQUOTE, detectBlockType("> quote"))
    }

    @Test
    fun `plain text is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType("Hello"))
    }

    @Test
    fun `empty line is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType(""))
    }

    @Test
    fun `whitespace only is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType("   "))
    }

    @Test
    fun `hash without space is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType("#not heading"))
    }

    @Test
    fun `double hash without space is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType("##not heading"))
    }

    @Test
    fun `triple hash without space is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType("###not heading"))
    }

    @Test
    fun `dash without space is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType("-not list"))
    }

    @Test
    fun `greater than without space is paragraph`() {
        assertEquals(BlockType.PARAGRAPH, detectBlockType(">not quote"))
    }

    // ── prefixFor ──────────────────────────────────────────────────────────────

    @Test
    fun `prefix for heading1`() {
        assertEquals("# ", prefixFor(BlockType.HEADING1))
    }

    @Test
    fun `prefix for heading2`() {
        assertEquals("## ", prefixFor(BlockType.HEADING2))
    }

    @Test
    fun `prefix for heading3`() {
        assertEquals("### ", prefixFor(BlockType.HEADING3))
    }

    @Test
    fun `prefix for bullet list`() {
        assertEquals("- ", prefixFor(BlockType.BULLET_LIST))
    }

    @Test
    fun `prefix for blockquote`() {
        assertEquals("> ", prefixFor(BlockType.BLOCKQUOTE))
    }

    @Test
    fun `prefix for paragraph is empty`() {
        assertEquals("", prefixFor(BlockType.PARAGRAPH))
    }

    @Test
    fun `prefix roundtrip consistency`() {
        val types = BlockType.entries
        for (type in types) {
            val prefix = prefixFor(type)
            val content = "test content"
            val line = "$prefix$content"
            val detectedType = detectBlockType(line)
            assertEquals(
                type,
                detectedType,
                "For type $type: detectBlockType(prefixFor($type) + \"$content\") should return $type",
            )
        }
    }

    // ── detectBlockType: tables ──────────────────────────────────────────────

    @Test
    fun `detect table row`() {
        assertEquals(BlockType.TABLE_ROW, detectBlockType("| cell | cell |"))
    }

    @Test
    fun `detect table separator row`() {
        assertEquals(BlockType.TABLE_ROW, detectBlockType("|---|---|---|"))
    }

    @Test
    fun `pipe without content is table row`() {
        assertEquals(BlockType.TABLE_ROW, detectBlockType("|"))
    }

    // ── prefixFor: tables ────────────────────────────────────────────────────

    @Test
    fun `prefix for table row`() {
        assertEquals("|", prefixFor(BlockType.TABLE_ROW))
    }

    @Test
    fun `table row roundtrip consistency`() {
        val content = " cell | cell "
        val line = "|$content"
        assertEquals(BlockType.TABLE_ROW, detectBlockType(line))
        assertEquals("|", prefixFor(BlockType.TABLE_ROW))
        assertEquals(content, line.removePrefix("|"))
    }

    // ── isTableSeparatorRow ──────────────────────────────────────────────────

    @Test
    fun `basic separator row`() {
        assertTrue(isTableSeparatorRow("|---|---|---|"))
    }

    @Test
    fun `separator row with alignment`() {
        assertTrue(isTableSeparatorRow("|:---|---:|"))
    }

    @Test
    fun `separator row with all alignment markers`() {
        assertTrue(isTableSeparatorRow("|:---|:---:|---:|"))
    }

    @Test
    fun `separator row with spaces`() {
        assertTrue(isTableSeparatorRow("| --- | --- |"))
    }

    @Test
    fun `data row is not separator`() {
        assertEquals(false, isTableSeparatorRow("| cell | cell |"))
    }

    @Test
    fun `non-table line is not separator`() {
        assertEquals(false, isTableSeparatorRow("# Heading"))
    }

    @Test
    fun `pipe only is not separator`() {
        // Single pipe has no dash — not a separator row
        assertEquals(false, isTableSeparatorRow("|"))
    }

    @Test
    fun `empty string is not separator`() {
        assertEquals(false, isTableSeparatorRow(""))
    }

    @Test
    fun `dash without pipe is not separator`() {
        assertEquals(false, isTableSeparatorRow("----"))
    }

    // ── Integration: table ──────────────────────────────────────────────────

    @Test
    fun `table line content after prefix reconstruction`() {
        val line = "| cell A | cell B |"
        val type = detectBlockType(line)
        val prefix = prefixFor(type)
        val content = line.removePrefix(prefix)

        assertEquals(BlockType.TABLE_ROW, type)
        assertEquals("|", prefix)
        assertEquals(" cell A | cell B |", content)

        val tokens = tokenizeInline(content)
        val joined = tokens.joinToString("") { it.second }
        assertEquals(content, joined, "Inline tokens must reconstruct table content exactly")
    }

    // ── Integration: tokenizeInline applied through detectBlockType ──────────

    @Test
    fun `content after prefix is tokenized correctly`() {
        val line = "## **bold** heading"
        val type = detectBlockType(line)
        val prefix = prefixFor(type)
        val content = line.removePrefix(prefix)

        assertEquals("**bold** heading", content)

        val tokens = tokenizeInline(content)
        val joined = tokens.joinToString("") { it.second }
        assertEquals(content, joined, "Token segments must reconstruct content exactly")
    }
}
