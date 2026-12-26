package org.twonote.plugins.sync.parser

import com.benasher44.uuid.uuid4

/**
 * Result of parsing an InkML base64 payload.
 *
 * @property penData       Extracted strokes and groups.
 * @property needsIdRewrite `true` if any element had no `id` and was assigned one.
 */
data class InkMlParseResult(
    val penData: PenData,
    val needsIdRewrite: Boolean,
)

/**
 * Minimal InkML parser that handles the subset used by TwoNote.
 *
 * Parses:
 * - `<trace id="..." ...>...</trace>` — pen strokes
 * - `<traceGroup id="..." transform="...">` containing `<traceView traceDataRef="..."/>` refs
 *
 * Elements missing an `id` attribute are assigned a UUID4. This sets [InkMlParseResult.needsIdRewrite].
 *
 * Uses pure string/regex processing — no platform XML library needed.
 */
object InkMlParser {

    fun parse(base64: String): InkMlParseResult {
        val inkml = decodeBase64(base64)
        return parseInkMl(inkml)
    }

    internal fun parseInkMl(inkml: String): InkMlParseResult {
        var needsRewrite = false
        val strokes      = mutableMapOf<String, String>()
        val groups       = mutableMapOf<String, PenGroup>()

        // ── Parse <trace> elements ────────────────────────────────────────
        val tracePattern = Regex(
            """<trace\b([^>]*)>([\s\S]*?)</trace>""",
            setOf(RegexOption.MULTILINE)
        )
        for (match in tracePattern.findAll(inkml)) {
            val attrs    = match.groupValues[1]
            val content  = match.groupValues[2]
            var id       = extractAttr(attrs, "id")
            if (id == null) {
                id = uuid4().toString()
                needsRewrite = true
            }
            // Reconstruct the trace string with the (possibly new) id injected
            val tag = if (extractAttr(match.groupValues[1], "id") != null) {
                match.value
            } else {
                "<trace id=\"$id\"${attrs}>${content}</trace>"
            }
            strokes[id] = tag
        }

        // ── Parse <traceGroup> elements ───────────────────────────────────
        // Match from <traceGroup to the closing </traceGroup>
        val groupPattern = Regex(
            """<traceGroup\b([^>]*?)>([\s\S]*?)</traceGroup>""",
            setOf(RegexOption.MULTILINE)
        )
        for (match in groupPattern.findAll(inkml)) {
            val attrs     = match.groupValues[1]
            val inner     = match.groupValues[2]
            var id        = extractAttr(attrs, "id")
            if (id == null) {
                id = uuid4().toString()
                needsRewrite = true
            }
            val transform = extractAttr(attrs, "transform") ?: ""
            val anchorId = extractAttr(attrs, "anchorId") ?: ""
            val fallbackY = extractAttr(attrs, "fallbackY")?.toFloatOrNull() ?: 0f

            // Collect referenced trace ids via <traceView traceDataRef="..."/>
            val traceIds = mutableListOf<String>()
            val viewPattern = Regex("""<traceView\b[^>]*?traceDataRef\s*=\s*["']([^"']*)["'][^>]*?>""")
            for (viewMatch in viewPattern.findAll(inner)) {
                traceIds += viewMatch.groupValues[1]
            }

            groups[id] = PenGroup(
                traceIds = traceIds,
                transform = transform,
                anchorId = anchorId,
                fallbackY = fallbackY,
            )
        }

        return InkMlParseResult(
            penData       = PenData(strokes = strokes, groups = groups),
            needsIdRewrite = needsRewrite,
        )
    }

    /** Extracts the value of [name] from a string of XML attribute tokens. */
    private fun extractAttr(attrs: String, name: String): String? {
        val pattern = Regex("""(?:^|\s)${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)')""")
        val match   = pattern.find(attrs) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2] }
    }
}

/** Decodes a base64 string to a UTF-8 string. Multiplatform via kotlin.io.encoding. */
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
internal fun decodeBase64(base64: String): String =
    kotlin.io.encoding.Base64.decode(base64).decodeToString()

/** Encodes a UTF-8 string to base64. Multiplatform via kotlin.io.encoding. */
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
internal fun encodeBase64(text: String): String =
    kotlin.io.encoding.Base64.encode(text.encodeToByteArray())
