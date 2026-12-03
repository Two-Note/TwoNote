package org.twonote.api.i18n

actual fun getPlatformLocaleTag(): String =
    try {
        java.util.Locale.getDefault().toLanguageTag()
    } catch (_: Throwable) {
        "en"
    }
