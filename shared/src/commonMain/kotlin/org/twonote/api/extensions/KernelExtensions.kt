package org.twonote.api.extensions

import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import org.twonote.api.CapabilityVisibility
import org.twonote.api.RequestContext
import org.twonote.api.TwoNoteKernel

import org.twonote.api.intents.PluginIntent
import org.twonote.api.intents.BrowserIntentCapability
import org.twonote.api.intents.OpenBrowserWithRedirectRequest

/**
 * Exposes a typed function as an RPC capability to the rest of the ecosystem.
 *
 * This type-safe inline extension handles the underlying reflection required by
 * the kernel, allowing you to define strongly-typed input and output parameters.
 *
 * ### Example
 * ```kotlin
 * kernel.registerCapability<MarkdownRequest, HtmlResponse>(...) { request ->
 *   // Access caller identity:
 *   println("Call from: ${this.callerNamespace} with ID: ${this.requestId}")
 *
 *   val html = render(request.markdown)
 *   HtmlResponse(html)
 * }
 * ```
 *
 * **Note on Namespacing:** The [name] provided here is automatically prefixed
 * with your plugin's namespace. For example, registering `"process"` in
 * `org.example.plugin` results in the global ID `org.example.plugin.process`.
 *
 * @param I The expected input data type.
 * @param O The expected return data type.
 * @param name The unique action identifier for this capability.
 * @param visibility The access control level dictating who can invoke this capability.
 * @param handler The suspendable block of logic executed when this capability is invoked.
 */
suspend inline fun <reified I : Any, reified O> TwoNoteKernel.registerCapability(
    name: String,
    visibility: CapabilityVisibility,
    noinline handler: suspend RequestContext.(I) -> O
) {
    val inputSerializer: KSerializer<*>? = runCatching { serializer<I>() }.getOrNull()
    val outputSerializer: KSerializer<*>? = runCatching { serializer<O>() }.getOrNull()
    registerCapabilityWithSerializers(
        name = name,
        visibility = visibility,
        inputType = I::class,
        outputType = O::class,
        inputSerializer = inputSerializer,
        outputSerializer = outputSerializer,
    ) { payload ->
        handler(this, payload as I)
    }
}

/**
 * Invokes a specific capability registered by another plugin.
 *
 * This type-safe inline extension handles the casting of the requested capability's
 * return value into a standard Kotlin `Result`.
 *
 * ### Example
 * ```kotlin
 * val result = kernel.sendRequest<HtmlResponse>(
 *     targetNamespace = "org.twonote.export.md",
 *     action = "render_html",
 *     payload = MarkdownRequest("# Hello World")
 * )
 *
 * result.onSuccess { response ->
 *     println(response.html)
 * }.onFailure { error ->
 *     println("RPC Failed: ${error.message}")
 * }
 * ```
 *
 * @param R The expected return type of the capability.
 * @param targetNamespace The [org.twonote.api.plugin.PluginMeta.namespace] of the plugin hosting the capability.
 * @param action The specific capability name being requested.
 * @param payload The data being sent to the capability handler.
 * @return A `Result` encapsulating either the successful return value or an exception
 * (e.g., if the target plugin does not exist, or the capability lacks [CapabilityVisibility]).
 * @throws org.twonote.api.SecurityException If the caller does not have the required [CapabilityVisibility]
 * or if the target capability requires a declaration that is missing from the caller's [org.twonote.api.plugin.PluginMeta].
 */
suspend inline fun <reified R : Any> TwoNoteKernel.sendRequest(
    targetNamespace: String,
    action: String,
    payload: Any
): Result<R> {
    return sendRequestInternal(targetNamespace, action, payload, R::class)
}


/**
 * Registers this plugin as a handler for incoming platform intents.
 *
 * Must be called during `Plugin.load` if the plugin wants to receive deep links
 * or OAuth redirects. Intents are delivered by [org.twonote.kernel.PluginManager.dispatchIntent].
 *
 * Can only be registered once per plugin. Registering twice will overwrite the first one
 * Example:
 * ```kotlin
 * override suspend fun load(kernel: TwoNoteKernel) {
 *     kernel.registerIntentHandler { intent ->
 *         // handle the intent
 *         true
 *     }
 * }
 * ```
 */
suspend fun TwoNoteKernel.registerIntentHandler(
    handler: suspend RequestContext.(PluginIntent) -> Boolean
) {
    registerCapability(
        name = "handle_intent",
        visibility = CapabilityVisibility.PRIVATE,
        handler = handler,
    )
}

/**
 * Opens the given URL in the system browser and waits for a redirect callback
 * matching the caller's namespace.
 *
 * @param openUrl The URL to open (without `redirect_uri` parameter).
 * @return The full callback URI received from the platform.
 */
suspend fun TwoNoteKernel.openBrowserWithRedirect(openUrl: String): Result<String> {
    return sendRequest(
        targetNamespace = BrowserIntentCapability.NAMESPACE,
        action = BrowserIntentCapability.OPEN_WITH_REDIRECT_ACTION,
        payload = OpenBrowserWithRedirectRequest(openUrl = openUrl),
    )
}
