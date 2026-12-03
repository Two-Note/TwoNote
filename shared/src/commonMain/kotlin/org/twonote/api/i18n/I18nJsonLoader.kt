package org.twonote.api.i18n

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Result of loading translation files, containing both the translation maps
 * and metadata such as human-readable locale names.
 */
data class TranslationBundle(
    val translations: Map<String, Map<String, String>>,
    val localeNames: Map<String, String> = emptyMap(),
)

object I18nJsonLoader {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Normalizes a locale tag to lowercase with hyphens as separators (e.g. "en_US" -> "en-us").
     */
    fun normalizeLocaleTag(tag: String): String =
        tag.trim().replace('_', '-').lowercase()

    /**
     * Extracts the normalized locale tag from a file path.
     * Supports both Unix and Windows path separators.
     */
    fun extractTagFromPath(path: String): String {
        val fileName = path.substringAfterLast('/').substringAfterLast('\\')
        val rawTag = fileName.substringBeforeLast('.')
        return normalizeLocaleTag(rawTag)
    }

    /**
     * Loads translation JSON files and returns a [TranslationBundle].
     *
     * Keys starting with `__` are treated as metadata:
     * - `__locale__` specifies the human-readable name of the language (e.g. "Deutsch", "English").
     */
    suspend fun loadBundle(
        paths: List<String>,
        reader: suspend (String) -> ByteArray,
    ): TranslationBundle {
        val translations = mutableMapOf<String, Map<String, String>>()
        val localeNames = mutableMapOf<String, String>()

        var lastError: Throwable? = null

        for (path in paths) {
            val tag = extractTagFromPath(path)
            val content = try {
                reader(path).decodeToString()
            } catch (e: Throwable) {
                lastError = e
                continue
            }
            val obj = json.decodeFromString<JsonObject>(content)

            obj["__locale__"]?.let { element ->
                val name = (element as? JsonPrimitive)?.content ?: element.toString()
                localeNames[tag] = name
            }

            val stringMap = obj.entries
                .filter { !it.key.startsWith("__") }
                .associate { (key, value) ->
                    val stringValue = (value as? JsonPrimitive)?.content ?: value.toString()
                    key to stringValue
                }

            translations[tag] = stringMap
        }

        if (translations.isEmpty() && lastError != null) {
            throw lastError
        }

        return TranslationBundle(translations, localeNames)
    }

    /**
     * Loads translation JSON files and parses them into a locale-keyed map.
     *
     * Each [path] must be a resource path whose filename (without extension) is a BCP-47
     * language tag (e.g. `"files/i18n/en.json"`, `"files/i18n/de.json"`).
     *
     * Keys starting with `__` (e.g. `__locale__`) are treated as metadata and excluded
     * from the returned translation maps.
     */
    suspend fun load(
        paths: List<String>,
        reader: suspend (String) -> ByteArray,
    ): Map<String, Map<String, String>> = loadBundle(paths, reader).translations

    /**
     * Resolves the best-matching translation map for [localeTag] from [translations],
     * applying the fallback chain: exact match → language-only → English → first available.
     *
     * Lower-priority maps are merged first so that higher-priority entries win.
     */
    fun resolveForLocale(
        translations: Map<String, Map<String, String>>,
        localeTag: String,
    ): Map<String, String> {
        if (translations.isEmpty()) return emptyMap()

        val normalizedRequested = normalizeLocaleTag(localeTag)
        val languageBase = normalizedRequested.substringBefore('-')

        // Normalize map keys for lookup
        val normalizedMap = mutableMapOf<String, Map<String, String>>()
        for ((k, v) in translations) {
            normalizedMap[normalizeLocaleTag(k)] = v
        }

        val candidates = buildList {
            // Lowest priority: English or the first available translation in bundle
            normalizedMap["en"]?.let { add(it) } ?: translations.values.firstOrNull()?.let { add(it) }

            // Medium priority: Base language (e.g. "de" for "de-at") if different from English
            if (languageBase != "en" && languageBase != normalizedRequested) {
                normalizedMap[languageBase]?.let { add(it) }
            }

            // Highest priority: Exact match (e.g. "de-at")
            normalizedMap[normalizedRequested]?.let { add(it) }
        }

        val resolved = mutableMapOf<String, String>()
        for (map in candidates) {
            resolved.putAll(map)
        }
        return resolved
    }
}
