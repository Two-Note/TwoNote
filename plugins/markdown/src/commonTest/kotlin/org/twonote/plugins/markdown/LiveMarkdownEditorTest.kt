package org.twonote.plugins.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveMarkdownEditorTest {

    @Test
    fun headingPrefixHiddenWhenUntouchedAndShownWithHeadingSizeWhenTouched() {
        val text = "# Heading\nBody"
        // Cursor on Body (offset 12) -> # should be hidden (Transparent, 0.01.sp)
        val untouched = LiveMarkdownVisualTransformation(selection = TextRange(12))
            .filter(AnnotatedString(text))
        assertEquals(OffsetMapping.Identity, untouched.offsetMapping)
        assertEquals(text, untouched.text.text)
        val hiddenPrefixSpan = untouched.text.spanStyles.first { it.start == 0 && it.end == 2 && it.item.color == Color.Transparent }
        assertEquals(0.01.sp, hiddenPrefixSpan.item.fontSize)

        // Cursor inside "# Heading" (offset 4) -> "# " is revealed in muted color with 26.sp heading size
        val touched = LiveMarkdownVisualTransformation(selection = TextRange(1))
            .filter(AnnotatedString(text))
        val visiblePrefix = touched.text.spanStyles.any {
            it.start == 0 && it.end == 2 && it.item.color == Color(0xFF909090)
        }
        val headingSize = touched.text.spanStyles.any {
            it.start == 0 && it.end == 9 && it.item.fontSize == 26.sp && it.item.fontWeight == FontWeight.Bold
        }
        assertTrue(visiblePrefix)
        assertTrue(headingSize)
    }

    @Test
    fun unfilledHeadingPrefixStaysVisibleWhenCursorElsewhere() {
        val text = "# \nBody"
        val transformed = LiveMarkdownVisualTransformation(selection = TextRange(5))
            .filter(AnnotatedString(text))
        val mutedVisible = transformed.text.spanStyles.any {
            it.start == 0 && it.end == 2 && it.item.color == Color(0xFF909090)
        }
        assertTrue(mutedVisible)
    }

    @Test
    fun backslashEscapeHidesSlashWhenUntouchedAndRevealsWhenTouched() {
        val text = "\\*not bold\\*\nother"
        val untouched = LiveMarkdownVisualTransformation(selection = TextRange(15))
            .filter(AnnotatedString(text))
        assertTrue(untouched.text.spanStyles.any { it.start == 0 && it.end == 1 && it.item.color == Color.Transparent })
        // Escaped * must not trigger bold span
        assertTrue(untouched.text.spanStyles.none { it.item.fontWeight == FontWeight.Bold })

        val touched = LiveMarkdownVisualTransformation(selection = TextRange(1))
            .filter(AnnotatedString(text))
        assertTrue(touched.text.spanStyles.any { it.start == 0 && it.end == 1 && it.item.color == Color(0xFF909090) })
    }

    @Test
    fun updateLineIdsPreservesSuffixIdsWhenInsertingAbove() {
        val oldLines = listOf("# Title", "Line 1", "Anchored")
        val oldIds = listOf("b0", "b1", "b2")
        val newLines = listOf("# Title", "", "New Line", "Line 1", "Anchored")

        var counter = 0
        val updated = updateLineIds(oldLines, oldIds, newLines) { "b_new_${++counter}" }
        assertEquals(listOf("b0", "b_new_1", "b_new_2", "b1", "b2"), updated)
    }

    @Test
    fun updateLineIdsPreservesSuffixIdsWhenDeletingAbove() {
        val oldLines = listOf("# Title", "Temp", "Anchored")
        val oldIds = listOf("b0", "b1", "b2")
        val newLines = listOf("# Title", "Anchored")

        var counter = 0
        val updated = updateLineIds(oldLines, oldIds, newLines) { "b_new_${++counter}" }
        assertEquals(listOf("b0", "b2"), updated)
    }

    @Test
    fun updateLineIdsWithMaxPrefixMovesAnchoredBlankLinesDown() {
        val oldLines = listOf("# Title", "", "", "")
        val oldIds = listOf("b0", "b1", "b2", "b3")
        // Pressing Enter on line 1 (an empty line) inserts a blank line at index 1
        val newLines = listOf("# Title", "", "", "", "")

        var counter = 0
        val updated = updateLineIds(oldLines, oldIds, newLines, maxPrefix = 1) { "b_new_${++counter}" }
        assertEquals(listOf("b0", "b_new_1", "b1", "b2", "b3"), updated)
    }

    @Test
    fun imageLineDividesReservedHeightByFontScaleToStayInDp() {
        val text = "![alt](./img.png)\nafter"
        val transformed = LiveMarkdownVisualTransformation(
            selection = TextRange(text.length),
            imageHeightSp = 180f,
            fontScale = 1.5f,
        ).filter(AnnotatedString(text))
        // (24 + 180) / 1.5 = 136f.sp -> 136f * 1.5f = 204.dp
        assertTrue(transformed.text.paragraphStyles.any { it.item.lineHeight == 136f.sp })
    }

    @Test
    fun linkHidesDelimitersAndAppliesUnderlineStyle() {
        val text = "See [TwoNote](https://example.com) now"
        val untouched = LiveMarkdownVisualTransformation(selection = TextRange(0))
            .filter(AnnotatedString(text))
        val linkSpan = untouched.text.spanStyles.firstOrNull {
            it.item.textDecoration == TextDecoration.Underline && it.start == 5 && it.end == 12
        }
        assertTrue(linkSpan != null)
        assertTrue(untouched.text.spanStyles.any { it.start == 4 && it.end == 5 && it.item.color == Color.Transparent })
    }

    @Test
    fun codeFenceAppliesMonospaceAndHidesFencesWhenUntouched() {
        val text = "```kotlin\nval x = 1\n```\nafter"
        val untouched = LiveMarkdownVisualTransformation(selection = TextRange(text.length))
            .filter(AnnotatedString(text))
        assertTrue(untouched.text.spanStyles.any { it.start == 0 && it.end == 9 && it.item.color == Color.Transparent })
        assertTrue(untouched.text.spanStyles.any { it.start == 10 && it.end == 19 && it.item.fontFamily == FontFamily.Monospace })

        val tilde = "~~~python\nprint(1)\n~~~\nafter"
        val tildeTransformed = LiveMarkdownVisualTransformation(
            selection = TextRange(tilde.length),
            codeTextColor = Color.White,
        ).filter(AnnotatedString(tilde))
        assertTrue(tildeTransformed.text.spanStyles.any { it.start == 0 && it.end == 9 && it.item.color == Color.Transparent })
        assertTrue(tildeTransformed.text.spanStyles.any {
            it.start == 10 && it.end == 18 && it.item.fontFamily == FontFamily.Monospace && it.item.color == Color.White
        })

        val withBlankLine = "```kotlin\n\n```"
        val blankLineTransformed = LiveMarkdownVisualTransformation(selection = TextRange(10))
            .filter(AnnotatedString(withBlankLine))
        assertTrue(blankLineTransformed.text.paragraphStyles.none { it.start == it.end })
    }

    @Test
    fun calloutHidesMarkerIndentsHeaderAndBoldsTitle() {
        val text = "> [!info] Title\n> Body"
        val untouched = LiveMarkdownVisualTransformation(selection = TextRange(text.length))
            .filter(AnnotatedString(text))
        assertTrue(untouched.text.spanStyles.any { it.start == 0 && it.end == 3 && it.item.color == Color.Transparent })
        assertTrue(untouched.text.spanStyles.any { it.start == 3 && it.end == 10 && it.item.color == Color.Transparent && it.item.fontSize == 0.01.sp })
        assertTrue(untouched.text.spanStyles.any { it.start == 10 && it.end == 15 && it.item.fontWeight == FontWeight.SemiBold })
        assertTrue(untouched.text.paragraphStyles.isEmpty())

        // Touched header also omits ParagraphStyle and preserves identical font metrics (no height jump)
        val touchedHeader = LiveMarkdownVisualTransformation(selection = TextRange(5))
            .filter(AnnotatedString(text))
        assertTrue(touchedHeader.text.paragraphStyles.isEmpty())
    }

    @Test
    fun tableAppliesMonospaceAndBoldHeader() {
        val text = "| A | B |\n|---|---|\n| 1 | 2 |"
        val transformed = LiveMarkdownVisualTransformation(selection = TextRange(text.length))
            .filter(AnnotatedString(text))
        assertTrue(transformed.text.spanStyles.any { it.start == 0 && it.end == 9 && it.item.fontWeight == FontWeight.Bold })
        assertTrue(transformed.text.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun imageLineReservesLineHeightInParagraphStyle() {
        val text = "![alt](./img.png)\nafter"
        val transformed = LiveMarkdownVisualTransformation(selection = TextRange(text.length), imageHeightSp = 180f)
            .filter(AnnotatedString(text))
        assertTrue(transformed.text.paragraphStyles.any { it.item.lineHeight == 204f.sp })

        val zoomed = "![alt](./img.png)(zoom=150)\nafter"
        val transformedZoomed = LiveMarkdownVisualTransformation(selection = TextRange(zoomed.length), imageHeightSp = 180f)
            .filter(AnnotatedString(zoomed))
        assertTrue(transformedZoomed.text.paragraphStyles.any { it.item.lineHeight == 294f.sp })
    }

    @Test
    fun autoCloseBracketsCompletesSkipsAndDeletesPairs() {
        // Insert '(' -> '()' with cursor at 1
        val prev1 = TextFieldValue("hello ", TextRange(6))
        val raw1 = TextFieldValue("hello (", TextRange(7))
        val res1 = applyAutoCloseBrackets(prev1, raw1)
        assertEquals("hello ()", res1.text)
        assertEquals(TextRange(7), res1.selection)

        // Overtype ')' -> skips over existing ')'
        val raw2 = TextFieldValue("hello ())", TextRange(8))
        val res2 = applyAutoCloseBrackets(res1, raw2)
        assertEquals("hello ()", res2.text)
        assertEquals(TextRange(8), res2.selection)

        // Backspace between '()' -> deletes both
        val raw3 = TextFieldValue("hello )", TextRange(6))
        val res3 = applyAutoCloseBrackets(res1, raw3)
        assertEquals("hello ", res3.text)
        assertEquals(TextRange(6), res3.selection)

        // Wrap selection with '[' -> '[word]'
        val prevWrap = TextFieldValue("hello word", TextRange(6, 10))
        val rawWrap = TextFieldValue("hello [", TextRange(7))
        val resWrap = applyAutoCloseBrackets(prevWrap, rawWrap)
        assertEquals("hello [word]", resWrap.text)
        assertEquals(TextRange(7, 11), resWrap.selection)

        // Typing 3rd backtick at start of line auto-closes code fence
        val prevFence = TextFieldValue("``", TextRange(2))
        val rawFence = TextFieldValue("```", TextRange(3))
        val resFence = applyAutoCloseBrackets(prevFence, rawFence)
        assertEquals("```\n```", resFence.text)
        assertEquals(TextRange(3), resFence.selection)

        // Typing 3rd tilde at start of line auto-closes tilde fence
        val prevTilde = TextFieldValue("~~", TextRange(2))
        val rawTilde = TextFieldValue("~~~", TextRange(3))
        val resTilde = applyAutoCloseBrackets(prevTilde, rawTilde)
        assertEquals("~~~\n~~~", resTilde.text)
        assertEquals(TextRange(3), resTilde.selection)
    }

    @Test
    fun calloutAndCodeFenceOmitParagraphStylesAndAvoidTinyFontOnEmptyLines() {
        val text = "> [!info] Title\n>\n> Body\n```kotlin\nval x = 1\n```\nOutside"
        val untouched = LiveMarkdownVisualTransformation(selection = TextRange(text.length))
            .filter(AnnotatedString(text)).text
        val headerTouched = LiveMarkdownVisualTransformation(selection = TextRange(3))
            .filter(AnnotatedString(text)).text
        val emptyBodyTouched = LiveMarkdownVisualTransformation(selection = TextRange(16))
            .filter(AnnotatedString(text)).text

        assertEquals(text, untouched.text)
        assertTrue(untouched.paragraphStyles.isEmpty())
        assertTrue(headerTouched.paragraphStyles.isEmpty())
        assertTrue(emptyBodyTouched.paragraphStyles.isEmpty())
        // Untouched empty ">" line at offset 16..17 must stay normal fontSize (not 0.01.sp) so height never jumps
        val emptyGtSpan = untouched.spanStyles.first { it.start == 16 && it.end == 17 }
        assertEquals(Color.Transparent, emptyGtSpan.item.color)
        assertTrue(emptyGtSpan.item.fontSize != 0.01.sp)
    }
}
