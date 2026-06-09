package org.twonote.plugins.markdown

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A single-TextField markdown editor with syntax highlighting via [VisualTransformation].
 *
 * The entire raw markdown content is shown in one text field inside a scrollable
 * [Box] with [verticalScroll]. Syntax elements (prefixes, headings, bold, code,
 * quotes, table pipes) are highlighted by [MarkdownHighlightTransformation].
 *
 * Scrolling is synced with the editor's [ScrollState] (driven by the move tool's
 * pan gesture or internal text scrolling). This component reports content height
 * for scroll bound computation.
 *
 * @param scrollState Shared [ScrollState] synced with [LayerContext.scrollOffset].
 */
@Composable
fun MarkdownEditor(
    content: String,
    onContentChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onContentHeightChanged: (Int) -> Unit = {},
    scrollState: ScrollState,
) {
    val mutedColor = remember {
        Color(0xFF909090)
    }
    val transformation = remember(mutedColor) {
        MarkdownHighlightTransformation(mutedPrefixColor = mutedColor)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        BasicTextField(
            value = content,
            onValueChange = onContentChange,
            visualTransformation = transformation,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface,
            ),
            onTextLayout = { result ->
                onContentHeightChanged(result.size.height)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            decorationBox = { innerTextField ->
                if (content.isEmpty()) {
                    Text(
                        "Type here...",
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
                innerTextField()
            },
        )
    }
}

/**
 * [VisualTransformation] that applies markdown syntax highlighting to the raw text.
 *
 * Uses [MarkdownLexer.tokenizeInline] for inline parsing, [MarkdownLexer.detectBlockType]
 * and [MarkdownLexer.prefixFor] for block-level prefix detection, and
 * [MarkdownLexer.isTableSeparatorRow] for table row classification.
 *
 * This class is purely a **style resolver** — it consumes a token stream from the
 * lexer and maps each [InlineTag] to a [SpanStyle]. Adding a new formatting type
 * means: add an [InlineTag] variant, add the detection pattern in [tokenizeInline],
 * and add the style mapping here.
 */
class MarkdownHighlightTransformation(
    private val mutedPrefixColor: Color = Color(0xFF909090),
) : VisualTransformation {

    private val mutedPrefixStyle get() = SpanStyle(color = mutedPrefixColor)

    private val codeSpanStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        background = Color(0x1F000000),
        fontSize = 14.sp,
    )

    /**
     * Block-level base styles. Applied before inline tokens, so inline
     * styles (bold, code) override only the properties they specify.
     */
    private fun blockBaseStyle(type: BlockType): SpanStyle = when (type) {
        BlockType.HEADING1,
        BlockType.HEADING2 -> SpanStyle(fontWeight = FontWeight.Bold)
        BlockType.HEADING3 -> SpanStyle(fontWeight = FontWeight.SemiBold)
        BlockType.BLOCKQUOTE -> SpanStyle(fontStyle = FontStyle.Italic)
        BlockType.BULLET_LIST,
        BlockType.TABLE_ROW,
        BlockType.PARAGRAPH -> SpanStyle()
    }

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val styled = buildAnnotatedString {
            val lines = raw.split("\n")
            for ((i, line) in lines.withIndex()) {
                if (i > 0) append("\n")

                val type = detectBlockType(line)
                val prefix = prefixFor(type)

                // Prefix in muted style
                if (prefix.isNotEmpty()) {
                    withStyle(mutedPrefixStyle) { append(prefix) }
                }

                val content = line.removePrefix(prefix)

                if (type == BlockType.TABLE_ROW) {
                    appendTableRowContent(content)
                } else {
                    withStyle(blockBaseStyle(type)) {
                        appendInlineTokens(content)
                    }
                }
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    /**
     * Applies inline token styling for [text] to this [AnnotatedString.Builder].
     *
     * Maps [InlineTag] to [SpanStyle]:
     * - [InlineTag.NORMAL] — plain append (inherits parent style)
     * - [InlineTag.MUTED] — muted color for delimiters
     * - [InlineTag.BOLD] — bold font weight
     * - [InlineTag.CODE] — monospace with background
     */
    private fun AnnotatedString.Builder.appendInlineTokens(text: String) {
        for ((tag, segment) in tokenizeInline(text)) {
            when (tag) {
                InlineTag.NORMAL -> append(segment)
                InlineTag.MUTED -> withStyle(mutedPrefixStyle) { append(segment) }
                InlineTag.BOLD -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(segment) }
                InlineTag.CODE -> withStyle(codeSpanStyle) { append(segment) }
            }
        }
    }

    /**
     * Renders a table row's content (everything after the leading `|`).
     *
     * For separator rows (e.g. `---|:---|---:`) — determined contextually by
     * [isTableSeparatorRow] — all characters are rendered in [mutedPrefixStyle].
     *
     * For data rows, internal `|` characters are rendered as muted delimiters
     * and cell content is rendered via [appendInlineTokens] for bold/code support.
     */
    private fun AnnotatedString.Builder.appendTableRowContent(content: String) {
        if (content.isNotEmpty() && isTableSeparatorRow("|$content")) {
            // Separator row: dashes and alignment markers all muted
            withStyle(mutedPrefixStyle) { append(content) }
            return
        }

        // Data row: split on pipe boundaries, style pipes as muted
        var pos = 0
        var cellStart = 0
        while (pos < content.length) {
            if (content[pos] == '|') {
                if (pos > cellStart) {
                    appendInlineTokens(content.substring(cellStart, pos))
                }
                withStyle(mutedPrefixStyle) { append("|") }
                pos++
                cellStart = pos
            } else {
                pos++
            }
        }
        // Last cell content
        if (pos > cellStart) {
            appendInlineTokens(content.substring(cellStart, pos))
        }
    }
}
