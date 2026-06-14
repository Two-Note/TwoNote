package org.twonote.plugins.sync

/**
 * How many milliseconds before [TokenResponse.expiresAt] we proactively refresh the
 * access token.  Increase this value (e.g. to the full token lifetime) to force an
 * immediate refresh on the next API call — useful for testing the refresh flow without
 * waiting for natural expiry.
 */
internal const val TOKEN_REFRESH_BUFFER_MS = 60_000L
