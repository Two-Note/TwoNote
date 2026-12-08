package org.twonote.plugins.sync.parser

import kotlinx.serialization.json.JsonElement

/**
 * Structured representation of a parsed TwoNote file.
 *
 * @property pluginData  All plugin header entries that are NOT the pen plugin,
 *                       keyed by plugin-id. Values are the raw [JsonElement] for
 *                       that plugin's header object.
 * @property penData     Parsed pen strokes and groups. Empty when no pen plugin
 *                       entry is present.
 * @property body        Raw body text (content of the main_layer plugin).
 * @property needsIdRewrite  `true` if [InkMlParser] assigned new UUIDs to any
 *                           `<trace>` or `<traceGroup>` element that lacked an
 *                           `id` attribute. The caller must write the file back
 *                           before computing a CRDT delta.
 */
data class NoteContent(
    val pluginData: Map<String, JsonElement>,
    val penData: PenData,
    val body: String,
    val needsIdRewrite: Boolean,
    val hasPen: Boolean = false,
)

/**
 * All pen strokes and grouping information extracted from the InkML payload.
 *
 * @property strokes  Map from `<trace>` `id` attribute to the raw `<trace>` XML
 *                    string (tag + attributes + content). Immutable once drawn.
 * @property groups   Map from `<traceGroup>` `id` attribute to its [PenGroup].
 */
data class PenData(
    val strokes: Map<String, String>,
    val groups: Map<String, PenGroup>,
) {
    companion object {
        val EMPTY = PenData(emptyMap(), emptyMap())
    }
}

/**
 * One `<traceGroup>` element.
 *
 * @property traceIds  Ordered list of `<trace>` ids that belong to this group.
 * @property transform SVG-style transform string, e.g. `"translate(10, 20)"`.
 *                     Empty string if the `transform` attribute was absent.
 */
data class PenGroup(
    val traceIds: List<String>,
    val transform: String,
    val anchorId: String = "",
    val fallbackY: Float = 0f,
)
