package org.twonote.plugins.sync.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Plugin id of the pen plugin. */
private const val PEN_PLUGIN_ID = "org.twonote.pen:pen"

/** Lenient JSON instance — header may omit some fields in edge cases. */
private val json = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Parses a raw TwoNote file string into a [NoteContent].
 *
 * Format:
 * ```
 * ---
 * {<single-line compact JSON header>}
 * ---
 * <body>
 * ```
 */
object TwoNoteParser {

    fun parse(raw: String): NoteContent {
        // Split on the two "---\n" delimiters.
        // The file starts with "---\n", so we have: ["", headerJson, body...]
        val delimiter = "---\n"
        val firstDelim  = raw.indexOf(delimiter)
        val secondDelim = if (firstDelim >= 0) raw.indexOf(delimiter, firstDelim + delimiter.length) else -1

        // Empty or plain-text files (no delimiter format yet) — treat as body-only.
        if (firstDelim < 0 || secondDelim <= firstDelim) {
            return NoteContent(
                pluginData     = emptyMap(),
                penData        = PenData.EMPTY,
                body           = raw,
                needsIdRewrite = false,
            )
        }

        val headerJson = raw.substring(firstDelim + delimiter.length, secondDelim).trim()
        val body       = raw.substring(secondDelim + delimiter.length)

        val headerObject = json.parseToJsonElement(headerJson).jsonObject

        val pluginData   = mutableMapOf<String, JsonElement>()
        var penData      = PenData.EMPTY
        var needsRewrite = false

        for ((key, value) in headerObject) {
            if (key == PEN_PLUGIN_ID) {
                val dataContent = value.jsonObject["data"]
                    ?.jsonObject?.get("content")
                    ?.jsonPrimitive?.content
                
                var parsedInkMl = false
                if (dataContent != null) {
                    val result = try {
                        InkMlParser.parse(dataContent)
                    } catch (_: Exception) {
                        // dataContent is not base64 InkML (e.g. legacy JSON placeholder)
                        null
                    }
                    if (result != null) {
                        penData      = result.penData
                        needsRewrite = result.needsIdRewrite
                        parsedInkMl  = true
                    }
                }
                
                // If it wasn't parsed as InkML, preserve the raw JSON plugin data
                // so we don't delete the pen layer during CRDT sync.
                if (!parsedInkMl) {
                    pluginData[key] = value
                }
            } else {
                pluginData[key] = value
            }
        }

        val hasPen = headerObject.containsKey(PEN_PLUGIN_ID)

        return NoteContent(
            pluginData    = pluginData,
            penData       = penData,
            body          = body,
            needsIdRewrite = needsRewrite,
            hasPen        = hasPen,
        )
    }
}
