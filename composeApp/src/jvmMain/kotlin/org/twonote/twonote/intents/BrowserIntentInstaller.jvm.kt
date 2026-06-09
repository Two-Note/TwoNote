package org.twonote.twonote.intents

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.twonote.api.CapabilityVisibility
import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.shared.JvmLoopbackIntentServer
import org.twonote.shared.browsePlatform
import org.twonote.api.intents.BrowserIntentCapability
import org.twonote.api.intents.OpenBrowserWithRedirectRequest
import org.twonote.api.intents.parsePluginIntent

actual suspend fun installBrowserIntentHandling(kernel: CoreTwoNoteKernel) {
    kernel.registerCapabilityInternal(
        name = BrowserIntentCapability.OPEN_WITH_REDIRECT,
        visibility = CapabilityVisibility.PUBLIC,
        inputType = OpenBrowserWithRedirectRequest::class,
        outputType = String::class,
    ) { payload ->
        val request = payload as? OpenBrowserWithRedirectRequest
            ?: error("Invalid payload for ${BrowserIntentCapability.OPEN_WITH_REDIRECT}")

        val expectedNamespace = callerNamespace.lowercase()
        val redirectUri = "${JvmLoopbackIntentServer.baseUrl}/${expectedNamespace}/${request.intentPath}"
        val openUrl = appendQueryParam(request.openUrl, request.redirectParamName, redirectUri)

        JvmLoopbackIntentServer.retain()
        try {
            coroutineScope {
                val callbackDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                    JvmLoopbackIntentServer.callbacks.first { rawUri ->
                        parsePluginIntent(rawUri).targetPlugin == expectedNamespace
                    }
                }
                browsePlatform(openUrl)
                val callbackUri = callbackDeferred.await()
                callbackUri
            }
        } finally {
            JvmLoopbackIntentServer.release()
        }
    }
}

