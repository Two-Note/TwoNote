package org.twonote.plugins.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Shared lenient JSON parser used by both settings and secrets.
 */
internal val settingsJson = Json { ignoreUnknownKeys = true }

/**
 * Converts a Kotlin primitive value into a [JsonElement] for serialization.
 * Supports String, Boolean, Int, Long, Double, Float, and null.
 */
internal fun Any?.toJsonElement(): JsonElement = when (this) {
    is String -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Int -> JsonPrimitive(this)
    is Long -> JsonPrimitive(this)
    is Double -> JsonPrimitive(this)
    is Float -> JsonPrimitive(this.toDouble())
    null -> JsonNull
    else -> JsonPrimitive(toString())
}

/**
 * Converts a [JsonElement] back into a Kotlin primitive value.
 * Returns null for JsonNull, the raw string for strings, and
 * attempts Int → Double → String for numeric primitives.
 */
internal fun JsonElement.toAny(): Any? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> {
        val raw = this.content
        if (this.isString) raw
        else when (raw) {
            "true" -> true
            "false" -> false
            else -> raw.toIntOrNull() ?: raw.toDoubleOrNull() ?: raw
        }
    }
    else -> this.toString()
}

/**
 * Serializes a namespace-key-value map into a JSON string for storage.
 */
internal fun encodeSettings(data: Map<String, Map<String, Any?>>): String =
    buildJsonObject {
        data.forEach { (ns, entries) ->
            put(ns, buildJsonObject {
                entries.forEach { (key, value) -> put(key, value.toJsonElement()) }
            })
        }
    }.toString()

/**
 * Deserializes a JSON string into a namespace-key-value map.
 * Returns an empty map if parsing fails.
 */
internal fun decodeSettings(content: String): Map<String, MutableMap<String, Any?>> {
    return try {
        val root = settingsJson.parseToJsonElement(content).jsonObject
        val result = mutableMapOf<String, MutableMap<String, Any?>>()
        for (entry in root.entries) {
            val nsObj = entry.value as JsonObject
            val entries = mutableMapOf<String, Any?>()
            for (pair in nsObj.entries) {
                entries[pair.key] = pair.value.toAny()
            }
            result[entry.key] = entries
        }
        result
    } catch (_: Exception) {
        mutableMapOf()
    }
}
