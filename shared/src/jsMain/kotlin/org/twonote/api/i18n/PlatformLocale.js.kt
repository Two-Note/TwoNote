package org.twonote.api.i18n

actual fun getPlatformLocaleTag(): String =
    try {
        (js("typeof navigator !== 'undefined' && navigator.language ? navigator.language : 'en'") as? String) ?: "en"
    } catch (_: Throwable) {
        "en"
    }
