package org.twonote.api.i18n

private fun jsGetNavigatorLanguage(): String =
    js("(typeof navigator !== 'undefined' && navigator.language) ? navigator.language : 'en'")

actual fun getPlatformLocaleTag(): String =
    try {
        jsGetNavigatorLanguage()
    } catch (_: Throwable) {
        "en"
    }
