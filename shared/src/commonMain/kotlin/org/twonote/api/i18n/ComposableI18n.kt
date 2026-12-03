package org.twonote.api.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.twonote.api.LocalAppKernel

/**
 * A composable string that resolves itself at render time.
 *
 * Use this when passing translatable text across plugin boundaries in a payload map.
 * The receiving plugin calls [resolve] inside its composable to get the final string,
 * which means each plugin remains responsible for its own translations.
 *
 * ### Example — sender (InfoPlugin):
 * ```kotlin
 * "title" to localizedString("info", I18nKeys.systemStatus) { Res.readBytes(it) }
 * ```
 *
 * ### Example — receiver (UIPlugin):
 * ```kotlin
 * val title: String? = when (val raw = payload["title"]) {
 *     is LocalizedString -> raw.resolve()
 *     is String -> raw
 *     else -> null
 * }
 * ```
 */
fun interface LocalizedString {
    @Composable
    fun resolve(): String
}

/**
 * Creates a [LocalizedString] that resolves [key] from the translation bundle
 * identified by [cacheKey] and [paths].
 */
fun localizedString(
    cacheKey: String,
    key: String,
    paths: List<String> = I18nConfig.defaultPaths,
    reader: suspend (String) -> ByteArray,
): LocalizedString = LocalizedString {
    val translations = rememberTranslations(cacheKey, paths, reader)
    translations[key]
}

/**
 * Returns the currently active BCP-47 language tag from the kernel, recomposing whenever
 * the locale changes (e.g. when the settings plugin calls `org.twonote.system.set_locale`).
 *
 * This is the canonical way for any composable to read the current language.
 * The locale is stored in the kernel's [org.twonote.api.TwoNoteKernel.localeFlow],
 * so no `CompositionLocal` provider is needed in the app root.
 */
@Composable
fun rememberLocale(): String {
    val kernel = LocalAppKernel.current
    val locale by kernel.localeFlow.collectAsState()
    return locale
}

/**
 * In-memory bundle cache keyed by unique cache key to avoid re-reading and re-parsing
 * translation JSON files on every composable recomposition or remount.
 *
 * Stored as an immutable map reference replaced under [cacheMutex] so concurrent reads
 * are lock-free and safe across all KMP targets.
 */
@kotlin.concurrent.Volatile
private var bundleCache: Map<String, TranslationBundle> = emptyMap()
private val cacheMutex = Mutex()

private suspend fun getOrLoadBundle(
    cacheKey: String,
    paths: List<String>,
    reader: suspend (String) -> ByteArray,
): TranslationBundle = bundleCache[cacheKey] ?: cacheMutex.withLock {
    bundleCache[cacheKey] ?: run {
        val loaded = I18nJsonLoader.loadBundle(paths, reader)
        bundleCache = bundleCache + (cacheKey to loaded)
        loaded
    }
}

/**
 * Loads translation JSON files outside of a composable and returns a resolved [Translations]
 * instance for [locale].
 */
suspend fun loadTranslations(
    cacheKey: String,
    locale: String,
    paths: List<String> = I18nConfig.defaultPaths,
    reader: suspend (String) -> ByteArray,
): Translations {
    val bundle = getOrLoadBundle(cacheKey, paths, reader)
    return Translations(I18nJsonLoader.resolveForLocale(bundle.translations, locale))
}

/**
 * Loads translation JSON files and returns a resolved [Translations] instance for the
 * currently active locale, as reported by [rememberLocale].
 *
 * @param cacheKey Unique identifier for this translation bundle (e.g. plugin namespace or module name).
 * @param paths Resource paths to the JSON translation files (defaults to [I18nConfig.defaultPaths]).
 * @param reader Suspend function that reads raw bytes for a given path.
 */
@Composable
fun rememberTranslations(
    cacheKey: String,
    paths: List<String> = I18nConfig.defaultPaths,
    reader: suspend (String) -> ByteArray,
): Translations {
    val locale = rememberLocale()

    val initialCached = bundleCache[cacheKey]?.let {
        I18nJsonLoader.resolveForLocale(it.translations, locale)
    } ?: emptyMap()

    val translationsMap by produceState(
        initialValue = initialCached,
        key1 = locale,
        key2 = cacheKey,
    ) {
        val bundle = getOrLoadBundle(cacheKey, paths, reader)
        value = I18nJsonLoader.resolveForLocale(bundle.translations, locale)
    }
    return Translations(translationsMap)
}

/**
 * Loads translation JSON files outside of a composable and returns a map of normalized
 * language tags to their human-readable `__locale__` names.
 */
suspend fun loadLocaleNames(
    cacheKey: String,
    paths: List<String> = I18nConfig.defaultPaths,
    reader: suspend (String) -> ByteArray,
): Map<String, String> = getOrLoadBundle(cacheKey, paths, reader).localeNames

/**
 * Returns a map of normalized language tags to their human-readable `__locale__` names
 * from the translation bundle identified by [cacheKey].
 */
@Composable
fun rememberLocaleNames(
    cacheKey: String,
    paths: List<String> = I18nConfig.defaultPaths,
    reader: suspend (String) -> ByteArray,
): Map<String, String> {
    val localeNames by produceState(
        initialValue = bundleCache[cacheKey]?.localeNames ?: emptyMap(),
        key1 = cacheKey,
    ) {
        value = loadLocaleNames(cacheKey, paths, reader)
    }
    return localeNames
}
