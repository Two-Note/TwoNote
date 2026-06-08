package org.twonote.plugins.editor

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.twonote.plugins.editor.models.EditorDocument
import org.twonote.plugins.editor.models.FrontmatterData
import org.twonote.plugins.editor.models.FrontmatterLayer
import org.twonote.plugins.editor.models.FrontmatterMeta

/**
  * Parses and serializes JSON frontmatter for the editor's file format.
  *
  * Files follow the layout:
  * ```
  * ---
  * {"twonote:meta": {"main_layer": "..."}, "org.twonote.editor.markdown": {...}}
  * ---
  * <body content>
  * ```
  *
  * The JSON block uses plugin-ID keys with a special `twonote:meta` key for metadata.
  * All parsing uses [ignoreUnknownKeys = true] for forward compatibility.
  */
object FrontmatterParser {

    private const val DELIMITER = "---"
    private const val MAX_JSON_SIZE = 1024 * 1024 * 50  // 50MB max frontmatter to prevent OOM

    private val json = Json { ignoreUnknownKeys = true }
    private val closePattern = Regex("""\n$DELIMITER(?:\n|$)""")

    private fun defaultFrontmatter() = FrontmatterData(
        layers = mapOf("MAIN" to FrontmatterLayer(plugin = ""))
    )

    /**
     * Parses a complete file string into an [EditorDocument].
     *
     * - If no frontmatter delimiter is found, the entire content is treated as the body
     *   and a default [FrontmatterData] is returned.
     * - If the JSON in the frontmatter is malformed, a default [FrontmatterData] is returned
     *   while the body is still extracted correctly.
     */
    fun parse(content: String): EditorDocument {
        val (frontmatter, meta, body) = split(content)
        return EditorDocument(frontmatter = frontmatter, body = body, meta = meta)
    }

    /**
     * Serializes an [EditorDocument] back into the frontmatter file format using the v2 schema.
     */
    fun serialize(document: EditorDocument): String {
        val rootObj = buildJsonObject {
            // Add twonote:meta with main_layer if present
            put("twonote:meta", buildJsonObject {
                document.meta.main_layer?.let { put("main_layer", JsonPrimitive(it)) }
            })
            // Add each layer entry with its plugin-ID key
            document.frontmatter.layers.forEach { (key, layer) ->
                put(key, json.encodeToJsonElement(FrontmatterLayer.serializer(), layer))
            }
        }
        val jsonStr = json.encodeToString(JsonObject.serializer(), rootObj)
        return "$DELIMITER\n$jsonStr\n$DELIMITER\n${document.body}"
    }

    /**
     * Parses only the frontmatter portion of a file string, ignoring the body.
     *
     * Returns a default [FrontmatterData] if no frontmatter is present or if the
     * JSON is malformed.
     */
    fun parseFrontmatterOnly(content: String): FrontmatterData {
        return split(content).first
    }

    /**
     * Parses only the meta portion of the frontmatter.
     *
     * Returns a default [FrontmatterMeta] if no frontmatter is present or if parsing fails.
     */
    fun parseMetaOnly(content: String): FrontmatterMeta {
        return split(content).second
    }

    private fun split(content: String): Triple<FrontmatterData, FrontmatterMeta, String> {
        if (!content.startsWith("$DELIMITER\n")) {
            return Triple(defaultFrontmatter(), FrontmatterMeta(), content)
        }

        val afterOpening = content.removePrefix("$DELIMITER\n")

        val matchResult = closePattern.find(afterOpening)
            ?: return Triple(defaultFrontmatter(), FrontmatterMeta(), content)

        val closingIndex = matchResult.range.first
        val jsonStr = afterOpening.substring(0, closingIndex)
        val body = afterOpening.substring(matchResult.range.last + 1)

        // Prevent OOM attacks: reject frontmatter larger than MAX_JSON_SIZE
        if (jsonStr.length > MAX_JSON_SIZE) {
            return Triple(defaultFrontmatter(), FrontmatterMeta(), body)
        }

        return try {
            parse(jsonStr, body)
        } catch (_: Exception) {
            Triple(defaultFrontmatter(), FrontmatterMeta(), body)
        }
    }

    /**
     * Parses JSON format with plugin-ID keys and optional `twonote:meta` block.
     *
     * Parsed as [Map<String, JsonObject>] then `twonote:meta` is extracted as
     * [FrontmatterMeta] and all other entries are decoded as [FrontmatterLayer].
     *
     * @throws Exception if parsing fails (caught by caller for v1 fallback)
     */
    private fun parse(jsonStr: String, body: String): Triple<FrontmatterData, FrontmatterMeta, String> {
        val rootMap: Map<String, JsonObject> = json.decodeFromString(jsonStr)

        val meta = rootMap["twonote:meta"]?.let { metaJson ->
            json.decodeFromJsonElement(FrontmatterMeta.serializer(), metaJson)
        } ?: FrontmatterMeta()

        val layers = rootMap
            .filterKeys { it != "twonote:meta" }
            .mapValues { (_, value) ->
                json.decodeFromJsonElement(FrontmatterLayer.serializer(), value)
            }

        return Triple(FrontmatterData(layers = layers), meta, body)
    }
}
