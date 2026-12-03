package org.twonote.api.i18n

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class I18nJsonLoaderTest {

    @Test
    fun `extractTagFromPath extracts and normalizes tags with Unix and Windows separators`() {
        assertEquals("en", I18nJsonLoader.extractTagFromPath("files/i18n/en.json"))
        assertEquals("de", I18nJsonLoader.extractTagFromPath("files\\i18n\\de.json"))
        assertEquals("en-us", I18nJsonLoader.extractTagFromPath("files/i18n/en_US.json"))
        assertEquals("de-at", I18nJsonLoader.extractTagFromPath("files/i18n/DE-AT.json"))
    }

    @Test
    fun `loadBundle unescapes JSON strings and captures locale metadata`() = runTest {
        val jsonEn = """
            {
                "__locale__": "English",
                "hello": "Hello \"World\"",
                "multiline": "Line 1\nLine 2",
                "tabbed": "Col 1\tCol 2"
            }
        """.trimIndent()

        val jsonDe = """
            {
                "__locale__": "Deutsch",
                "hello": "Hallo \"Welt\"",
                "multiline": "Zeile 1\nZeile 2"
            }
        """.trimIndent()

        val mockFiles = mapOf(
            "files/i18n/en.json" to jsonEn.encodeToByteArray(),
            "files/i18n/de.json" to jsonDe.encodeToByteArray(),
        )

        val bundle = I18nJsonLoader.loadBundle(mockFiles.keys.toList()) { path ->
            mockFiles[path] ?: throw IllegalArgumentException("Not found: $path")
        }

        // Check metadata
        assertEquals("English", bundle.localeNames["en"])
        assertEquals("Deutsch", bundle.localeNames["de"])

        // Check unescaping
        val enMap = bundle.translations["en"] ?: error("en missing")
        assertEquals("Hello \"World\"", enMap["hello"])
        assertEquals("Line 1\nLine 2", enMap["multiline"])
        assertEquals("Col 1\tCol 2", enMap["tabbed"])

        val deMap = bundle.translations["de"] ?: error("de missing")
        assertEquals("Hallo \"Welt\"", deMap["hello"])
        assertEquals("Zeile 1\nZeile 2", deMap["multiline"])
    }

    @Test
    fun `resolveForLocale applies fallback chain correctly`() {
        val translations = mapOf(
            "en" to mapOf("greeting" to "Hello", "fallback_only" to "English fallback"),
            "de" to mapOf("greeting" to "Hallo"),
            "de-at" to mapOf("greeting" to "Servus")
        )

        // Exact match for base language
        val resolvedDe = I18nJsonLoader.resolveForLocale(translations, "de")
        assertEquals("Hallo", resolvedDe["greeting"])
        assertEquals("English fallback", resolvedDe["fallback_only"])

        // Exact match with subtag and fallback to base
        val resolvedDeAt = I18nJsonLoader.resolveForLocale(translations, "de-AT")
        assertEquals("Servus", resolvedDeAt["greeting"])
        assertEquals("English fallback", resolvedDeAt["fallback_only"])

        // Subtag falling back to base language when specific subtag is missing
        val resolvedDeCh = I18nJsonLoader.resolveForLocale(translations, "de-CH")
        assertEquals("Hallo", resolvedDeCh["greeting"])
        assertEquals("English fallback", resolvedDeCh["fallback_only"])

        // Language not present falling back to English
        val resolvedFr = I18nJsonLoader.resolveForLocale(translations, "fr")
        assertEquals("Hello", resolvedFr["greeting"])
        assertEquals("English fallback", resolvedFr["fallback_only"])
    }

    @Test
    fun `formatTemplate and Translations parameter formatting`() {
        val translations = Translations(mapOf("welcome" to "Willkommen, {0}! Sie haben {1} Nachrichten."))
        assertEquals("Willkommen, Bob! Sie haben 5 Nachrichten.", translations["welcome", "Bob", 5])
        assertEquals("missingKey", translations["missingKey"])
    }

    @Test
    fun `I18nConfig generates paths from supportedLanguages`() {
        assertEquals(
            listOf("files/i18n/en.json", "files/i18n/de.json"),
            I18nConfig.pathsFor(listOf("en", "de"))
        )
    }

    @Test
    fun `loadBundle skips missing optional locale files`() = runTest {
        val mockFiles = mapOf(
            "files/i18n/en.json" to """{"hello": "Hello"}""".encodeToByteArray(),
        )

        val bundle = I18nJsonLoader.loadBundle(
            listOf("files/i18n/en.json", "files/i18n/fr.json")
        ) { path ->
            mockFiles[path] ?: throw IllegalArgumentException("Not found: $path")
        }

        assertEquals(mapOf("hello" to "Hello"), bundle.translations["en"])
        assertTrue("fr" !in bundle.translations)
    }

    @Test
    fun `loadBundle throws when all translation files fail to load`() = runTest {
        assertFailsWith<IllegalArgumentException> {
            I18nJsonLoader.loadBundle(listOf("files/i18n/en.json", "files/i18n/de.json")) { path ->
                throw IllegalArgumentException("Not found: $path")
            }
        }
    }

    @Test
    fun `resolveForLocale handles empty map and non-English fallback`() {
        assertEquals(emptyMap(), I18nJsonLoader.resolveForLocale(emptyMap(), "en"))

        val withoutEnglish = mapOf(
            "fr" to mapOf("greeting" to "Bonjour"),
            "de" to mapOf("greeting" to "Hallo"),
        )
        val resolved = I18nJsonLoader.resolveForLocale(withoutEnglish, "es")
        assertEquals("Bonjour", resolved["greeting"])
    }

    @Test
    fun `loadTranslations resolves and caches translations for requested locale`() = runTest {
        var readCount = 0
        val mockFiles = mapOf(
            "files/i18n/en.json" to """{"greeting": "Hello, {0}!"}""".encodeToByteArray(),
            "files/i18n/de.json" to """{"greeting": "Hallo, {0}!"}""".encodeToByteArray(),
        )

        val paths = listOf("files/i18n/en.json", "files/i18n/de.json")
        val enTranslations = loadTranslations("test_load_translations_cache", "en", paths) { path ->
            readCount++
            mockFiles[path] ?: throw IllegalArgumentException("Not found: $path")
        }
        val deTranslations = loadTranslations("test_load_translations_cache", "de", paths) { path ->
            readCount++
            mockFiles[path] ?: throw IllegalArgumentException("Not found: $path")
        }

        assertEquals("Hello, Ada!", enTranslations["greeting", "Ada"])
        assertEquals("Hallo, Ada!", deTranslations["greeting", "Ada"])
        assertEquals(2, readCount, "Bundle should be read once and served from cache on second call")
    }

    @Test
    fun `loadLocaleNames returns locale display names and reuses bundle cache`() = runTest {
        var readCount = 0
        val mockFiles = mapOf(
            "files/i18n/en.json" to """{"__locale__": "English", "hello": "Hello"}""".encodeToByteArray(),
            "files/i18n/de.json" to """{"__locale__": "Deutsch", "hello": "Hallo"}""".encodeToByteArray(),
        )

        val paths = listOf("files/i18n/en.json", "files/i18n/de.json")
        val first = loadLocaleNames("test_load_locale_names_cache", paths) { path ->
            readCount++
            mockFiles[path] ?: throw IllegalArgumentException("Not found: $path")
        }
        val second = loadLocaleNames("test_load_locale_names_cache", paths) { path ->
            readCount++
            mockFiles[path] ?: throw IllegalArgumentException("Not found: $path")
        }

        assertEquals(mapOf("en" to "English", "de" to "Deutsch"), first)
        assertEquals(first, second)
        assertEquals(2, readCount, "Bundle should be read once and served from cache on second call")
    }
}
