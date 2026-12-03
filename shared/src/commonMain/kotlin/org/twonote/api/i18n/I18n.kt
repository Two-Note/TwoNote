package org.twonote.api.i18n

import kotlin.jvm.JvmInline

/**
 * Central i18n configuration.
 *
 * Add new BCP-47 language codes to [supportedLanguages]; resource paths for plugins
 * and options for the language selector are derived from this list automatically.
 */
object I18nConfig {
    /** Supported BCP-47 language codes. */
    val supportedLanguages: List<String> = listOf("en", "de", "pfl")

    /** Default resource paths generated from [supportedLanguages]. */
    val defaultPaths: List<String> = pathsFor(supportedLanguages)

    /**
     * Generates translation file paths for [languages] inside [directory].
     */
    fun pathsFor(
        languages: List<String> = supportedLanguages,
        directory: String = "files/i18n",
    ): List<String> = languages.map { "$directory/$it.json" }
}

/**
 * Type-safe wrapper around a resolved locale translation map.
 *
 * Looking up a key returns the translated string, or the key itself if no translation
 * is available yet. Placeholders like `{0}`, `{1}` can be formatted via the vararg `get`
 * operator.
 *
 * ### Example
 * ```kotlin
 * object I18nKeys {
 *     const val greeting = "greeting"
 * }
 *
 * // In a composable:
 * val translations = rememberTranslations("my_plugin") { Res.readBytes(it) }
 * Text(translations[I18nKeys.greeting, "User"])
 * ```
 */
@JvmInline
value class Translations(private val entries: Map<String, String>) {
    operator fun get(key: String): String = entries[key] ?: key

    operator fun get(key: String, vararg args: Any?): String =
        formatTemplate(entries[key] ?: key, args)
}

/**
 * Replaces `{0}`, `{1}`, etc. with corresponding string representations from [args].
 */
fun formatTemplate(template: String, args: Array<out Any?>): String {
    if (args.isEmpty()) return template
    var result = template
    for (i in args.indices) {
        result = result.replace("{$i}", args[i]?.toString() ?: "")
    }
    return result
}
