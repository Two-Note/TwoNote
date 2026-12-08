package org.twonote.plugins.markdown

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxThemes
import kotlinx.coroutines.launch
import org.twonote.api.LocalAppKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteBytesRequest
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.plugins.editor.models.LayoutAnchor
import kotlin.math.roundToInt
import kotlin.time.Clock

private const val ESCAPABLE_MARKDOWN_CHARS = "\\`*_{}[]()#+-.!>|~"
internal val IMAGE_LINE_REGEX = Regex("""^!\[([^\]]*)\]\(([^)]+)\)(?:\s*[({]zoom=(\d+)[)}])?\s*$""")

internal fun parseImageZoomPercent(zoomStr: String?): Int =
    (zoomStr?.toIntOrNull() ?: 100).coerceIn(25, 300)

private val BRACKET_PAIRS = mapOf(
    '(' to ')',
    '[' to ']',
    '{' to '}',
)
private val CLOSING_BRACKETS = setOf(')', ']', '}')

/**
 * Applies auto-closing bracket behavior on [previous] -> [updated]:
 * - Typing `(`, `[`, `{` inserts the matching closing bracket and places the cursor inside.
 * - Typing `(`, `[`, `{` with a non-empty selection wraps the selected text.
 * - Typing `)`, `]`, `}` right before the same closing bracket skips over it.
 * - Pressing Backspace between an empty pair `()`, `[]`, `{}` deletes both brackets.
 */
internal fun applyAutoCloseBrackets(
    previous: TextFieldValue,
    updated: TextFieldValue,
): TextFieldValue {
    val oldText = previous.text
    val newText = updated.text
    val oldSel = previous.selection

    // 1. Wrap non-empty selection when typing an opening bracket
    if (!oldSel.collapsed) {
        val selMin = minOf(oldSel.start, oldSel.end)
        val selMax = maxOf(oldSel.start, oldSel.end)
        val expectedLen = oldText.length - (selMax - selMin) + 1
        if (newText.length == expectedLen && updated.selection.collapsed && updated.selection.start == selMin + 1) {
            val ch = newText[selMin]
            val close = BRACKET_PAIRS[ch]
            if (close != null) {
                val selected = oldText.substring(selMin, selMax)
                val wrapped = oldText.substring(0, selMin) + ch + selected + close + oldText.substring(selMax)
                return TextFieldValue(wrapped, TextRange(selMin + 1, selMax + 1))
            }
        }
        return updated
    }

    if (!updated.selection.collapsed) return updated

    // 2. Single-character insertion
    if (newText.length == oldText.length + 1 && updated.selection.start == oldSel.start + 1) {
        val pos = updated.selection.start
        val inserted = newText[pos - 1]
        val nextChar = newText.getOrNull(pos)

        val close = BRACKET_PAIRS[inserted]
        if (close != null) {
            val completed = newText.substring(0, pos) + close + newText.substring(pos)
            return TextFieldValue(completed, TextRange(pos))
        }

        if (inserted in CLOSING_BRACKETS && nextChar == inserted) {
            // Skip over existing closing bracket instead of duplicating it
            return TextFieldValue(oldText, TextRange(pos))
        }

        // Auto-close ``` or ~~~ code fences when typing the 3rd fence character at line start
        if ((inserted == '`' || inserted == '~') && (nextChar == null || nextChar == '\n')) {
            val lineStart = newText.lastIndexOf('\n', startIndex = (pos - 1).coerceAtLeast(0))
                .let { if (it < 0) 0 else it + 1 }
            val linePrefix = newText.substring(lineStart, pos)
            val trimmedPrefix = linePrefix.trimStart()
            if (trimmedPrefix == "```" || trimmedPrefix == "~~~") {
                val indent = linePrefix.takeWhile { it == ' ' || it == '\t' }
                val completed = newText.substring(0, pos) + "\n" + indent + trimmedPrefix + newText.substring(pos)
                return TextFieldValue(completed, TextRange(pos))
            }
        }
    }

    // 3. Backspace between empty bracket pair
    if (newText.length == oldText.length - 1 && updated.selection.start == oldSel.start - 1) {
        val pos = updated.selection.start
        val deleted = oldText[pos]
        val nextChar = newText.getOrNull(pos)
        if (BRACKET_PAIRS[deleted] == nextChar) {
            val cleaned = newText.substring(0, pos) + newText.substring(pos + 1)
            return TextFieldValue(cleaned, TextRange(pos))
        }
    }

    return updated
}

private data class LinkSpan(val start: Int, val end: Int, val url: String)
private data class InlineImageEntry(val lineIndex: Int, val alt: String, val url: String, val zoomPercent: Int = 100)
private data class CalloutBlockEntry(
    val startLineIndex: Int,
    val endLineIndex: Int,
    val type: String,
    val palette: CalloutPalette,
    val isTouched: Boolean,
)
private data class CodeBlockEntry(
    val startLineIndex: Int,
    val endLineIndex: Int,
    val language: String,
    val codeBody: String,
    val isOpenLineTouched: Boolean,
)

private fun parseFenceOpen(trimmed: String): Pair<Char, Int>? {
    if (!trimmed.startsWith("```") && !trimmed.startsWith("~~~")) return null
    val ch = trimmed[0]
    val len = trimmed.takeWhile { it == ch }.length
    return if (len >= 3) ch to len else null
}

private fun isFenceClose(trimmed: String, fenceChar: Char, fenceLen: Int): Boolean {
    if (trimmed.length < fenceLen) return false
    if (!trimmed.startsWith(fenceChar.toString().repeat(fenceLen))) return false
    return trimmed.drop(fenceLen).all { it == fenceChar || it.isWhitespace() }
}

/**
 * Obsidian-style [VisualTransformation] supporting headings, bold, inline code, links,
 * syntax-highlighted code fences, callouts, tables, inline image height reservation,
 * and backslash escapes.
 *
 * Hidden delimiters are omitted from the transformed text and tracked with a monotonic
 * [OffsetMapping] so hiding/revealing syntax never alters line height or leaves blank gaps.
 */
internal class LiveMarkdownVisualTransformation(
    private val selection: TextRange,
    private val mutedColor: Color = Color(0xFF909090),
    private val codeBackground: Color = Color(0x14000000),
    private val codeTextColor: Color = Color(0xFF1E1E1E),
    private val linkColor: Color = Color(0xFF2563EB),
    private val imageHeightSp: Float = 180f,
    private val renderedImageHeightsDp: Map<String, Float> = emptyMap(),
    private val isDarkTheme: Boolean = false,
    private val fontScale: Float = 1f,
) : VisualTransformation {

    var lastOffsetMapping: OffsetMapping = OffsetMapping.Identity
        private set

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.isEmpty()) {
            lastOffsetMapping = OffsetMapping.Identity
            return TransformedText(text, OffsetMapping.Identity)
        }

        val selMin = minOf(selection.start, selection.end)
        val selMax = maxOf(selection.start, selection.end)

        fun selectionTouches(start: Int, end: Int): Boolean =
            selMax >= start && selMin <= end

        val origToTrans = IntArray(raw.length + 1)
        val transToOrig = ArrayList<Int>(raw.length + 1)
        var origCursor = 0
        var transCursor = 0

        fun AnnotatedString.Builder.emitVisible(str: String) {
            for (k in str.indices) {
                if (origCursor < origToTrans.size) origToTrans[origCursor] = transCursor
                transToOrig.add(origCursor)
                origCursor++
                transCursor++
            }
            append(str)
        }

        fun emitHidden(str: String) {
            for (k in str.indices) {
                if (origCursor < origToTrans.size) origToTrans[origCursor] = transCursor
                origCursor++
            }
        }

        fun AnnotatedString.Builder.emitVisibleChar(ch: Char) {
            if (origCursor < origToTrans.size) origToTrans[origCursor] = transCursor
            transToOrig.add(origCursor)
            origCursor++
            transCursor++
            append(ch)
        }

        fun emitHiddenChar() {
            if (origCursor < origToTrans.size) origToTrans[origCursor] = transCursor
            origCursor++
        }

        fun AnnotatedString.Builder.appendInlineWithHidingMapped(
            segment: String,
            baseOffset: Int,
        ) {
            var k = 0
            while (k < segment.length) {
                when {
                    // Backslash escape (\#, \*, \`, \\, etc.)
                    segment[k] == '\\' && k + 1 < segment.length && segment[k + 1] in ESCAPABLE_MARKDOWN_CHARS -> {
                        val slashOffset = baseOffset + k
                        if (selectionTouches(slashOffset, slashOffset + 2)) {
                            withStyle(SpanStyle(color = mutedColor)) { emitVisibleChar('\\') }
                        } else {
                            emitHiddenChar()
                        }
                        emitVisibleChar(segment[k + 1])
                        k += 2
                    }
                    // [label](url) link (not preceded by '!')
                    segment[k] == '[' && (k == 0 || segment[k - 1] != '!') -> {
                        val closeBracket = segment.indexOf(']', k + 1)
                        val openParen = if (closeBracket > k + 1 && closeBracket + 1 < segment.length && segment[closeBracket + 1] == '(') {
                            closeBracket + 1
                        } else -1
                        val closeParen = if (openParen > 0) segment.indexOf(')', openParen + 1) else -1
                        if (closeParen > openParen + 1) {
                            val tokenStart = baseOffset + k
                            val tokenEnd = baseOffset + closeParen + 1
                            val touched = selectionTouches(tokenStart, tokenEnd)
                            if (touched) {
                                withStyle(SpanStyle(color = mutedColor)) { emitVisible("[") }
                            } else {
                                emitHidden("[")
                            }
                            withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) {
                                emitVisible(segment.substring(k + 1, closeBracket))
                            }
                            if (touched) {
                                withStyle(SpanStyle(color = mutedColor)) { emitVisible(segment.substring(closeBracket, closeParen + 1)) }
                            } else {
                                emitHidden(segment.substring(closeBracket, closeParen + 1))
                            }
                            k = closeParen + 1
                        } else {
                            emitVisibleChar(segment[k])
                            k++
                        }
                    }
                    // `code`
                    segment[k] == '`' && !(k + 1 < segment.length && segment[k + 1] == '`') -> {
                        val end = segment.indexOf('`', k + 1)
                        if (end > k + 1) {
                            val tokenStart = baseOffset + k
                            val tokenEnd = baseOffset + end + 1
                            val touched = selectionTouches(tokenStart, tokenEnd)
                            if (touched) {
                                withStyle(SpanStyle(color = mutedColor)) { emitVisible("`") }
                            } else {
                                emitHidden("`")
                            }
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    background = codeBackground,
                                    fontSize = 14.sp,
                                )
                            ) {
                                emitVisible(segment.substring(k + 1, end))
                            }
                            if (touched) {
                                withStyle(SpanStyle(color = mutedColor)) { emitVisible("`") }
                            } else {
                                emitHidden("`")
                            }
                            k = end + 1
                        } else {
                            emitVisibleChar(segment[k])
                            k++
                        }
                    }
                    // **bold**
                    segment[k] == '*' && k + 1 < segment.length && segment[k + 1] == '*' -> {
                        val end = segment.indexOf("**", k + 2)
                        if (end > k + 2) {
                            val tokenStart = baseOffset + k
                            val tokenEnd = baseOffset + end + 2
                            val touched = selectionTouches(tokenStart, tokenEnd)
                            if (touched) {
                                withStyle(SpanStyle(color = mutedColor)) { emitVisible("**") }
                            } else {
                                emitHidden("**")
                            }
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                emitVisible(segment.substring(k + 2, end))
                            }
                            if (touched) {
                                withStyle(SpanStyle(color = mutedColor)) { emitVisible("**") }
                            } else {
                                emitHidden("**")
                            }
                            k = end + 2
                        } else {
                            emitVisibleChar(segment[k])
                            k++
                        }
                    }
                    else -> {
                        emitVisibleChar(segment[k])
                        k++
                    }
                }
            }
        }

        val lines = raw.split("\n")
        val styled = buildAnnotatedString {
            var lineOffset = 0
            var i = 0
            var activeCallout: CalloutPalette? = null

            while (i < lines.size) {
                val line = lines[i]
                val hasNextLine = i + 1 < lines.size
                val trimmed = line.trimStart()

                // ── 1. Multi-line Code Fence (```lang ... ``` or ~~~lang ... ~~~) ──
                val fenceOpen = parseFenceOpen(trimmed)
                if (fenceOpen != null) {
                    val (fenceChar, fenceLen) = fenceOpen
                    activeCallout = null
                    val langName = trimmed.drop(fenceLen).trim()
                    val openStart = lineOffset
                    val openEnd = lineOffset + line.length
                    val openTouched = selectionTouches(openStart, openEnd)
                    // Keep identical font metrics whether touched or untouched (no ParagraphStyle, so no phantom lines)
                    val openStyle = if (openTouched) {
                        SpanStyle(color = mutedColor, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    } else {
                        SpanStyle(color = Color.Transparent, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    }
                    withStyle(openStyle) { emitVisible(line) }
                    if (hasNextLine) emitVisible("\n")
                    lineOffset += line.length + if (hasNextLine) 1 else 0

                    // Collect code lines until matching closing fence
                    val codeLines = mutableListOf<String>()
                    var j = i + 1
                    while (j < lines.size && !isFenceClose(lines[j].trimStart(), fenceChar, fenceLen)) {
                        codeLines.add(lines[j])
                        j++
                    }

                    val codeBody = codeLines.joinToString("\n")
                    val highlights = computeCodeHighlights(codeBody, langName, darkMode = false)
                    var bodyCharOffset = 0

                    for ((codeIdx, codeLine) in codeLines.withIndex()) {
                        val actualLineIdx = i + 1 + codeIdx
                        val codeHasNext = actualLineIdx + 1 < lines.size
                        val lineStartInBody = bodyCharOffset
                        val lineEndInBody = bodyCharOffset + codeLine.length
                        val lineStartInStyled = transCursor

                        if (codeLine.isNotEmpty()) {
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 14.sp,
                                    color = codeTextColor,
                                )
                            ) {
                                emitVisible(codeLine)
                            }
                        }
                        // Map Highlights spans from codeBody coordinates into this line's transformed AnnotatedString range
                        for (hl in highlights) {
                            val hlStart = hl.location.start
                            val hlEnd = hl.location.end
                            val overlapStart = maxOf(hlStart, lineStartInBody)
                            val overlapEnd = minOf(hlEnd, lineEndInBody)
                            if (overlapStart < overlapEnd) {
                                val targetStart = lineStartInStyled + (overlapStart - lineStartInBody)
                                val targetEnd = lineStartInStyled + (overlapEnd - lineStartInBody)
                                when (hl) {
                                    is ColorHighlight -> addStyle(
                                        SpanStyle(color = Color(hl.rgb).copy(alpha = 1f)),
                                        targetStart,
                                        targetEnd,
                                    )
                                    is BoldHighlight -> addStyle(
                                        SpanStyle(fontWeight = FontWeight.Bold),
                                        targetStart,
                                        targetEnd,
                                    )
                                }
                            }
                        }

                        if (codeHasNext) emitVisible("\n")
                        lineOffset += codeLine.length + if (codeHasNext) 1 else 0
                        bodyCharOffset += codeLine.length + 1
                    }

                    if (j < lines.size) {
                        val closeLine = lines[j]
                        val closeHasNext = j + 1 < lines.size
                        val closeStart = lineOffset
                        val closeEnd = lineOffset + closeLine.length
                        val closeStyle = if (selectionTouches(closeStart, closeEnd)) {
                            SpanStyle(color = mutedColor, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        } else {
                            SpanStyle(color = Color.Transparent, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        }
                        withStyle(closeStyle) { emitVisible(closeLine) }
                        if (closeHasNext) emitVisible("\n")
                        lineOffset += closeLine.length + if (closeHasNext) 1 else 0
                        i = j + 1
                    } else {
                        i = j
                    }
                    continue
                }

                // ── 2. Standalone Image Line (![alt](url) or ![alt](url)(zoom=120)) ──
                val imageMatch = IMAGE_LINE_REGEX.matchEntire(line)
                if (imageMatch != null) {
                    activeCallout = null
                    val url = imageMatch.groupValues[2]
                    val zoomPercent = parseImageZoomPercent(imageMatch.groupValues.getOrNull(3))
                    val fallbackHeight = imageHeightSp * zoomPercent / 100f
                    val imgHeight = renderedImageHeightsDp["$url@$zoomPercent"] ?: fallbackHeight
                    val reservedHeightDp = 24f + imgHeight
                    val reservedHeightSp = reservedHeightDp / fontScale.coerceAtLeast(0.1f)
                    val lineEnd = lineOffset + line.length
                    // Keep identical font metrics whether touched or untouched so line top/height never jump
                    val imgTextStyle = if (selectionTouches(lineOffset, lineEnd)) {
                        SpanStyle(color = mutedColor, fontSize = 13.sp)
                    } else {
                        SpanStyle(color = Color.Transparent, fontSize = 13.sp)
                    }
                    withStyle(
                        ParagraphStyle(
                            lineHeight = reservedHeightSp.sp,
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Top,
                                trim = LineHeightStyle.Trim.None,
                            ),
                        )
                    ) {
                        withStyle(imgTextStyle) { emitVisible(line) }
                    }
                    if (hasNextLine) emitVisible("\n")
                    lineOffset += line.length + if (hasNextLine) 1 else 0
                    i++
                    continue
                }

                // ── 3. Callouts & Blockquotes (> [!info] ...) ───────────────────
                if (line.startsWith(">")) {
                    val afterGt = if (line.startsWith("> ")) line.substring(2) else line.substring(1)
                    val gtLen = if (line.startsWith("> ")) 2 else 1
                    val calloutMatch = CALLOUT_REGEX.find(afterGt)
                    if (calloutMatch != null) {
                        val type = calloutMatch.groupValues[1].lowercase()
                        val palette = CALLOUT_COLORS[type] ?: CALLOUT_COLORS["note"]!!
                        activeCallout = palette

                        val afterBracketIdx = gtLen + "[!${calloutMatch.groupValues[1]}]".length
                        val markerPrefixLen = if (afterBracketIdx < line.length && line[afterBracketIdx] == ' ') {
                            afterBracketIdx + 1
                        } else {
                            afterBracketIdx
                        }
                        val markerEnd = lineOffset + markerPrefixLen
                        val touched = selectionTouches(lineOffset, lineOffset + line.length)
                        // Keep identical font metrics and omit ParagraphStyle so callout height never shifts
                        // and MultiParagraph never inserts phantom lines between callout lines.
                        if (touched) {
                            withStyle(SpanStyle(color = mutedColor)) {
                                emitVisible(line.substring(0, markerPrefixLen))
                            }
                        } else {
                            // Keep 3 chars at normal size (~icon width + gap) and omit the rest of
                            // "> [!type] " so the title sits right next to the icon without a wide gap.
                            val spacerChars = minOf(3, markerPrefixLen)
                            withStyle(SpanStyle(color = Color.Transparent)) {
                                emitVisible(line.substring(0, spacerChars))
                            }
                            if (spacerChars < markerPrefixLen) {
                                emitHidden(line.substring(spacerChars, markerPrefixLen))
                            }
                        }
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            appendInlineWithHidingMapped(
                                segment = line.substring(markerPrefixLen),
                                baseOffset = markerEnd,
                            )
                        }
                        if (hasNextLine) emitVisible("\n")
                    } else if (activeCallout != null) {
                        val gtEnd = lineOffset + gtLen
                        val touched = selectionTouches(lineOffset, lineOffset + line.length)
                        val gtStyle = if (touched) {
                            SpanStyle(color = mutedColor)
                        } else {
                            SpanStyle(color = Color.Transparent)
                        }
                        withStyle(gtStyle) { emitVisible(line.substring(0, gtLen)) }
                        appendInlineWithHidingMapped(
                            segment = afterGt,
                            baseOffset = gtEnd,
                        )
                        if (hasNextLine) emitVisible("\n")
                    } else {
                        val gtEnd = lineOffset + gtLen
                        withStyle(SpanStyle(color = mutedColor)) { emitVisible(line.substring(0, gtLen)) }
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            appendInlineWithHidingMapped(
                                segment = afterGt,
                                baseOffset = gtEnd,
                            )
                        }
                        if (hasNextLine) emitVisible("\n")
                    }
                    lineOffset += line.length + if (hasNextLine) 1 else 0
                    i++
                    continue
                } else {
                    activeCallout = null
                }

                // ── 4. Markdown Table Row (| col | col |) ───────────────────────
                if (line.startsWith("|")) {
                    if (isTableSeparatorRow(line)) {
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = mutedColor)) {
                            emitVisible(line)
                        }
                    } else {
                        val nextIsSeparator = i + 1 < lines.size && isTableSeparatorRow(lines[i + 1])
                        val cellWeight = if (nextIsSeparator) FontWeight.Bold else FontWeight.Normal
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = cellWeight)) {
                            var pos = 0
                            var cellStart = 0
                            while (pos < line.length) {
                                if (line[pos] == '|') {
                                    if (pos > cellStart) {
                                        appendInlineWithHidingMapped(
                                            segment = line.substring(cellStart, pos),
                                            baseOffset = lineOffset + cellStart,
                                        )
                                    }
                                    withStyle(SpanStyle(color = mutedColor)) { emitVisible("|") }
                                    pos++
                                    cellStart = pos
                                } else {
                                    pos++
                                }
                            }
                            if (pos > cellStart) {
                                appendInlineWithHidingMapped(
                                    segment = line.substring(cellStart, pos),
                                    baseOffset = lineOffset + cellStart,
                                )
                            }
                        }
                    }
                    if (hasNextLine) emitVisible("\n")
                    lineOffset += line.length + if (hasNextLine) 1 else 0
                    i++
                    continue
                }

                // ── 5. Headings, Bullet Lists, Paragraphs ───────────────────────
                val type = detectBlockType(line)
                val prefix = prefixFor(type)
                val prefixEnd = lineOffset + prefix.length
                val body = line.removePrefix(prefix)
                val bodyBaseOffset = prefixEnd
                val baseStyle = blockTextStyle(type)

                withStyle(baseStyle) {
                    if (prefix.isNotEmpty()) {
                        if (body.isBlank() || selectionTouches(lineOffset, prefixEnd)) {
                            withStyle(SpanStyle(color = mutedColor)) { emitVisible(prefix) }
                        } else {
                            emitHidden(prefix)
                        }
                    }

                    appendInlineWithHidingMapped(
                        segment = body,
                        baseOffset = bodyBaseOffset,
                    )
                }

                if (hasNextLine) emitVisible("\n")
                lineOffset += line.length + if (hasNextLine) 1 else 0
                i++
            }
        }

        origToTrans[raw.length] = transCursor
        transToOrig.add(raw.length)

        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, origToTrans.lastIndex)]

            override fun transformedToOriginal(offset: Int): Int =
                transToOrig[offset.coerceIn(0, transToOrig.lastIndex)]
        }
        lastOffsetMapping = mapping

        return TransformedText(styled, mapping)
    }

    private fun computeCodeHighlights(code: String, language: String, darkMode: Boolean) = runCatching {
        if (code.isBlank()) return@runCatching emptyList()
        val normalized = when (language.lowercase()) {
            "kt", "kts" -> "kotlin"
            "py" -> "python"
            "js" -> "javascript"
            "ts" -> "typescript"
            "sh", "bash", "zsh" -> "shell"
            "yml" -> "yaml"
            "rb" -> "ruby"
            "rs" -> "rust"
            "cs" -> "csharp"
            "c++" -> "cpp"
            else -> language
        }
        val lang = SyntaxLanguage.getByName(normalized) ?: SyntaxLanguage.DEFAULT
        Highlights.Builder()
            .code(code)
            .theme(SyntaxThemes.atom(darkMode = darkMode))
            .language(lang)
            .build()
            .getHighlights()
    }.getOrDefault(emptyList())

    private fun blockTextStyle(type: BlockType): SpanStyle = when (type) {
        BlockType.HEADING1 -> SpanStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold)
        BlockType.HEADING2 -> SpanStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold)
        BlockType.HEADING3 -> SpanStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        BlockType.BLOCKQUOTE -> SpanStyle(fontStyle = FontStyle.Italic)
        else -> SpanStyle()
    }
}

/**
 * Updates [oldIds] for [oldLines] -> [newLines] preserving IDs for unchanged prefix and suffix lines.
 */
internal fun updateLineIds(
    oldLines: List<String>,
    oldIds: List<String>,
    newLines: List<String>,
    maxPrefix: Int = Int.MAX_VALUE,
    nextTempId: () -> String,
): List<String> {
    if (oldIds.size != oldLines.size) {
        return List(newLines.size) { "b$it" }
    }
    var prefix = 0
    val minSize = minOf(oldLines.size, newLines.size)
    val prefixLimit = minOf(minSize, maxPrefix)
    while (prefix < prefixLimit && oldLines[prefix] == newLines[prefix]) {
        prefix++
    }
    var suffix = 0
    while (suffix < (minSize - prefix) &&
        oldLines[oldLines.size - 1 - suffix] == newLines[newLines.size - 1 - suffix]
    ) {
        suffix++
    }

    val result = ArrayList<String>(newLines.size)
    for (i in 0 until prefix) result.add(oldIds[i])
    val middleNewCount = newLines.size - prefix - suffix
    val middleOldCount = oldLines.size - prefix - suffix
    for (i in 0 until middleNewCount) {
        if (i < middleOldCount) {
            result.add(oldIds[prefix + i])
        } else {
            result.add(nextTempId())
        }
    }
    for (i in 0 until suffix) {
        result.add(oldIds[oldIds.size - suffix + i])
    }
    return result
}

private fun extractLinks(text: String): List<LinkSpan> {
    val links = mutableListOf<LinkSpan>()
    var i = 0
    while (i < text.length) {
        if (text[i] == '[' && (i == 0 || text[i - 1] != '!')) {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    val url = text.substring(closeBracket + 2, closeParen)
                    links.add(LinkSpan(i, closeParen + 1, url))
                    i = closeParen + 1
                    continue
                }
            }
        }
        i++
    }
    return links
}

/**
 * Unified Obsidian-style Live Preview markdown editor backed by a single [BasicTextField].
 *
 * Supports native multi-line selection (including empty lines), cursor-aware delimiter
 * hiding, links, syntax-highlighted code fences, callouts, tables, inline images,
 * clipboard image paste, and per-line [LayoutAnchor] publishing from [TextLayoutResult].
 */
@Composable
fun LiveMarkdownEditor(
    content: String,
    onContentChange: (String) -> Unit,
    scrollOffsetPx: Int,
    zoomScale: Float,
    viewportHeightPx: Int = 0,
    onScrollOffsetChange: (Int) -> Unit,
    onContentHeightChanged: (Int) -> Unit,
    onAnchorsChanged: (Map<String, LayoutAnchor>) -> Unit,
    noteParentDir: String? = null,
    modifier: Modifier = Modifier,
) {
    val localDensity = LocalDensity.current
    val density = localDensity.density
    val fontScale = localDensity.fontScale
    val coroutineScope = rememberCoroutineScope()
    val kernel = LocalAppKernel.current
    val uriHandler = LocalUriHandler.current

    var tfValue by remember { mutableStateOf(TextFieldValue(content)) }
    var tempIdCounter by remember { mutableStateOf(0) }
    var trackedLines by remember { mutableStateOf(content.split("\n")) }
    var lineIds by remember { mutableStateOf(List(trackedLines.size) { "b$it" }) }
    var lastTextLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var preferredCursorX by remember { mutableStateOf<Float?>(null) }
    var latestAnchors by remember { mutableStateOf<Map<String, LayoutAnchor>>(emptyMap()) }
    val renderedImageHeightsDp = remember { mutableStateMapOf<String, Float>() }
    var keepCursorVisiblePending by remember { mutableStateOf(false) }

    // Sync external content updates (initial load, sync reload)
    LaunchedEffect(content) {
        if (content != tfValue.text) {
            val newLines = content.split("\n")
            lineIds = updateLineIds(trackedLines, lineIds, newLines) { "b_new_${++tempIdCounter}" }
            trackedLines = newLines
            tfValue = tfValue.copy(
                text = content,
                selection = TextRange(tfValue.selection.start.coerceIn(0, content.length)),
            )
        }
    }

    val translations = rememberPluginTranslations()
    val isDarkTheme = isSystemInDarkTheme()
    val clipboardManager = LocalClipboardManager.current
    val linkColor = MaterialTheme.colorScheme.primary
    val codeCardBackground = Color(0xFFF3F4F6)
    val codeCardBorder = Color(0xFFD1D5DB)
    val codeTextColor = Color(0xFF1F2937)
    val onSurfaceVariant = Color(0xFF4B5563)
    val imageHeightsSnapshot = renderedImageHeightsDp.toMap()

    val codeBlocks = remember(trackedLines, tfValue.selection) {
        val selMin = minOf(tfValue.selection.start, tfValue.selection.end)
        val selMax = maxOf(tfValue.selection.start, tfValue.selection.end)
        val result = mutableListOf<CodeBlockEntry>()
        var offset = 0
        var i = 0
        while (i < trackedLines.size) {
            val line = trackedLines[i]
            val trimmed = line.trimStart()
            val fenceOpen = parseFenceOpen(trimmed)
            if (fenceOpen != null) {
                val (fenceChar, fenceLen) = fenceOpen
                val langName = trimmed.drop(fenceLen).trim()
                val openTouched = selMax >= offset && selMin <= offset + line.length
                val codeLines = mutableListOf<String>()
                var j = i + 1
                var endOffset = offset + line.length
                while (j < trackedLines.size && !isFenceClose(trackedLines[j].trimStart(), fenceChar, fenceLen)) {
                    codeLines.add(trackedLines[j])
                    endOffset += 1 + trackedLines[j].length
                    j++
                }
                val endIdx = if (j < trackedLines.size) {
                    endOffset += 1 + trackedLines[j].length
                    j
                } else {
                    j - 1
                }
                result.add(
                    CodeBlockEntry(
                        startLineIndex = i,
                        endLineIndex = endIdx.coerceAtLeast(i),
                        language = langName,
                        codeBody = codeLines.joinToString("\n"),
                        isOpenLineTouched = openTouched,
                    )
                )
                offset = endOffset + 1
                i = endIdx + 1
                continue
            }
            offset += line.length + 1
            i++
        }
        result
    }

    val calloutBlocks = remember(trackedLines, tfValue.selection) {
        val selMin = minOf(tfValue.selection.start, tfValue.selection.end)
        val selMax = maxOf(tfValue.selection.start, tfValue.selection.end)
        val result = mutableListOf<CalloutBlockEntry>()
        var offset = 0
        var i = 0
        while (i < trackedLines.size) {
            val line = trackedLines[i]
            if (line.startsWith(">")) {
                val gtLen = if (line.startsWith("> ")) 2 else 1
                val match = CALLOUT_REGEX.find(line.substring(gtLen))
                if (match != null) {
                    val type = match.groupValues[1].lowercase()
                    val palette = CALLOUT_COLORS[type] ?: CALLOUT_COLORS["note"]!!
                    val blockStartOffset = offset
                    var endIdx = i
                    var endOffset = offset + line.length
                    while (endIdx + 1 < trackedLines.size && trackedLines[endIdx + 1].startsWith(">")) {
                        val nextLine = trackedLines[endIdx + 1]
                        val nextGt = if (nextLine.startsWith("> ")) 2 else 1
                        if (CALLOUT_REGEX.find(nextLine.substring(nextGt)) != null) break
                        endIdx++
                        endOffset += 1 + nextLine.length
                    }
                    val headerLineEnd = blockStartOffset + line.length
                    val headerTouched = selMax >= blockStartOffset && selMin <= headerLineEnd
                    result.add(
                        CalloutBlockEntry(
                            startLineIndex = i,
                            endLineIndex = endIdx,
                            type = type,
                            palette = palette,
                            isTouched = headerTouched,
                        )
                    )
                    offset = endOffset + 1
                    i = endIdx + 1
                    continue
                }
            }
            offset += line.length + 1
            i++
        }
        result
    }

    val transformation = remember(
        tfValue.selection,
        linkColor,
        imageHeightsSnapshot,
        isDarkTheme,
        codeTextColor,
        fontScale,
    ) {
        LiveMarkdownVisualTransformation(
            selection = tfValue.selection,
            linkColor = linkColor,
            codeTextColor = codeTextColor,
            renderedImageHeightsDp = imageHeightsSnapshot,
            isDarkTheme = isDarkTheme,
            fontScale = fontScale,
        )
    }

    // Keep cursor visible only on local edits / cursor navigation (never on sync reload or image load)
    LaunchedEffect(tfValue.selection, lastTextLayout) {
        if (!keepCursorVisiblePending) return@LaunchedEffect
        if (viewportHeightPx <= 0) return@LaunchedEffect
        val layout = lastTextLayout ?: return@LaunchedEffect
        keepCursorVisiblePending = false
        if (!tfValue.selection.collapsed) return@LaunchedEffect
        val offset = transformation.lastOffsetMapping
            .originalToTransformed(tfValue.selection.start)
            .coerceIn(0, layout.layoutInput.text.length)
        val cursorRect = layout.getCursorRect(offset)
        val topPaddingPx = 16f * density
        val cursorTopScreen = (topPaddingPx + cursorRect.top) * zoomScale - scrollOffsetPx
        val cursorBottomScreen = (topPaddingPx + cursorRect.bottom) * zoomScale - scrollOffsetPx
        if (cursorBottomScreen > viewportHeightPx.toFloat()) {
            val delta = (cursorBottomScreen - viewportHeightPx.toFloat()).roundToInt()
            onScrollOffsetChange(scrollOffsetPx + delta)
        } else if (cursorTopScreen < 0f) {
            val delta = (-cursorTopScreen).roundToInt()
            onScrollOffsetChange((scrollOffsetPx - delta).coerceAtLeast(0))
        }
    }

    // Recompute per-line LayoutAnchors whenever text layout or lineIds settle
    LaunchedEffect(lastTextLayout, lineIds, density, zoomScale) {
        val layout = lastTextLayout ?: return@LaunchedEffect
        val offsetMapping = transformation.lastOffsetMapping
        val raw = tfValue.text
        val lines = raw.split("\n")
        val topPaddingDp = 16f
        val transformedLen = layout.layoutInput.text.length

        val anchors = LinkedHashMap<String, LayoutAnchor>(lines.size)
        var charOffset = 0
        for (idx in lines.indices) {
            val id = lineIds.getOrNull(idx) ?: "b$idx"
            val tStart = offsetMapping.originalToTransformed(charOffset).coerceIn(0, transformedLen)
            val tEnd = offsetMapping.originalToTransformed(charOffset + lines[idx].length).coerceIn(0, transformedLen)
            val startVisualLine = layout.getLineForOffset(tStart)
            val endVisualLine = layout.getLineForOffset(tEnd)
            val topYDp = topPaddingDp + layout.getLineTop(startVisualLine) / density
            val bottomYDp = topPaddingDp + layout.getLineBottom(endVisualLine) / density
            anchors[id] = LayoutAnchor(
                id = id,
                topYDp = topYDp,
                heightDp = (bottomYDp - topYDp).coerceAtLeast(16f),
                index = idx,
                isFixedPage = false,
            )
            charOffset += lines[idx].length + 1
        }
        latestAnchors = anchors
        onAnchorsChanged(anchors)
        onContentHeightChanged(((layout.size.height + (32f * density)) * zoomScale).roundToInt())
    }

    val inlineImages = remember(trackedLines) {
        trackedLines.mapIndexedNotNull { idx, line ->
            IMAGE_LINE_REGEX.matchEntire(line)?.let { m ->
                InlineImageEntry(
                    lineIndex = idx,
                    alt = m.groupValues[1],
                    url = m.groupValues[2],
                    zoomPercent = parseImageZoomPercent(m.groupValues.getOrNull(3)),
                )
            }
        }
    }
    val links = remember(tfValue.text) { extractLinks(tfValue.text) }
    val isCursorOnImageLine = remember(trackedLines, tfValue.selection) {
        if (!tfValue.selection.collapsed) return@remember false
        val pos = tfValue.selection.start
        var offset = 0
        for (line in trackedLines) {
            val end = offset + line.length
            if (pos in offset..end) {
                return@remember IMAGE_LINE_REGEX.matches(line)
            }
            offset = end + 1
        }
        false
    }

    Box(
        modifier = modifier
            .wrapContentHeight(unbounded = true, align = Alignment.Top)
            .graphicsLayer {
                translationY = -(scrollOffsetPx / zoomScale)
            },
    ) {
        BasicTextField(
            value = tfValue,
            onValueChange = { rawUpdated ->
                preferredCursorX = null
                val updated = applyAutoCloseBrackets(tfValue, rawUpdated)
                val textChanged = updated.text != tfValue.text
                if (textChanged) {
                    val editOffset = minOf(tfValue.selection.start, updated.selection.start)
                        .coerceIn(0, tfValue.text.length)
                    val editLineIndex = tfValue.text.substring(0, editOffset).count { it == '\n' }
                    val newLines = updated.text.split("\n")
                    lineIds = updateLineIds(
                        oldLines = trackedLines,
                        oldIds = lineIds,
                        newLines = newLines,
                        maxPrefix = editLineIndex,
                    ) { "b_new_${++tempIdCounter}" }
                    trackedLines = newLines
                }
                tfValue = updated
                keepCursorVisiblePending = true
                if (textChanged) {
                    onContentChange(updated.text)
                }
            },
            visualTransformation = transformation,
            cursorBrush = if (isCursorOnImageLine) SolidColor(Color.Transparent) else SolidColor(Color.Black),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = Color.Black,
            ),
            onTextLayout = { result ->
                lastTextLayout = result
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 600.dp)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .drawBehind {
                    val cardRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                    val borderStroke = Stroke(width = 1.dp.toPx())
                    val sideOutsetPx = 12.dp.toPx()
                    val cardLeft = -sideOutsetPx
                    val cardWidth = size.width + sideOutsetPx * 2f

                    for (codeBlock in codeBlocks) {
                        val startId = lineIds.getOrNull(codeBlock.startLineIndex) ?: continue
                        val endId = lineIds.getOrNull(codeBlock.endLineIndex) ?: continue
                        val startAnchor = latestAnchors[startId] ?: continue
                        val endAnchor = latestAnchors[endId] ?: continue
                        val topPx = (startAnchor.topYDp - 16f - 1f) * density
                        val bottomPx = (endAnchor.topYDp + endAnchor.heightDp - 16f + 1f) * density
                        val cardHeight = (bottomPx - topPx).coerceAtLeast(0f)
                        drawRoundRect(
                            color = codeCardBackground,
                            topLeft = Offset(cardLeft, topPx),
                            size = Size(cardWidth, cardHeight),
                            cornerRadius = cardRadius,
                        )
                        drawRoundRect(
                            color = codeCardBorder,
                            topLeft = Offset(cardLeft, topPx),
                            size = Size(cardWidth, cardHeight),
                            cornerRadius = cardRadius,
                            style = borderStroke,
                        )
                        if (!codeBlock.isOpenLineTouched) {
                            val headerBottomY = topPx + 26.dp.toPx()
                            drawLine(
                                color = codeCardBorder,
                                start = Offset(cardLeft, headerBottomY),
                                end = Offset(cardLeft + cardWidth, headerBottomY),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                    }

                    for (callout in calloutBlocks) {
                        val startId = lineIds.getOrNull(callout.startLineIndex) ?: continue
                        val endId = lineIds.getOrNull(callout.endLineIndex) ?: continue
                        val startAnchor = latestAnchors[startId] ?: continue
                        val endAnchor = latestAnchors[endId] ?: continue
                        val topPx = (startAnchor.topYDp - 16f - 1f) * density
                        val bottomPx = (endAnchor.topYDp + endAnchor.heightDp - 16f + 3f) * density
                        val cardHeight = (bottomPx - topPx).coerceAtLeast(0f)
                        drawRoundRect(
                            color = callout.palette.background,
                            topLeft = Offset(cardLeft, topPx),
                            size = Size(cardWidth, cardHeight),
                            cornerRadius = cardRadius,
                        )
                        drawRoundRect(
                            color = callout.palette.accentColor.copy(alpha = 0.3f),
                            topLeft = Offset(cardLeft, topPx),
                            size = Size(cardWidth, cardHeight),
                            cornerRadius = cardRadius,
                            style = borderStroke,
                        )
                    }
                }
                .drawWithContent {
                    drawContent()
                    if (isCursorOnImageLine && tfValue.selection.collapsed) {
                        val layout = lastTextLayout
                        if (layout != null) {
                            val offset = transformation.lastOffsetMapping
                                .originalToTransformed(tfValue.selection.start)
                                .coerceIn(0, layout.layoutInput.text.length)
                            val lineCheckOffset = if (offset > 0 && layout.layoutInput.text.getOrNull(offset) == '\n') {
                                offset - 1
                            } else {
                                offset
                            }
                            val lineIdx = layout.getLineForOffset(lineCheckOffset)
                            val lineTop = layout.getLineTop(lineIdx)
                            val cursorX = if (offset > lineCheckOffset) {
                                layout.getLineRight(lineIdx)
                            } else {
                                layout.getHorizontalPosition(offset, usePrimaryDirection = true)
                            }
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(cursorX, lineTop + 2.dp.toPx()),
                                size = Size(2.dp.toPx(), 20.dp.toPx()),
                            )
                        }
                    }
                }
                .pointerInput(lastTextLayout, links) {
                    awaitEachGesture {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val down = event.changes.firstOrNull { it.pressed } ?: return@awaitEachGesture
                        val isModClick = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
                        if (!isModClick) return@awaitEachGesture
                        val layout = lastTextLayout ?: return@awaitEachGesture
                        val offset = transformation.lastOffsetMapping
                            .transformedToOriginal(layout.getOffsetForPosition(down.position))
                        val hit = links.firstOrNull { offset in it.start until it.end } ?: return@awaitEachGesture
                        down.consume()
                        runCatching { uriHandler.openUri(hit.url) }
                    }
                }
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown &&
                        !keyEvent.isCtrlPressed &&
                        !keyEvent.isMetaPressed &&
                        !keyEvent.isAltPressed &&
                        (keyEvent.key == Key.DirectionUp || keyEvent.key == Key.DirectionDown)
                    ) {
                        val layout = lastTextLayout ?: return@onPreviewKeyEvent false
                        val offsetMapping = transformation.lastOffsetMapping
                        val textLen = tfValue.text.length
                        val transformedLen = layout.layoutInput.text.length
                        val currentOrigOffset = tfValue.selection.end.coerceIn(0, textLen)
                        val currentOffset = offsetMapping.originalToTransformed(currentOrigOffset).coerceIn(0, transformedLen)
                        val currentLine = layout.getLineForOffset(currentOffset)
                        val currentLineStart = layout.getLineStart(currentLine)
                        val delta = if (keyEvent.key == Key.DirectionUp) -1 else 1
                        var targetLine = currentLine + delta
                        // Skip any zero-length phantom visual lines at ParagraphStyle boundaries (e.g. around images)
                        while (targetLine in 0 until layout.lineCount) {
                            val ls = layout.getLineStart(targetLine)
                            val le = layout.getLineEnd(targetLine, visibleEnd = true).coerceIn(ls, transformedLen)
                            val isPhantom = (ls == le && ls == currentOffset) ||
                                (delta < 0 && ls == currentLineStart && le == currentLineStart)
                            if (!isPhantom) break
                            targetLine += delta
                        }
                        val x = preferredCursorX
                            ?: layout.getHorizontalPosition(currentOffset, usePrimaryDirection = true).also {
                                preferredCursorX = it
                            }
                        fun resolveOffsetOnLine(lineIdx: Int): Int {
                            val lineTop = layout.getLineTop(lineIdx)
                            val lineBottom = layout.getLineBottom(lineIdx)
                            val candidate = layout
                                .getOffsetForPosition(Offset(x, (lineTop + lineBottom) / 2f))
                                .coerceIn(0, transformedLen)
                            val lineStart = layout.getLineStart(lineIdx)
                            val lineEnd = layout.getLineEnd(lineIdx, visibleEnd = true).coerceIn(lineStart, transformedLen)
                            return if (candidate !in lineStart..lineEnd) {
                                if (x <= layout.getLineLeft(lineIdx)) lineStart else lineEnd
                            } else {
                                candidate
                            }
                        }
                        var newTransOffset = when {
                            targetLine < 0 -> 0
                            targetLine >= layout.lineCount -> transformedLen
                            else -> resolveOffsetOnLine(targetLine)
                        }
                        // If a ParagraphStyle boundary caused newTransOffset == currentOffset, keep stepping
                        while (newTransOffset == currentOffset && targetLine in 0 until layout.lineCount) {
                            targetLine += delta
                            newTransOffset = when {
                                targetLine < 0 -> 0
                                targetLine >= layout.lineCount -> transformedLen
                                else -> resolveOffsetOnLine(targetLine)
                            }
                        }
                        val newOffset = offsetMapping.transformedToOriginal(newTransOffset).coerceIn(0, textLen)
                        val newSelection = if (keyEvent.isShiftPressed) {
                            TextRange(tfValue.selection.start, newOffset)
                        } else {
                            TextRange(newOffset)
                        }
                        tfValue = tfValue.copy(selection = newSelection)
                        keepCursorVisiblePending = true
                        return@onPreviewKeyEvent true
                    }
                    if (keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.key != Key.DirectionUp &&
                        keyEvent.key != Key.DirectionDown
                    ) {
                        preferredCursorX = null
                    }
                    if (keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.key == Key.V &&
                        (keyEvent.isCtrlPressed || keyEvent.isMetaPressed) &&
                        hasClipboardImage()
                    ) {
                        coroutineScope.launch {
                            val img = readClipboardImage() ?: return@launch
                            val fileName = "paste-${Clock.System.now().toEpochMilliseconds()}.${img.extension}"
                            val relativeLink = "./images/$fileName"
                            val workspacePath = resolveWorkspaceRelativePath(relativeLink, noteParentDir)
                            val writeOk = kernel.sendRequest<Unit>(
                                targetNamespace = "org.twonote.io",
                                action = "workspace.writeBytes",
                                payload = FileWriteBytesRequest(workspacePath, img.bytes),
                            ).isSuccess
                            if (writeOk) {
                                val selMin = minOf(tfValue.selection.start, tfValue.selection.end)
                                val selMax = maxOf(tfValue.selection.start, tfValue.selection.end)
                                val before = tfValue.text.substring(0, selMin)
                                val after = tfValue.text.substring(selMax)
                                val needsLeadingNewline = before.isNotEmpty() && !before.endsWith("\n")
                                val needsTrailingNewline = after.isNotEmpty() && !after.startsWith("\n")
                                val snippet = buildString {
                                    if (needsLeadingNewline) append("\n")
                                    append("![image]($relativeLink)")
                                    if (needsTrailingNewline) append("\n")
                                }
                                val newText = before + snippet + after
                                val newLines = newText.split("\n")
                                val editLineIndex = before.count { it == '\n' }
                                lineIds = updateLineIds(
                                    oldLines = trackedLines,
                                    oldIds = lineIds,
                                    newLines = newLines,
                                    maxPrefix = editLineIndex,
                                ) { "b_new_${++tempIdCounter}" }
                                trackedLines = newLines
                                val cursorPos = before.length + snippet.length - (if (needsTrailingNewline) 1 else 0)
                                tfValue = TextFieldValue(newText, TextRange(cursorPos))
                                keepCursorVisiblePending = true
                                onContentChange(newText)
                            }
                        }
                        true
                    } else {
                        false
                    }
                },
            decorationBox = { innerTextField ->
                if (tfValue.text.isEmpty()) {
                    Text(
                        text = translations[I18nKeys.typeHere],
                        style = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
                innerTextField()
            },
        )

        // Code block header overlays (language label + copy action) when opening fence is untouched
        for (codeBlock in codeBlocks) {
            if (codeBlock.isOpenLineTouched) continue
            val anchorId = lineIds.getOrNull(codeBlock.startLineIndex) ?: continue
            val anchor = latestAnchors[anchorId] ?: continue
            key("code-header-$anchorId-${codeBlock.language}") {
                Row(
                    modifier = Modifier
                        .offset(x = 24.dp, y = anchor.topYDp.dp - 2.dp)
                        .width(752.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = codeBlock.language.ifBlank { translations[I18nKeys.code] },
                        style = MaterialTheme.typography.labelSmall,
                        color = onSurfaceVariant,
                    )
                    Text(
                        text = translations[I18nKeys.copy],
                        style = MaterialTheme.typography.labelSmall,
                        color = linkColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                clipboardManager.setText(AnnotatedString(codeBlock.codeBody))
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // Callout header icon overlay when "> [!type]" is untouched
        for (callout in calloutBlocks) {
            if (callout.isTouched) continue
            val anchorId = lineIds.getOrNull(callout.startLineIndex) ?: continue
            val anchor = latestAnchors[anchorId] ?: continue
            key("callout-header-$anchorId-${callout.type}") {
                Box(
                    modifier = Modifier.offset(x = 24.dp, y = anchor.topYDp.dp + 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AppSvgIcon(
                        name = calloutIcon(callout.type),
                        size = IconSize.SMALL,
                        tint = callout.palette.accentColor,
                    )
                }
            }
        }

        // Inline image overlays positioned below the first text line at topYDp
        for (img in inlineImages) {
            val anchorId = lineIds.getOrNull(img.lineIndex) ?: continue
            val anchor = latestAnchors[anchorId] ?: continue
            val imgMaxHeightDp = (180f * img.zoomPercent / 100f).dp
            val heightKey = "${img.url}@${img.zoomPercent}"
            key("inline-img-$anchorId-$heightKey") {
                InlineNoteImage(
                    url = img.url,
                    alt = img.alt,
                    noteParentDir = noteParentDir,
                    zoomPercent = img.zoomPercent,
                    modifier = Modifier
                        .offset(x = 24.dp, y = anchor.topYDp.dp + 24.dp)
                        .widthIn(max = 752.dp)
                        .heightIn(max = imgMaxHeightDp)
                        .onSizeChanged { size ->
                            if (size.height > 0) {
                                val hDp = size.height / density
                                if (renderedImageHeightsDp[heightKey] != hDp) {
                                    renderedImageHeightsDp[heightKey] = hDp
                                }
                            }
                        }
                        .clip(RoundedCornerShape(8.dp)),
                )
            }
        }
    }
}

@Composable
private fun InlineNoteImage(
    url: String,
    alt: String,
    noteParentDir: String?,
    zoomPercent: Int = 100,
    modifier: Modifier = Modifier,
) {
    val isRemote = url.startsWith("http://") || url.startsWith("https://") ||
        url.startsWith("file://") || url.startsWith("content://") || url.startsWith("data:")

    val model: Any? = if (isRemote) {
        url
    } else {
        val kernel = LocalAppKernel.current
        val imagePath = remember(url, noteParentDir) {
            resolveWorkspaceRelativePath(url, noteParentDir)
        }
        var bytes by remember(imagePath) { mutableStateOf<ByteArray?>(null) }
        LaunchedEffect(imagePath) {
            bytes = kernel.sendRequest<ByteArray>(
                "org.twonote.io",
                "workspace.readBytes",
                FileOperation(imagePath),
            ).getOrNull()
        }
        bytes
    }

    if (model != null) {
        val painter = rememberAsyncImagePainter(
            model = ImageRequest.Builder(LocalPlatformContext.current)
                .data(model)
                .size(coil3.size.Size.ORIGINAL)
                .build(),
        )
        val intrinsic = painter.intrinsicSize
        val sizeModifier = if (intrinsic.width > 0f && intrinsic.height > 0f) {
            val maxW = 752f
            val maxH = 180f * zoomPercent / 100f
            val maxScale = maxOf(1f, zoomPercent / 100f)
            val scale = minOf(maxW / intrinsic.width, maxH / intrinsic.height, maxScale)
            Modifier.size(
                width = (intrinsic.width * scale).dp,
                height = (intrinsic.height * scale).dp,
            )
        } else {
            Modifier
        }
        Image(
            painter = painter,
            contentDescription = alt.ifBlank { null },
            alignment = Alignment.TopStart,
            contentScale = ContentScale.Fit,
            modifier = modifier.then(sizeModifier),
        )
    }
}
