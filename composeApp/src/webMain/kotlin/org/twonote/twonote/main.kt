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

        if (hash.isNotBlank()) {
            return when {
                search.isNotBlank() -> "$hash$search"
                else -> hash
            }
        }

        // Query-based intent (used by OIDC callback — no hash, avoids fragment in redirect_uri)
        if (search.isNotBlank()) {
            val params = search.split('&')
            val intentParam = params.firstOrNull { it.startsWith("intent=") }
            if (intentParam != null) {
                val path = intentParam.removePrefix("intent=")
                val rest = params.filterNot { it.startsWith("intent=") || it.isBlank() }
                return if (rest.isNotEmpty()) "$path?${rest.joinToString("&")}" else path
            }
        }

        return null
    }

    val intentUri = buildIntentUri()
    if (intentUri != null) {
        AppIntentBridge.onIncomingIntent(intentUri)
    }

    ComposeViewport {
        App()
    }
}