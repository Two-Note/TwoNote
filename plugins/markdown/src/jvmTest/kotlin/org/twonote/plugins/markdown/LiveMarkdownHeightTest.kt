package org.twonote.plugins.markdown

import androidx.compose.material3.Typography
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Measures real rendered heights using Compose's [TextMeasurer] (Skia/Skiko) for every
 * markdown construct supported by [LiveMarkdownVisualTransformation].
 *
 * For each test case, the cursor starts on an unrelated sentinel line ("outside") and
 * then moves onto every character position of each line being tested. Any change in
 * total height, line count, or individual line height/top/bottom fails the test with
 * a diagnostic message showing the exact cursor offset and pixel delta.
 */
class LiveMarkdownHeightTest {

    private val baseTextStyle = Typography().bodyLarge

    private fun createMeasurer(density: Density): TextMeasurer = TextMeasurer(
        defaultFontFamilyResolver = createFontFamilyResolver(),
        defaultDensity = density,
        defaultLayoutDirection = LayoutDirection.Ltr,
        cacheSize = 0,
    )

    private fun measureWithMapping(
        text: String,
        selection: TextRange,
        measurer: TextMeasurer,
        maxWidthPx: Int = 752,
        fontScale: Float = 1f,
        renderedImageHeightsDp: Map<String, Float> = emptyMap(),
    ): Pair<TextLayoutResult, androidx.compose.ui.text.input.OffsetMapping> {
        val transformed = LiveMarkdownVisualTransformation(
            selection = selection,
            fontScale = fontScale,
            renderedImageHeightsDp = renderedImageHeightsDp,
        ).filter(AnnotatedString(text))
        val layout = measurer.measure(
            text = transformed.text,
            style = baseTextStyle,
            constraints = Constraints(maxWidth = maxWidthPx),
        )
        return layout to transformed.offsetMapping
    }

    private fun measure(
        text: String,
        selection: TextRange,
        measurer: TextMeasurer,
        maxWidthPx: Int = 752,
        fontScale: Float = 1f,
        renderedImageHeightsDp: Map<String, Float> = emptyMap(),
    ): TextLayoutResult = measureWithMapping(
        text = text,
        selection = selection,
        measurer = measurer,
        maxWidthPx = maxWidthPx,
        fontScale = fontScale,
        renderedImageHeightsDp = renderedImageHeightsDp,
    ).first

    private data class LineMetrics(
        val lineIndex: Int,
        val lineText: String,
        val startOffset: Int,
        val endOffset: Int,
        val top: Float,
        val bottom: Float,
        val height: Float,
    )

    private fun snapshotLines(
        text: String,
        layout: TextLayoutResult,
        offsetMapping: androidx.compose.ui.text.input.OffsetMapping,
    ): List<LineMetrics> {
        val lines = text.split("\n")
        val maxIdx = layout.layoutInput.text.length
        val result = ArrayList<LineMetrics>(lines.size)
        var offset = 0
        for ((idx, line) in lines.withIndex()) {
            val end = offset + line.length
            val tStart = offsetMapping.originalToTransformed(offset).coerceIn(0, maxIdx)
            val tEnd = offsetMapping.originalToTransformed(end).coerceIn(0, maxIdx)
            val startVisual = layout.getLineForOffset(tStart)
            val endVisual = layout.getLineForOffset(tEnd)
            val top = layout.getLineTop(startVisual)
            val bottom = layout.getLineBottom(endVisual)
            result.add(LineMetrics(idx, line, offset, end, top, bottom, bottom - top))
            offset = end + 1
        }
        return result
    }

    /**
     * Asserts that moving the cursor from an untouched sentinel line onto any position
     * inside [markdown] (start, middle, and end of every line — or every offset when
     * [checkEveryOffset] is true) does not change total height, lineCount, or any
     * line's top/bottom/height.
     */
    private fun assertNoHeightChangeWhenEditing(
        name: String,
        markdown: String,
        maxWidthPx: Int = 752,
        fontScale: Float = 1f,
        renderedImageHeightsDp: Map<String, Float> = emptyMap(),
        checkEveryOffset: Boolean = false,
    ) {
        val density = Density(density = 1f, fontScale = fontScale)
        val measurer = createMeasurer(density)
        val fullText = "$markdown\noutside"
        val untouchedSelection = TextRange(fullText.length)
        val (baselineLayout, baselineMapping) = measureWithMapping(
            text = fullText,
            selection = untouchedSelection,
            measurer = measurer,
            maxWidthPx = maxWidthPx,
            fontScale = fontScale,
            renderedImageHeightsDp = renderedImageHeightsDp,
        )
        val baselineHeight = baselineLayout.size.height
        val baselineLineCount = baselineLayout.lineCount
        val baselineLines = snapshotLines(fullText, baselineLayout, baselineMapping)

        val failures = mutableListOf<String>()
        val targetLines = markdown.split("\n")
        var lineStart = 0
        for ((lineIdx, line) in targetLines.withIndex()) {
            val lineEnd = lineStart + line.length
            val offsets = if (checkEveryOffset) {
                (lineStart..lineEnd).toList()
            } else {
                linkedSetOf(lineStart, lineStart + line.length / 2, lineEnd).toList()
            }
            for (cursorOffset in offsets) {
                val (layout, mapping) = measureWithMapping(
                    text = fullText,
                    selection = TextRange(cursorOffset),
                    measurer = measurer,
                    maxWidthPx = maxWidthPx,
                    fontScale = fontScale,
                    renderedImageHeightsDp = renderedImageHeightsDp,
                )
                val height = layout.size.height
                val lineCount = layout.lineCount
                if (height != baselineHeight || lineCount != baselineLineCount) {
                    val lineMetrics = snapshotLines(fullText, layout, mapping)
                    val changedLines = baselineLines.zip(lineMetrics)
                        .filter { (b, c) -> b.top != c.top || b.bottom != c.bottom }
                        .joinToString("; ") { (b, c) ->
                            "L${b.lineIndex}(\"${b.lineText}\"): " +
                                "top ${b.top}->${c.top}, bottom ${b.bottom}->${c.bottom}, h ${b.height}->${c.height}"
                        }
                    failures.add(
                        "[$name] cursor=$cursorOffset on L$lineIdx (\"$line\"): " +
                            "totalHeight $baselineHeight -> $height (delta=${height - baselineHeight}), " +
                            "lineCount $baselineLineCount -> $lineCount | $changedLines"
                    )
                    break
                }
            }
            lineStart = lineEnd + 1
        }

        assertEquals(
            expected = emptyList(),
            actual = failures,
            message = "Height changed when editing markdown:\n" + failures.joinToString("\n"),
        )
    }

    // ── Plain Text ──────────────────────────────────────────────────────────

    @Test
    fun plainParagraph() {
        assertNoHeightChangeWhenEditing("plain paragraph", "Hello world")
        assertNoHeightChangeWhenEditing("multi-line paragraph", "Line one\nLine two\nLine three")
        assertNoHeightChangeWhenEditing("empty line", "")
        assertNoHeightChangeWhenEditing("blank lines", "Before\n\n\nAfter")
    }

    // ── Headings ────────────────────────────────────────────────────────────

    @Test
    fun headings() {
        assertNoHeightChangeWhenEditing("h1", "# Heading 1")
        assertNoHeightChangeWhenEditing("h2", "## Heading 2")
        assertNoHeightChangeWhenEditing("h3", "### Heading 3")
        assertNoHeightChangeWhenEditing("h1 empty", "# ")
        assertNoHeightChangeWhenEditing("h2 empty", "## ")
        assertNoHeightChangeWhenEditing("h3 empty", "### ")
        assertNoHeightChangeWhenEditing(
            "h1 with inline",
            "# **bold** `code` [link](https://example.com) \\*esc\\*",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "h2 with inline",
            "## **bold** `code` [link](https://example.com) \\*esc\\*",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "h3 with inline",
            "### **bold** `code` [link](https://example.com) \\*esc\\*",
            checkEveryOffset = true,
        )
    }

    // ── Bullet Lists ────────────────────────────────────────────────────────

    @Test
    fun bulletLists() {
        assertNoHeightChangeWhenEditing("bullet item", "- List item")
        assertNoHeightChangeWhenEditing("empty bullet", "- ")
        assertNoHeightChangeWhenEditing(
            "bullet with inline",
            "- **bold** `code` [link](https://example.com) \\*esc\\*",
            checkEveryOffset = true,
        )
    }

    // ── Blockquotes ─────────────────────────────────────────────────────────

    @Test
    fun blockquotes() {
        assertNoHeightChangeWhenEditing("blockquote", "> Quoted text")
        assertNoHeightChangeWhenEditing("blockquote no space", ">Quoted text")
        assertNoHeightChangeWhenEditing("empty blockquote", ">")
        assertNoHeightChangeWhenEditing("empty blockquote space", "> ")
        assertNoHeightChangeWhenEditing(
            "blockquote with inline",
            "> **bold** `code` [link](https://example.com) \\*esc\\*",
            checkEveryOffset = true,
        )
    }

    // ── Callouts ────────────────────────────────────────────────────────────

    @Test
    fun callouts() {
        assertNoHeightChangeWhenEditing("callout header only", "> [!info] Title", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("callout no title", "> [!info]", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing(
            "callout with body",
            "> [!note] Note Title\n> Body line one\n> Body line two",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "callout with empty gt line",
            "> [!warning] Warning\n>\n> Body after blank",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "callout with gt space line",
            "> [!tip] Tip\n> \n> Body after space",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "callout header and body inline",
            "> [!danger] **Bold** `code` [link](https://example.com)\n> **Bold** `code` [link](https://example.com) \\*esc\\*",
            checkEveryOffset = true,
        )
        for (type in listOf("info", "note", "warning", "error", "bug", "tip", "success", "question", "todo", "example", "quote", "custom")) {
            assertNoHeightChangeWhenEditing("callout $type", "> [!$type] Title\n> Body")
        }
    }

    // ── Code Fences ─────────────────────────────────────────────────────────

    @Test
    fun codeFences() {
        assertNoHeightChangeWhenEditing(
            "backtick kotlin",
            "```kotlin\nval x = 1\nprintln(x)\n```",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "backtick no lang",
            "```\nplain code\n```",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "backtick with blank line",
            "```kotlin\nval x = 1\n\nval y = 2\n```",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "backtick empty",
            "```kotlin\n```",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "backtick only blank line",
            "```kotlin\n\n```",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "tilde python",
            "~~~python\nprint('hi')\n~~~",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "tilde no lang",
            "~~~\nhello\n~~~",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "unclosed fence",
            "```kotlin\nval x = 1",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "four backticks nested",
            "````markdown\n```kt\nval a = 1\n```\n````",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "indented fence",
            "  ```kotlin\n  val x = 1\n  ```",
            checkEveryOffset = true,
        )
    }

    // ── Tables ──────────────────────────────────────────────────────────────

    @Test
    fun tables() {
        assertNoHeightChangeWhenEditing(
            "simple table",
            "| A | B |\n|---|---|\n| 1 | 2 |",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "aligned table",
            "| Left | Center | Right |\n|:-----|:------:|------:|\n| a    | b      | c     |",
        )
        assertNoHeightChangeWhenEditing(
            "table with inline",
            "| **H1** | `H2` |\n|--------|------|\n| [link](https://example.com) | \\*esc\\* |",
            checkEveryOffset = true,
        )
    }

    // ── Images ──────────────────────────────────────────────────────────────

    @Test
    fun images() {
        assertNoHeightChangeWhenEditing("image default", "![alt](./img.png)", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("image zoom paren", "![alt](./img.png)(zoom=150)", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("image zoom brace", "![alt](./img.png){zoom=50}", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("image empty alt", "![](https://example.com/pic.png)", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing(
            "image with measured height",
            "![alt](./img.png)",
            renderedImageHeightsDp = mapOf("./img.png@100" to 120f),
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "image fontScale 1.5",
            "![alt](./img.png)",
            fontScale = 1.5f,
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "image surrounded by text",
            "before\n![alt](./img.png)\nafter",
            checkEveryOffset = true,
        )
    }

    // ── Inline Constructs ───────────────────────────────────────────────────

    @Test
    fun inlineBold() {
        assertNoHeightChangeWhenEditing("bold", "Some **bold** text", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("multiple bold", "**one** and **two**", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("unclosed bold", "Some **unclosed text", checkEveryOffset = true)
    }

    @Test
    fun inlineCode() {
        assertNoHeightChangeWhenEditing("inline code", "Some `code` text", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("multiple inline code", "`a` and `b`", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("unclosed inline code", "Some `unclosed text", checkEveryOffset = true)
    }

    @Test
    fun inlineLinks() {
        assertNoHeightChangeWhenEditing("link", "See [TwoNote](https://example.com) now", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("multiple links", "[a](https://a.com) and [b](https://b.com)", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("unclosed link", "See [TwoNote](https://example.com", checkEveryOffset = true)
        assertNoHeightChangeWhenEditing("empty url link", "See [TwoNote]() now", checkEveryOffset = true)
    }

    @Test
    fun backslashEscapes() {
        val escapes = listOf("\\#", "\\*", "\\`", "\\\\", "\\[", "\\]", "\\(", "\\)", "\\>", "\\|", "\\~", "\\-", "\\+", "\\.", "\\!", "\\{", "\\}")
        for (esc in escapes) {
            assertNoHeightChangeWhenEditing("escape $esc", "before ${esc}after", checkEveryOffset = true)
        }
        assertNoHeightChangeWhenEditing("escaped bold", "\\*\\*not bold\\*\\*", checkEveryOffset = true)
    }

    @Test
    fun mixedInline() {
        assertNoHeightChangeWhenEditing(
            "mixed inline",
            "**bold** and `code` and [link](https://example.com) and \\*esc\\*",
            checkEveryOffset = true,
        )
        assertNoHeightChangeWhenEditing(
            "adjacent inline",
            "**bold**`code`[link](https://example.com)",
            checkEveryOffset = true,
        )
    }

    // ── Full Document Stress Test ───────────────────────────────────────────

    @Test
    fun hiddenDelimitersCollapseHorizontalWidth() {
        val measurer = createMeasurer(Density(density = 1f, fontScale = 1f))
        val text = "# Heading 1"
        val untouchedTransformation = LiveMarkdownVisualTransformation(selection = TextRange(text.length + 1))
        val untouchedTransformed = untouchedTransformation.filter(AnnotatedString(text))
        val untouchedLayout = measurer.measure(
            text = untouchedTransformed.text,
            style = baseTextStyle,
            constraints = Constraints(maxWidth = 752),
        )
        val touchedLayout = measure(text, TextRange(0), measurer)
        val untouchedStartX = untouchedLayout.getHorizontalPosition(
            untouchedTransformed.offsetMapping.originalToTransformed(2),
            usePrimaryDirection = true,
        )
        val touchedStartX = touchedLayout.getHorizontalPosition(2, usePrimaryDirection = true)
        assertEquals(
            expected = true,
            actual = untouchedStartX < touchedStartX * 0.1f,
            message = "Expected hidden '# ' to collapse horizontally, got untouched=$untouchedStartX vs touched=$touchedStartX",
        )
    }

    @Test
    fun fullDocumentAllConstructs() {
        val doc = listOf(
            "# Heading 1",
            "## Heading 2",
            "### Heading 3",
            "Plain **bold** `code` [link](https://example.com) \\*esc\\*",
            "- Bullet **item** with `code`",
            "> Simple blockquote",
            "> [!info] Callout Title",
            ">",
            "> Callout body with **bold** and `code`",
            "```kotlin",
            "val x = 1",
            "",
            "println(x)",
            "```",
            "~~~python",
            "print(1)",
            "~~~",
            "| Col A | Col B |",
            "|-------|-------|",
            "| **1** | `2`   |",
            "![alt](./img.png)",
            "![zoomed](./img.png)(zoom=150)",
        ).joinToString("\n")

        assertNoHeightChangeWhenEditing("full doc 1x", doc, fontScale = 1f)
        assertNoHeightChangeWhenEditing("full doc 1.5x", doc, fontScale = 1.5f)
    }
}
