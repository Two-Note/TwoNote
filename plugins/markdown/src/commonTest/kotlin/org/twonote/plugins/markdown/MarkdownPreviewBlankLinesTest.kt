package org.twonote.plugins.markdown

import kotlin.test.Test
import kotlin.test.assertEquals

class MarkdownPreviewBlankLinesTest {
    @Test
    fun keepsSingleBlankLineAsStandardParagraphBreak() {
        val input = "Paragraph 1\n\nParagraph 2"
        assertEquals(input, preserveBlankLines(input))
    }

    @Test
    fun preservesExtraConsecutiveBlankLinesOutsideCodeFences() {
        val input = "Line 1\n\n\nLine 2"
        val expected = "Line 1\n\n\u00A0\n\nLine 2"
        assertEquals(expected, preserveBlankLines(input))
    }

    @Test
    fun leavesBlankLinesInsideFencedCodeBlocksUntouched() {
        val input = "```kotlin\nval a = 1\n\n\nval b = 2\n```"
        assertEquals(input, preserveBlankLines(input))
    }
}
