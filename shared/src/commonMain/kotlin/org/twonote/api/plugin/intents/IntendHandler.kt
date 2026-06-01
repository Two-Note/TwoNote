package org.twonote.shared.intents



/**
 * Platform bridge for browser redirect flow.
 */
interface IntendHandler {
    val redirectUri: String

    /** Open system browser with authorization URL. */
    suspend fun openBrowser(url: String)

    /**
     * Wait for callback and return the full callback URL.
     * Example: twonote://auth/callback?code=...&state=...
     */
    suspend fun awaitCallbackUrl(): String
}