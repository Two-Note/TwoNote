package org.twonote.api.intents

/**
 * Single kernel capability for browser intent handling.
 *
 * Plugins call this once with the target website and a plugin-relative callback path.
 * The kernel/platform layer builds a platform-specific absolute redirect URI,
 * injects it into the outbound URL as `redirect_uri`, opens the browser, and waits
 * for the callback that matches the caller namespace.
 */
object BrowserIntentCapability {
    const val NAMESPACE = "org.twonote.system"
    const val OPEN_WITH_REDIRECT_ACTION = "open_browser_with_redirect"
    const val OPEN_WITH_REDIRECT = "$NAMESPACE.$OPEN_WITH_REDIRECT_ACTION"
}

/**
 * Request payload for [BrowserIntentCapability.OPEN_WITH_REDIRECT].
 *
 * @property openUrl Target website URL to open (without `redirect_uri` parameter).
 * @property intentPath The path segment appended to the platform redirect URI after the
 *   plugin namespace (default: `"callback"`).
 * @property redirectParamName The query parameter name used to pass the redirect URI
 *   to the authorization server (default: `"redirect_uri"`).
 */
data class OpenBrowserWithRedirectRequest(
    val openUrl: String,
    val intentPath: String = "callback",
    val redirectParamName: String = "redirect_uri",
)


