package org.twonote.twonote.intents

import kotlinx.browser.window
import kotlinx.coroutines.suspendCancellableCoroutine
import org.twonote.api.CapabilityVisibility
import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.api.intents.BrowserIntentCapability
import org.twonote.api.intents.OpenBrowserWithRedirectRequest

actual suspend fun installBrowserIntentHandling(kernel: CoreTwoNoteKernel) {
    kernel.registerCapabilityInternal(
        name = BrowserIntentCapability.OPEN_WITH_REDIRECT,
        visibility = CapabilityVisibility.PUBLIC,
        inputType = OpenBrowserWithRedirectRequest::class,
        outputType = String::class,
    ) { payload ->
        val request = payload as? OpenBrowserWithRedirectRequest
            ?: error("Invalid payload for ${BrowserIntentCapability.OPEN_WITH_REDIRECT}")

        val redirectUri = "${window.location.origin}?intent=/${callerNamespace}/callback"
        val openUrl = appendQueryParam(request.openUrl, "redirect_uri", redirectUri)

        window.location.href = openUrl
        suspendCancellableCoroutine<String> { }
    }
}


