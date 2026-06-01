package org.twonote.twonote.intents

import io.ktor.http.URLBuilder

/**
 * Appends a query parameter to a URL.
 *
 * Uses [URLBuilder] so the value is properly URL-encoded.
 */
internal fun appendQueryParam(url: String, key: String, value: String): String {
    return URLBuilder(url).apply {
        parameters.append(key, value)
    }.build().toString()
}
