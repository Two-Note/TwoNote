package org.twonote.plugins.markdown

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.compose.LocalMarkdownComponents
import com.mikepenz.markdown.compose.MarkdownElement
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownBlockQuote
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.ImageData
import com.mikepenz.markdown.model.ImageTransformer
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownAnnotatorConfig
import com.mikepenz.markdown.model.markdownPadding
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.SyntaxThemes
import okio.Path.Companion.toPath
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.twonote.api.LocalAppKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileOperation
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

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
            cursorBrush = SolidColor(Color.Black),
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 16.sp,
                color = Color.Black,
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

    /** Returns the base [SpanStyle] for a block type before inline tokens are applied. */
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


// ---------------------------------------------------------------------------
// Callout / Alert block
// ---------------------------------------------------------------------------

internal fun calloutIcon(type: String): String = when (type) {
    "info" -> "info"
    "todo" -> "todo"
    "note" -> "note"
    "warning", "warn", "caution", "attention" -> "warning"
    "danger", "error", "fail", "failure", "missing" -> "error"
    "bug" -> "bug"
    "tip", "hint", "important" -> "tip"
    "done", "success", "check" -> "check"
    "question", "help", "faq" -> "question"
    "abstract", "summary", "tldr" -> "note"
    else -> "info"
}

internal val CALLOUT_REGEX = Regex("""^\[!(\w+)\]\s*(.*)""")

internal val CALLOUT_COLORS = mapOf(
    "info" to CalloutPalette(0xFF0284C7),
    "note" to CalloutPalette(0xFF2563EB),
    "warning" to CalloutPalette(0xFFD97706),
    "warn" to CalloutPalette(0xFFD97706),
    "caution" to CalloutPalette(0xFFD97706),
    "attention" to CalloutPalette(0xFFD97706),
    "danger" to CalloutPalette(0xFFDC2626),
    "error" to CalloutPalette(0xFFDC2626),
    "fail" to CalloutPalette(0xFFDC2626),
    "failure" to CalloutPalette(0xFFDC2626),
    "missing" to CalloutPalette(0xFFDC2626),
    "tip" to CalloutPalette(0xFF059669),
    "hint" to CalloutPalette(0xFF059669),
    "important" to CalloutPalette(0xFF0891B2),
    "success" to CalloutPalette(0xFF059669),
    "done" to CalloutPalette(0xFF059669),
    "check" to CalloutPalette(0xFF059669),
    "question" to CalloutPalette(0xFF7C3AED),
    "help" to CalloutPalette(0xFF7C3AED),
    "faq" to CalloutPalette(0xFF7C3AED),
    "bug" to CalloutPalette(0xFFDC2626),
    "abstract" to CalloutPalette(0xFF0891B2),
    "summary" to CalloutPalette(0xFF0891B2),
    "tldr" to CalloutPalette(0xFF0891B2),
    "todo" to CalloutPalette(0xFF2563EB),
    "example" to CalloutPalette(0xFF7C3AED),
    "quote" to CalloutPalette(0xFF6B7280),
    "cite" to CalloutPalette(0xFF6B7280),
)

internal data class CalloutPalette(val accent: Long) {
    val accentColor: Color get() = Color(accent)
    val background: Color get() = Color(accent).copy(alpha = 0.08f)
}

@Composable
private fun CalloutBlockQuote(model: MarkdownComponentModel) {
    val content = model.content
    val node = model.node
    val typography = model.typography
    val markdownComponents = LocalMarkdownComponents.current

    val firstPara = node.children.firstOrNull { it.type == MarkdownElementTypes.PARAGRAPH }
    if (firstPara == null) {
        MarkdownBlockQuote(content, node, style = typography.quote)
        return
    }

    val rawText = content.substring(firstPara.startOffset, firstPara.endOffset)
    val firstLine = rawText.substringBefore("\n")
    val calloutMatch = CALLOUT_REGEX.find(firstLine)
    if (calloutMatch == null) {
        MarkdownBlockQuote(content, node, style = typography.quote)
        return
    }

    val type = calloutMatch.groupValues[1].lowercase()
    val title = calloutMatch.groupValues[2].trim()
    val palette = CALLOUT_COLORS[type] ?: CALLOUT_COLORS["note"]!!

    val markerEnd = firstPara.startOffset + calloutMatch.value.length

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(palette.background)
            .border(1.dp, palette.accentColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppSvgIcon(
                name = calloutIcon(type),
                size = IconSize.SMALL,
                tint = palette.accentColor,
            )
            if (title.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = typography.quote.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        }

        if (firstPara.endOffset > markerEnd) {
            Spacer(Modifier.height(8.dp))

            val bodyStart = if (markerEnd < firstPara.endOffset && content[markerEnd] == '\n') {
                markerEnd + 1
            } else {
                markerEnd
            }

            val bodyText = content.substring(bodyStart, firstPara.endOffset).trimStart()
            if (bodyText.isNotEmpty()) {
                Text(
                    text = bodyText,
                    style = typography.quote,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp),
                )
            }
        }

        var skippedFirst = false
        for (child in node.children) {
            when {
                child.type == MarkdownElementTypes.BLOCK_QUOTE -> {
                    MarkdownBlockQuote(content, child, style = typography.quote.copy(color = palette.accentColor))
                }
                child.type == MarkdownTokenTypes.EOL -> {}
                !skippedFirst && child === firstPara -> { skippedFirst = true }
                else -> {
                    MarkdownElement(
                        node = child,
                        components = markdownComponents,
                        content = content,
                        includeSpacer = false,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------

/**
 * Resolves a workspace-relative path by normalizing [link] against [noteParentDir].
 *
 * Uses [okio.Path] to resolve `.` and `..` segments. For `./images/foo.jpg` with
 * `noteParentDir = "subdir"` the result is `"subdir/images/foo.jpg"`.
 */
internal fun resolveWorkspaceRelativePath(link: String, noteParentDir: String?): String {
    val base = if (noteParentDir != null && noteParentDir.isNotEmpty()) {
        noteParentDir.toPath()
    } else {
        "".toPath()
    }
    return (base / link).normalized().toString()
}

/**
 * Creates an [ImageTransformer] that resolves images through the workspace IO plugin.
 *
 * Absolute URLs (http, https, file, content, data) are passed directly to Coil.
 * Relative paths are resolved against [noteParentDir] via [resolveWorkspaceRelativePath],
 * then read through the `workspace.readBytes` kernel capability for sandboxed access.
 */
@Composable
private fun rememberImageTransformer(noteParentDir: String?): ImageTransformer {
    return remember(noteParentDir) {
        object : ImageTransformer {
            /**
             * Loads the image at [link] — absolute URLs go directly to Coil, relative
             * paths are resolved to workspace-relative paths and fetched via kernel.
             */
            @Composable
            override fun transform(link: String): ImageData {
                if (link.startsWith("http://") || link.startsWith("https://") ||
                    link.startsWith("file://") || link.startsWith("content://") ||
                    link.startsWith("data:")
                ) {
                    val painter = rememberAsyncImagePainter(
                        model = ImageRequest.Builder(LocalPlatformContext.current)
                            .data(link)
                            .size(coil3.size.Size.ORIGINAL)
                            .build(),
                    )
                    return ImageData(painter = painter)
                }

                val kernel = LocalAppKernel.current
                val imagePath = remember(link) {
                    resolveWorkspaceRelativePath(link, noteParentDir)
                }
                var bytes by remember(imagePath) { mutableStateOf<ByteArray?>(null) }

                LaunchedEffect(imagePath) {
                    bytes = kernel.sendRequest<ByteArray>(
                        "org.twonote.io", "workspace.readBytes",
                        FileOperation(imagePath)
                    ).getOrNull()
                }

                val model: Any = bytes ?: imagePath
                val painter = rememberAsyncImagePainter(
                    model = ImageRequest.Builder(LocalPlatformContext.current)
                        .data(model)
                        .size(coil3.size.Size.ORIGINAL)
                        .build(),
                )
                return ImageData(painter = painter)
            }

            /** Delegates intrinsic size computation to the Coil3 transformer implementation. */
            @Composable
            override fun intrinsicSize(painter: Painter): Size {
                return Coil3ImageTransformerImpl.intrinsicSize(painter)
            }
        }
    }
}

/**
 * Renders markdown content as a styled preview using the multiplatform-markdown-renderer library.
 *
 * Local images (relative paths) are resolved against [noteParentDir], the workspace-relative
 * parent directory of the markdown file, and fetched through the IO plugin's `workspace.readBytes`
 * capability. Absolute URLs are loaded directly via Coil.
 *
 * @param content Raw markdown text to render.
 * @param modifier Modifier applied to the scrollable content container.
 * @param isDarkTheme Whether to use the dark syntax highlighting theme.
 * @param noteParentDir Workspace-relative parent directory of the note, used to resolve image links.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MarkdownPreview(
    content: String,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    noteParentDir: String? = null,
    onContentHeightChanged: (Int) -> Unit = {},
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val imageTransformer = rememberImageTransformer(noteParentDir)
    val highlightsBuilder = remember(isDarkTheme) {
        Highlights.Builder().theme(SyntaxThemes.atom(darkMode = isDarkTheme))
    }
    val processedContent = remember(content) { preserveBlankLines(content) }

    Markdown(
        content = processedContent,
        modifier = modifier
            .verticalScroll(scrollState)
            .onGloballyPositioned { coordinates ->
                onContentHeightChanged(coordinates.size.height)
            }
            .padding(16.dp),
        padding = markdownPadding(block = 8.dp),
        imageTransformer = imageTransformer,
        annotator = markdownAnnotator(
            config = markdownAnnotatorConfig(
                eolAsNewLine = true,
            ),
        ),
        components = markdownComponents(
            blockQuote = { CalloutBlockQuote(it) },
            codeBlock = {
                MarkdownHighlightedCodeBlock(
                    content = it.content,
                    node = it.node,
                    highlightsBuilder = highlightsBuilder,
                    showHeader = true,
                )
            },
            codeFence = {
                MarkdownHighlightedCodeFence(
                    content = it.content,
                    node = it.node,
                    highlightsBuilder = highlightsBuilder,
                    showHeader = true,
                )
            },
        ),
        colors = markdownColor(
            text = Color.Black,
            codeBackground = colorScheme.surfaceVariant,
            inlineCodeBackground = colorScheme.surfaceVariant,
            dividerColor = colorScheme.outlineVariant,
            tableBackground = colorScheme.surfaceVariant,
        ),
        typography = markdownTypography(
            h1 = typography.headlineLargeEmphasized,
            h2 = typography.headlineMedium,
            h3 = typography.headlineMedium,
            h4 = typography.titleLarge,
            h5 = typography.titleMedium,
            h6 = typography.titleSmall,
            paragraph = typography.bodyLarge,
            text = typography.bodyLarge,
            inlineCode = typography.bodyLarge.copy(
                fontFamily = FontFamily.Monospace,  // JetBrains Mono
            ),
            quote = typography.bodyMedium,
            list = typography.bodyLarge,
            textLink = TextLinkStyles(
                style = SpanStyle(
                    color = colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                ),
            ),
        ),
    )
}

/**
 * Preserves extra consecutive blank lines outside fenced code blocks by inserting
 * non-breaking space (`\u00A0`) spacer paragraphs so CommonMark does not collapse them.
 */
internal fun preserveBlankLines(content: String): String {
    val lines = content.split('\n')
    val result = ArrayList<String>(lines.size)
    var inFence = false
    var fenceChar = '\u0000'
    var fenceLen = 0
    var consecutiveBlank = 0

    for (line in lines) {
        val trimmed = line.trimStart()
        if (!inFence) {
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                val ch = trimmed[0]
                val len = trimmed.takeWhile { it == ch }.length
                if (len >= 3) {
                    inFence = true
                    fenceChar = ch
                    fenceLen = len
                }
            }
        } else if (trimmed.startsWith(fenceChar.toString().repeat(fenceLen)) &&
            trimmed.drop(fenceLen).all { it == fenceChar || it.isWhitespace() }
        ) {
            inFence = false
        }

        if (!inFence && line.isBlank()) {
            consecutiveBlank++
            if (consecutiveBlank >= 2) {
                result.add("\u00A0")
                result.add("")
            } else {
                result.add(line)
            }
        } else {
            consecutiveBlank = 0
            result.add(line)
        }
    }

    return result.joinToString("\n")
}
