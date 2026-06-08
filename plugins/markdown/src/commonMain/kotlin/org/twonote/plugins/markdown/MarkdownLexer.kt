package org.twonote.plugins.markdown

/**
 * Style tag for inline text segments produced by [tokenizeInline].
 *
 * Covers the entire range of markdown syntactic roles for inline content:
 * - [NORMAL] — plain text, inherits block-level base style
 * - [MUTED] — syntax delimiters (`**`, `` ` ``), rendered dimmed
 * - [BOLD]  — content between `**` delimiters
 * - [CODE]  — content between `` ` `` delimiters
 */
enum class InlineTag {
    NORMAL,
    MUTED,
    BOLD,
    CODE,
}

/**
 * Tokenizes [text] into contiguous, non-overlapping styled segments.
 *
 * Every character from [text] appears in exactly one segment.
 * Concatenating all segment strings in order reconstructs [text] exactly.
 * No characters are added or removed — this is a partitioning, not a transformation.
 *
 * ## Detection order
 *
 * 1. `` `code` `` — single backtick pairs, scanned before bold
 * 2. `**bold**` — double-star pairs, with recursive inline parsing for nesting
 * 3. Everything else → [InlineTag.NORMAL]
 *
 * ## Edge cases
 *
 * - Unmatched delimiters (stray `**` or `` ` ``) → rendered as [InlineTag.NORMAL]
 * - Double backtick pairs (` `` `) → rendered as [InlineTag.NORMAL] (literal)
 * - Empty string → empty list
 *
 * ## Examples
 *
 * ```
 * tokenizeInline("**bold**")
 * // → [(MUTED, "**"), (BOLD, "bold"), (MUTED, "**")]
 *
 * tokenizeInline("text `code` here")
 * // → [(NORMAL, "text "), (MUTED, "`"), (CODE, "code"), (MUTED, "`"), (NORMAL, " here")]
 * ```
 */
fun tokenizeInline(text: String): List<Pair<InlineTag, String>> {
    if (text.isEmpty()) return emptyList()

    val result = mutableListOf<Pair<InlineTag, String>>()
    var i = 0
    var normalStart = 0

    fun flushNormal() {
        if (i > normalStart) {
            result.add(InlineTag.NORMAL to text.substring(normalStart, i))
        }
    }

    while (i < text.length) {
        when {
            // `` `code` `` — single backtick pair (scanned before **bold**)
            text[i] == '`' -> {
                // Double backtick (``) → literal, treated as normal text
                if (i + 1 < text.length && text[i + 1] == '`') {
                    i += 2
                } else {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        flushNormal()
                        result.add(InlineTag.MUTED to text.substring(i, i + 1))
                        result.add(InlineTag.CODE to text.substring(i + 1, end))
                        result.add(InlineTag.MUTED to text.substring(end, end + 1))
                        i = end + 1
                        normalStart = i
                    } else {
                        // Unmatched backtick → literal
                        i++
                    }
                }
            }

            // `**bold**` — double-star pair
            text[i] == '*' && i + 1 < text.length && text[i + 1] == '*' -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    flushNormal()
                    result.add(InlineTag.MUTED to "**")
                    // Recursively tokenize bold content for nested inline formatting
                    for ((tag, segment) in tokenizeInline(text.substring(i + 2, end))) {
                        // NORMAL inside bold → BOLD; other tags preserve their role
                        result.add(
                            (if (tag == InlineTag.NORMAL) InlineTag.BOLD else tag) to segment,
                        )
                    }
                    result.add(InlineTag.MUTED to "**")
                    i = end + 2
                    normalStart = i
                } else {
                    // Unmatched ** → literal
                    i++
                }
            }

            else -> i++
        }
    }

    flushNormal()
    return result
}

/**
 * Detects the [BlockType] of the first markdown token on [line].
 *
 * Checks prefixes in order of specificity to avoid false matches:
 * `###` before `##` before `#`. Lines missing required space after the
 * prefix (e.g. `#not`) fall through to [BlockType.PARAGRAPH].
 *
 * Table row detection (`|` at start) is checked last since `|` is not
 * a conflict risk with other prefixes.
 *
 * This is a pure function.
 */
fun detectBlockType(line: String): BlockType = when {
    line.startsWith("### ") -> BlockType.HEADING3
    line.startsWith("## ") -> BlockType.HEADING2
    line.startsWith("# ") -> BlockType.HEADING1
    line.startsWith("- ") -> BlockType.BULLET_LIST
    line.startsWith("> ") -> BlockType.BLOCKQUOTE
    line.startsWith("|") -> BlockType.TABLE_ROW
    else -> BlockType.PARAGRAPH
}

/**
 * Returns the raw markdown prefix string for [type].
 *
 * Inverse of [detectBlockType] — for any valid block type,
 * `detectBlockType(prefixFor(type) + content) == type`.
 *
 * For [BlockType.TABLE_ROW] the prefix is just the leading pipe (`|`).
 * Remaining pipe characters in the cell content are cell separators
 * handled at the style level.
 */
fun prefixFor(type: BlockType): String = when (type) {
    BlockType.HEADING1 -> "# "
    BlockType.HEADING2 -> "## "
    BlockType.HEADING3 -> "### "
    BlockType.BULLET_LIST -> "- "
    BlockType.BLOCKQUOTE -> "> "
    BlockType.TABLE_ROW -> "|"
    BlockType.PARAGRAPH -> ""
}

/**
 * Returns `true` if [line] is a markdown table separator row
 * (e.g. `|---|---|` or `|:---|:---:|---:|`).
 *
 * A separator row must start with `|` and contain at least one `-`
 * character. All non-whitespace characters must be `-`, `:`, or `|`.
 *
 * This is a pure function.
 */
fun isTableSeparatorRow(line: String): Boolean {
    if (!line.startsWith("|")) return false
    val stripped = line.filter { !it.isWhitespace() }
    return stripped.contains('-') && stripped.all { it == '-' || it == ':' || it == '|' }
}
