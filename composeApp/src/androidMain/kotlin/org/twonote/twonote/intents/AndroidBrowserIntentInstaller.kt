package org.twonote.twonote.intents

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import org.twonote.api.CapabilityVisibility
import org.twonote.kernel.CoreTwoNoteKernel
import org.twonote.shared.intents.AppIntentBridge
import org.twonote.api.intents.BrowserIntentCapability
import org.twonote.api.intents.OpenBrowserWithRedirectRequest
import org.twonote.api.intents.parsePluginIntent
import java.lang.ref.WeakReference

// ---------------------------------------------------------------------------
// Android browser launcher – installed from MainActivity.onCreate()
// ---------------------------------------------------------------------------

private var _androidContextRef: WeakReference<Context>? = null

private val _androidBrowserIntentCallbacks = MutableSharedFlow<String>(extraBufferCapacity = 10)

fun installAndroidBrowserIntentLauncher(context: Context) {
    _androidContextRef = WeakReference(context)
}

fun onAndroidBrowserIntentRedirect(uri: String) {
    Log.d("BROWSER_INTENT", "onAndroidBrowserIntentRedirect: $uri")
    _androidBrowserIntentCallbacks.tryEmit(uri)
    AppIntentBridge.onIncomingIntent(uri)
}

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
        val redirectUri = "twonote://${expectedNamespace}/${request.intentPath}"
        val openUrl = appendQueryParam(request.openUrl, request.redirectParamName, redirectUri)

        val ctx = _androidContextRef?.get()
            ?: error("Android browser context not installed – call installAndroidBrowserIntentLauncher() from MainActivity.onCreate()")

        coroutineScope {
            val callbackDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                _androidBrowserIntentCallbacks.first { rawUri ->
                    parsePluginIntent(rawUri).targetPlugin == expectedNamespace
                }
            }
            // Launch in Chrome Custom Tab (embedded browser within app context)
            launchCustomTab(ctx, openUrl)
            Log.d("BROWSER_INTENT", "Waiting for callback...")
            val callbackUri = callbackDeferred.await()
            Log.d("BROWSER_INTENT", "Callback received: $callbackUri")
            callbackUri
        }
    }
}

/**
 * Launches a URL in Chrome Custom Tab (embedded browser experience within the app).
 * Falls back to system browser if Custom Tabs are unavailable.
 */
private fun launchCustomTab(context: Context, url: String) {
    try {
        val customTabsIntent = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
        customTabsIntent.launchUrl(context, url.toUri())
    } catch (e: Exception) {
        Log.w("BROWSER_INTENT", "Custom Tabs failed, falling back to system browser", e)
        // Fallback to system browser
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

