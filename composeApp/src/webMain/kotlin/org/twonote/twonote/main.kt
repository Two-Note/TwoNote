package org.twonote.twonote

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.window
import org.twonote.shared.intents.AppIntentBridge

@OptIn(ExperimentalComposeUiApi::class)
fun main() {

    fun buildIntentUri(): String? {
        val hash = window.location.hash.removePrefix("#")
        val search = window.location.search.removePrefix("?")

        // Hash-based intent (used by some OIDC providers that use #fragment)
        if (hash.isNotBlank()) {
            return when {
                search.isNotBlank() -> "$hash$search"
                else -> hash
            }
        }

        // Path-based intent (e.g., /org.twonote.sync/callback?code=...&state=...)
        val pathname = window.location.pathname
        if (pathname != "/" && pathname.isNotBlank()) {
            return if (search.isNotBlank()) "${window.location.origin}$pathname?$search" else "${window.location.origin}$pathname"
        }

        return null
    }

    val intentUri = buildIntentUri()
    if (intentUri != null) {
        AppIntentBridge.onIncomingIntent(intentUri)
        // Clean up the URL so it doesn't stay polluted with callback parameters
        // Using replaceState so we don't reload the page and interrupt the Auth workflow
        window.history.replaceState(null, "", window.location.origin)
    }

    ComposeViewport {
        App()
    }
}