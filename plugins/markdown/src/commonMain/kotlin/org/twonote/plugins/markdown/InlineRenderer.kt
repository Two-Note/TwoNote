package org.twonote.plugins.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Renders raw markdown text into a styled [AnnotatedString].
 *
 * Supports inline formatting:
 * - `` `code` `` → monospace font with background
 * - `**bold**` → bold font weight
 *
 * Block-level styling is applied as a base style determined by [BlockType]:
 * - [BlockType.HEADING1], [BlockType.HEADING2] → bold
 * - [BlockType.HEADING3] → semi-bold
 * - [BlockType.BLOCKQUOTE] → italic
 * - [BlockType.BULLET_LIST], [BlockType.PARAGRAPH] → no additional span style
 *
 * Unmatched `**` and `` ` `` delimiters are rendered as literal characters
 * (graceful degradation). Double backtick pairs (`` `` ``) also render literally.
 */
object InlineRenderer {

    private val codeSpanStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        background = Color(0x1F000000),
        fontSize = 14.sp,
    )

    /**
     * Renders [text] with inline formatting parsed and block-level style
     * applied according to [blockType].
     */
    fun render(text: String, blockType: BlockType): AnnotatedString {
        return buildAnnotatedString {
            withStyle(blockStyleFor(blockType)) {
                parseInline(text)
            }
        }
    }

    /**
     * Returns the base [SpanStyle] for a given [BlockType].
     */
    private fun blockStyleFor(blockType: BlockType): SpanStyle = when (blockType) {
        BlockType.HEADING1,
        BlockType.HEADING2 -> SpanStyle(fontWeight = FontWeight.Bold)

        BlockType.HEADING3 -> SpanStyle(fontWeight = FontWeight.SemiBold)

        BlockType.BLOCKQUOTE -> SpanStyle(fontStyle = FontStyle.Italic)

        BlockType.TABLE_ROW,
        BlockType.BULLET_LIST,
        BlockType.PARAGRAPH -> SpanStyle()
    }

    /**
     * Parses inline formatting in [text] and appends styled segments.
     *
     * Scans for `` ` `` (code) before `**` (bold) to match priority
     * from the existing InlineMarkdown composable. Unmatched delimiters
     * are appended as literal characters. Bold content is recursively
     * parsed to support nested inline formatting.
     */
    private fun AnnotatedString.Builder.parseInline(text: String) {
        var i = 0
        while (i < text.length) {
            when {
                // `code` — scanned before **bold**
                text[i] == '`' -> {
                    // Double backtick `` → literal
                    if (i + 1 < text.length && text[i + 1] == '`') {
                        append("``")
                        i += 2
                    } else {
                        val end = text.indexOf('`', i + 1)
                        if (end > i + 1) {
                            withStyle(codeSpanStyle) {
                                append(text.substring(i + 1, end))
                            }
                            i = end + 1
                        } else {
                            append(text[i])
                            i++
                        }
                    }
                }

                // **bold**
                text[i] == '*' && i + 1 < text.length && text[i + 1] == '*' -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            // Recursively parse content for nested inline formatting
                            parseInline(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append(text[i])
                        i++
                    }
                }

                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}
