package org.twonote.plugins.sync

import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.getSettingOrDefault

/**
 * Setting key for the sync server base URL.
 */
internal const val SYNC_SERVER_URL_KEY = "sync_server_url"

/**
 * Setting key for the OIDC issuer URL (optional).
 * When set, the client fetches OIDC discovery directly from the issuer instead of
 * relying on the sync server's `/api/auth/config` endpoint.
 */
internal const val OIDC_ISSUER_URL_KEY = "oidc_issuer_url"

/**
 * Setting key for the OIDC client ID (required when [OIDC_ISSUER_URL_KEY] is set).
 */
internal const val OIDC_CLIENT_ID_KEY = "oidc_client_id"

/**
 * Setting key for the OIDC scopes as a comma-separated string.
 */
internal const val OIDC_SCOPES_KEY = "oidc_scopes"

/**
 * Default base URL of the TwoNote sync server.
 */
internal val DEFAULT_SYNC_SERVER_URL: String
    get() = defaultSyncServerUrl

/**
 * Default OIDC scopes used when no explicit scopes are configured.
 */
internal const val DEFAULT_OIDC_SCOPES = "openid,profile"

/**
 * Reads the sync server base URL from settings, falling back to [DEFAULT_SYNC_SERVER_URL].
 */
internal suspend fun TwoNoteKernel.getServerUrl(): String {
    val raw = getSettingOrDefault(SYNC_SERVER_URL_KEY, DEFAULT_SYNC_SERVER_URL) as String
    return normalizeServerUrl(raw)
}

/**
 * Normalizes a user-supplied server URL by trimming whitespace, stripping trailing
 * slashes, and prepending `http://` when no scheme is specified.
 */
internal fun normalizeServerUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return DEFAULT_SYNC_SERVER_URL
    return if ("://" in trimmed) trimmed else "http://$trimmed"
}

/**
 * Reads the OIDC issuer URL from settings.
 * Returns null if not set, meaning the client should use the sync server's config.
 */
internal suspend fun TwoNoteKernel.getOidcIssuerUrl(): String? {
    val value = getSettingOrDefault(OIDC_ISSUER_URL_KEY, null)
    val str = value as? String
    return if (str.isNullOrBlank()) null else str
}

/**
 * Reads the OIDC client ID from settings, or returns null if not set.
 */
internal suspend fun TwoNoteKernel.getOidcClientId(): String? {
    val value = getSettingOrDefault(OIDC_CLIENT_ID_KEY, null)
    val str = value as? String
    return if (str.isNullOrBlank()) null else str
}

/**
 * Reads the OIDC scopes from settings, falling back to [DEFAULT_OIDC_SCOPES].
 */
internal suspend fun TwoNoteKernel.getOidcScopes(): List<String> {
    val value = getSettingOrDefault(OIDC_SCOPES_KEY, DEFAULT_OIDC_SCOPES) as String
    return value.split(",").map { it.trim() }.filter { it.isNotBlank() }
}
