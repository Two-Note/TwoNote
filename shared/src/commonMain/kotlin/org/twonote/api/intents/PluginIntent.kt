package org.twonote.api.intents

/**
 * Normalized incoming app intent / deep-link payload that can be forwarded to plugins.
 */
data class PluginIntent(
    val rawUri: String,
    val scheme: String?,
    val host: String?,
    val targetPlugin: String?,
    val relativePath: String,
    val queryParameters: Map<String, String>,
    val fragment: String?,
)

/**
 * Parses a raw URI into a [PluginIntent] that can be routed through the kernel.
 */
fun parsePluginIntent(rawUri: String): PluginIntent {
    val schemeSeparatorIndex = rawUri.indexOf(':')
    val scheme = rawUri.takeIf { schemeSeparatorIndex > 0 }?.substring(0, schemeSeparatorIndex)

    val schemeSpecific = if (schemeSeparatorIndex >= 0) rawUri.substring(schemeSeparatorIndex + 1) else rawUri

    // Extract fragment if present (format: #token=xyz)
    val fragmentIndex = schemeSpecific.indexOf('#')
    val beforeFragment = if (fragmentIndex >= 0) schemeSpecific.substring(0, fragmentIndex) else schemeSpecific
    val fragment = if (fragmentIndex >= 0) percentDecode(schemeSpecific.substring(fragmentIndex + 1)) else null

    // Split path from query parameters (handles both ? and & formats)
    val (beforeQuery, rawQuery) = splitPathAndQuery(beforeFragment)

    // Path-only / Fragment-based: "/org.twonote.sync/callback"
    // Also supports ampersand shorthand for fragments: "/path&key=value"
    val authorityAndPath = beforeQuery.removePrefix("//")
    val hasAuthority = beforeQuery.startsWith("//")
    val authority = if (hasAuthority) authorityAndPath.substringBefore('/', "") else ""
    val rawPath = when {
        hasAuthority && authorityAndPath.contains('/') -> authorityAndPath.substringAfter('/', "")
        hasAuthority -> ""
        else -> beforeQuery.trimStart('/')
    }

    val decodedHost = authority.takeIf { it.isNotBlank() }?.let(::percentDecode)
    val pathSegments = rawPath
        .split('/')
        .filter { it.isNotBlank() }
        .map(::percentDecode)

    // Extract target plugin from either the host (custom schemes) or first path segment.
    // For both formats, the first path segment is the namespace: "org.twonote.sync"
    val usesHostAsRoute = !scheme.isNullOrBlank() && scheme !in setOf("http", "https") && decodedHost != null
    val targetPlugin = (if (usesHostAsRoute) decodedHost else pathSegments.firstOrNull())?.lowercase()
    val relativeSegments = if (usesHostAsRoute) pathSegments else pathSegments.drop(1)
    val relativePath = if (relativeSegments.isEmpty()) "/" else "/${relativeSegments.joinToString("/")}"

    return PluginIntent(
        rawUri = rawUri,
        scheme = scheme,
        host = decodedHost,
        targetPlugin = targetPlugin,
        relativePath = relativePath,
        queryParameters = parseQueryParameters(rawQuery),
        fragment = fragment,
    )
}

private fun splitPathAndQuery(input: String): Pair<String, String> {
    val queryIndex = input.indexOf('?')
    if (queryIndex >= 0) {
        return input.substring(0, queryIndex) to input.substring(queryIndex + 1)
    }

    // Fragment-friendly mode: accept "/path&key=value" as query shorthand.
    // This allows browser hash fragments (#/path&state=xyz) to be parsed correctly.
    val ampIndex = input.indexOf('&')
    if (ampIndex > 0 && input.substring(ampIndex + 1).contains('=')) {
        return input.substring(0, ampIndex) to input.substring(ampIndex + 1)
    }

    return input to ""
}

private fun parseQueryParameters(rawQuery: String): Map<String, String> {
    if (rawQuery.isBlank()) return emptyMap()

    return rawQuery.split('&')
        .filter { it.isNotBlank() }
        .associate { entry ->
            val parts = entry.split('=', limit = 2)
            val key = percentDecode(parts[0])
            val value = parts.getOrElse(1) { "" }
            key to percentDecode(value)
        }
}

private fun percentDecode(value: String): String {
    if (value.isEmpty()) return value

    val out = StringBuilder(value.length)
    var index = 0

    while (index < value.length) {
        when (val ch = value[index]) {
            '%' -> {
                if (index + 2 < value.length) {
                    val decoded = value.substring(index + 1, index + 3).toIntOrNull(16)
                    if (decoded != null) {
                        out.append(decoded.toChar())
                        index += 3
                        continue
                    }
                }

                out.append(ch)
                index++
            }

            '+' -> {
                out.append(' ')
                index++
            }

            else -> {
                out.append(ch)
                index++
            }
        }
    }

    return out.toString()
}
