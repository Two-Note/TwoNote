package org.twonote.api.i18n

/**
 * Returns the platform's default BCP-47 language tag (e.g. "en-US", "de-DE").
 */
expect fun getPlatformLocaleTag(): String
