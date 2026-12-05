package org.twonote.api

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlin.reflect.KClass

/**
 * A handle to an active event listener.
 *
 * While it is best practice to call [cancel] manually, the [TwoNoteKernel]
 * provided to plugins will automatically cancel all active subscriptions
 * during the plugin's teardown phase.
 */
fun interface Subscription {
    /** Unregisters the associated handler from the event bus. */
    fun cancel()
}

/**
 * The central nervous system of the TwoNote application.
 *
 * The `TwoNoteKernel` acts as the secure mediator between all loaded plugins.
 * Plugins should never communicate with each other directly; instead, they use
 * the Kernel to guarantee loose coupling, type safety, and security.
 *
 * The Kernel supports two distinct communication paradigms:
 *
 * ### 1. Capability Routing (RPC)
 * Request/Response communication directed at a specific plugin. Use this when
 * you need a guaranteed return value (e.g., requesting a file parse).
 * ```text
 * Plugin A ──(Request)──> Kernel ──(Execute)──> Plugin B
 * Plugin A <──(Result)─── Kernel <──(Return)─── Plugin B
 * ```
 *
 * ### 2. Event Bus (Pub/Sub)
 * Fire-and-forget broadcasting. Use this to notify the system of state changes
 * (e.g., user logged in, document saved) without caring who is listening.
 * ```text
 *                 ┌──> Plugin B (Listening)
 * Plugin A ──(Publish)──> Kernel ─┤
 *                 └──> Plugin C (Listening)
 * ```
 *
 * ### 3. UI Integration (Compose)
 * When building UI components via [PluginUIFactory], you do not need to pass the
 * kernel manually. It is provided ambiently via [LocalAppKernel].
 * ```kotlin
 * val kernel = LocalAppKernel.current
 * ```
 */
interface TwoNoteKernel {
    /**
     * The currently active BCP-47 language tag, as a [StateFlow] so composables can observe changes.
     *
     * Read this via the [org.twonote.api.i18n.rememberLocale] helper rather than directly.
     * To change the locale, call the `org.twonote.system.set_locale` capability.
     */
    val localeFlow: StateFlow<String>

    /**
     * Low-level capability registration.
     *
     * **Note:** Plugin developers should use the type-safe `registerCapability`
     * extension function instead of calling this directly.
     *
     * @suppress
     */
    suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(Any?) -> Any?
    )

    /**
     * Low-level capability registration with optional [KSerializer]s for JSON boundary bridging.
     *
     * @suppress
     */
    suspend fun registerCapabilityWithSerializers(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        inputSerializer: KSerializer<*>?,
        outputSerializer: KSerializer<*>?,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        registerCapabilityInternal(name, visibility, inputType, outputType, handler)
    }

    /**
     * Invokes a capability using a raw JSON payload and returns a JSON-encoded response.
     * Used by cross-boundary runtimes such as the Wasm plugin bridge.
     */
    suspend fun sendRequestJson(
        targetNamespace: String,
        action: String,
        jsonPayload: String
    ): Result<String> = sendRequestInternal(
        targetNamespace = targetNamespace,
        action = action,
        payload = jsonPayload,
        resultType = String::class
    )

    /**
     * Registers this plugin as an implementation of a named [contractId] (e.g. [org.twonote.api.contracts.CoreContracts]).
     */
    suspend fun registerContract(contractId: String, priority: Int = 0) {}

    /**
     * Resolves active provider namespaces for [contractId], ordered by active selection then descending priority.
     */
    suspend fun resolveContract(contractId: String): List<String> = emptyList()

    /**
     * Low-level capability invocation.
     *
     * **Note:** Plugin developers should use the type-safe `sendRequest`
     * extension function instead of calling this directly.
     *
     * @suppress
     */
    suspend fun <R : Any> sendRequestInternal(
        targetNamespace: String,
        action: String,
        payload: Any,
        resultType: KClass<R>
    ): Result<R>

    /**
     * Broadcasts a payload to all plugins actively subscribed to the given [topic].
     *
     * This is a "fire-and-forget" operation. The caller will not receive any
     * confirmation of receipt, and execution will not block waiting for subscribers
     * to process the event.
     *
     * @param topic The routing key for this event (e.g., `"editor.text.changed"`).
     * @param payload The data to distribute. Must be serializable.
     * @throws SecurityException If the [topic] does not match any pattern
     * defined in the plugin's [org.twonote.api.plugin.PluginMeta.publishedEvents] via [TopicMatcher]
     */
    fun <T : Any> publishEvent(topic: String, payload: T)

    /**
     * Registers a [handler] to be executed whenever a specific [topic] is published.
     *
     * **Important:** You must hold onto the returned [Subscription] and call
     * `cancel()` during your plugin's `unload()` phase to prevent memory leaks.
     *
     * @param topic The exact string topic to listen for.
     * @param handler The callback executed when a matching event is received.
     * @return A [Subscription] token used to unregister the listener.
     * @throws SecurityException If the [topic] does not match any pattern
     * defined in the plugin's [org.twonote.api.plugin.PluginMeta.subscribedEvents] via [TopicMatcher]
     */
    fun <T : Any> subscribe(
        topic: String,
        handler: (T) -> Unit
    ): Subscription
}
