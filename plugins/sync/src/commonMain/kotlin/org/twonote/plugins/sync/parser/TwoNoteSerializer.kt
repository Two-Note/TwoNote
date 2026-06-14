package org.twonote.plugins.sync.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Plugin id of the pen plugin. */
private const val PEN_PLUGIN_ID = "org.twonote.pen:pen"

private val compactJson = Json { prettyPrint = false }

/**
 * Serialises a [NoteContent] back into a raw TwoNote file string.
 *
 * The header JSON is always a single compact line (no embedded newlines).
 */
object TwoNoteSerializer {

    fun serialize(content: NoteContent): String {
        val hasPluginData = content.pluginData.isNotEmpty()
        val hasPenData    = content.penData.strokes.isNotEmpty() || content.penData.groups.isNotEmpty()

        // Plain markdown — no header needed
        if (!hasPluginData && !hasPenData) return content.body

        val headerObject = buildJsonObject {
            // Re-emit all non-pen plugin data as-is
            for ((key, value) in content.pluginData) {
                put(key, value)
            }

            // Reconstruct the pen plugin entry
            if (hasPenData) {
                val base64InkMl = InkMlSerializer.serialize(content.penData)
                putJsonObject(PEN_PLUGIN_ID) {
                    put("plugin", PEN_PLUGIN_ID)
                    putJsonObject("data") {
                        put("content", base64InkMl)
                    }
                }
            }
        }

        val headerLine = compactJson.encodeToString(JsonElement.serializer(), headerObject)
        check('\n' !in headerLine) { "Header JSON must not contain newlines" }

        return "---\n$headerLine\n---\n${content.body}"
    }
}
