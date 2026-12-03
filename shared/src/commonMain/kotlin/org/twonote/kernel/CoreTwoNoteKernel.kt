package org.twonote.kernel

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.twonote.api.*
import org.twonote.kernel.logging.ILogger
import kotlin.reflect.KClass

/**
 * This class manages the physical storage of capabilities and the broadcasting of events.
 * It is designed to be thread-safe across all platforms by using a [Mutex] for registry
 * updates and a [MutableSharedFlow] for event distribution.
 *
 * @property kernelScope The lifecycle scope of the engine. Uses a [SupervisorJob],
 * meaning a failure in one plugin's background task or event subscriber will not
 * crash the entire kernel.
 */
class CoreTwoNoteKernel(
    val kernelScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    val logger: ILogger
) : TwoNoteKernel {
    private val _locale = MutableStateFlow(
        try {
            org.twonote.api.i18n.I18nJsonLoader.normalizeLocaleTag(
                org.twonote.api.i18n.getPlatformLocaleTag()
            ).substringBefore('-')
        } catch (_: Throwable) {
            "en"
        }
    )
    override val localeFlow: StateFlow<String> = _locale.asStateFlow()

    /** Updates the active locale. Called by the `org.twonote.system.set_locale` capability. */
    fun setLocale(localeTag: String) {
        _locale.value = localeTag
        publishEvent("org.twonote.system.locale_changed", localeTag)
    }
    init {
        logger.i("Kernel initialized", context = "org.twonote.kernel")
    }

    /**
     * Protects the [capabilities] map from concurrent modification exceptions.
     * Vital for KMP where multiple background threads may register capabilities during boot.
     */
    private val kernelMutex = Mutex()

    /**
     * The master registry of all available RPC actions.
     * Keys are formatted as `"$namespace.$action"`.
     */
    private val capabilities = mutableMapOf<String, CapabilityRegistration>()

    /**
     * Shared flow for events. Uses a buffer to ensure that high-frequency events
     * don't immediately block the publisher.
     */
    private val events = MutableSharedFlow<Pair<String, Any>>(extraBufferCapacity = 64)

    /**
     * Registers a capability under the system namespace (`org.twonote.system`).
     * This is used for core engine features.
     */
    override suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        registerInternal(name, visibility, "org.twonote.system", inputType, outputType, handler)
    }

    /**
     * Overload for internal use that allows specifying a custom [ownerNamespace].
     * This is the primary entry point used by [NamespacedTwoNoteKernel].
     */
    suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        ownerNamespace: String,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        registerInternal(name, visibility, ownerNamespace, inputType, outputType, handler)
    }

    /**
     * The actual registration logic.
     *
     * This method "erases" the specific types [I] and [O] into [Any] to allow them
     * to be stored in the heterogeneous [capabilities] map, while preserving
     * the [inputType] and [outputType] checks for runtime validation.
     */
    internal suspend fun <I, O> registerInternal(
        name: String,
        visibility: CapabilityVisibility,
        ownerNamespace: String,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(I) -> O
    ) {
        kernelMutex.withLock {
            val erasedHandler: suspend RequestContext.(Any?) -> Any? = { payload ->
                @Suppress("UNCHECKED_CAST")
                handler(this, payload as I)
            }

            capabilities[name] = CapabilityRegistration(erasedHandler, visibility, ownerNamespace, inputType, outputType)
        }
    }

    /**
     * The primary dispatcher for RPC calls.
     *
     * This method resolves the target capability and performs strict runtime
     * type-checking. It ensures that the [payload] matches the expected inputType
     * and that the result matches the [expectedResultType].
     *
     * @return The result cast to [R].
     * @throws IllegalArgumentException if the capability is not found or types mismatch.
     */
    internal suspend fun <R> dispatchRequest(
        targetNamespace: String,
        action: String,
        context: RequestContext,
        payload: Any,
        expectedResultType: KClass<*>
    ): R {
        val fullAction = "$targetNamespace.$action"
        val reg = capabilities[fullAction] ?: throw IllegalArgumentException("Not found")

        if (!reg.inputType.isInstance(payload)) {
            throw IllegalArgumentException(
                "Type Mismatch for $fullAction: Expected ${reg.inputType.simpleName} but got ${payload::class.simpleName}"
            )
        }

        val result = reg.handler.invoke(context, payload)

        if (result == null) {
            @Suppress("UNCHECKED_CAST")
            return null as R
        }

        if (!expectedResultType.isInstance(result)) {
            throw IllegalArgumentException(
                "Return Type Mismatch for $fullAction: Capability returned ${result.let { it::class.simpleName } ?: "null"} " +
                        "but caller expected ${expectedResultType.simpleName}"
            )
        }

        @Suppress("UNCHECKED_CAST")
        return result as R
    }

    /**
     * Explicitly restricted at the core level.
     *
     * Direct calls to the core kernel lack an identity (namespace). All requests
     * must go through a [NamespacedTwoNoteKernel] to be assigned a [RequestContext].
     *
     * @throws SecurityException always.
     */
    override suspend fun <R : Any> sendRequestInternal(
        targetNamespace: String,
        action: String,
        payload: Any,
        resultType: KClass<R>
    ): Result<R> {
        return runCatching {
            throw SecurityException("Direct kernel access restricted. Use a scoped context.")
        }
    }

    /**
     * Pushes an event onto the [events] flow.
     * Uses [MutableSharedFlow.tryEmit] to ensure the call is non-blocking.
     */
    override fun <T : Any> publishEvent(topic: String, payload: T) {
        events.tryEmit(topic to payload)
    }

    /**
     * Creates a new coroutine to collect events from the [events] flow.
     *
     * Uses [TopicMatcher] to filter events. If a plugin handler crashes,
     * the error is caught to prevent the shared [events] flow from being terminated.
     */
    override fun <T : Any> subscribe(topic: String, handler: (T) -> Unit): Subscription {
        val topicRegex = TopicMatcher.compilePattern(topic)
        val job = kernelScope.launch {
            events.collect { (eventTopic, eventPayload) ->
                if (topicRegex.matches(eventTopic)) {
                    try {
                        @Suppress("UNCHECKED_CAST")
                        handler.invoke(eventPayload as T)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        logger.e("Plugin Error: Event handler for pattern '$topic' crashed: ${e.message}", context = "org.twonote.kernel")
                    }
                }
            }
        }
        return Subscription { job.cancel() }
    }

    /**
     * Retrieves a registration from the map.
     * Used by [NamespacedTwoNoteKernel] to check [CapabilityVisibility] before dispatching.
     */
    internal fun getRegistration(name: String): CapabilityRegistration? {
        return capabilities[name]
    }

    /**
     * Terminates the [kernelScope], effectively killing all event subscriptions
     * and background processes. Use during application exit.
     */
    fun shutdown() {
        kernelScope.cancel()
    }
}