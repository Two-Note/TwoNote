package org.twonote.kernel

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import org.twonote.api.*
import org.twonote.api.contracts.ContractRegistration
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
     * Registry of contract implementations (`contractId -> list of registrations`).
     */
    private val contracts = mutableMapOf<String, MutableList<ContractRegistration>>()

    /**
     * User-pinned or preferred provider namespace per contract (`contractId -> namespace`).
     */
    private val activeContractProviders = mutableMapOf<String, String>()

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
        registerInternal<Any?, Any?>(name, visibility, "org.twonote.system", inputType, outputType, null, null, handler)
    }

    override suspend fun registerCapabilityWithSerializers(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        inputSerializer: KSerializer<*>?,
        outputSerializer: KSerializer<*>?,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        registerInternal(name, visibility, "org.twonote.system", inputType, outputType, inputSerializer, outputSerializer, handler)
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
        inputSerializer: KSerializer<*>? = null,
        outputSerializer: KSerializer<*>? = null,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        registerInternal(name, visibility, ownerNamespace, inputType, outputType, inputSerializer, outputSerializer, handler)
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
        inputSerializer: KSerializer<*>? = null,
        outputSerializer: KSerializer<*>? = null,
        handler: suspend RequestContext.(I) -> O
    ) {
        kernelMutex.withLock {
            val erasedHandler: suspend RequestContext.(Any?) -> Any? = { payload ->
                @Suppress("UNCHECKED_CAST")
                handler(this, payload as I)
            }

            capabilities[name] = CapabilityRegistration(
                handler = erasedHandler,
                visibility = visibility,
                ownerNamespace = ownerNamespace,
                inputType = inputType,
                outputType = outputType,
                inputSerializer = inputSerializer ?: BuiltInCapabilitySerializers.find<Any>(inputType),
                outputSerializer = outputSerializer ?: BuiltInCapabilitySerializers.find<Any>(outputType),
            )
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
        val reg = kernelMutex.withLock { capabilities[fullAction] } ?: throw IllegalArgumentException("Not found")

        val isJsonCall = payload is JsonCapabilityPayload
        val effectivePayload: Any = if (isJsonCall) {
            decodeJsonInput(fullAction, reg, payload.rawJson)
        } else if (
            reg.inputType == String::class &&
            payload !is String &&
            payload !is Number &&
            payload !is Boolean &&
            payload !is Char
        ) {
            encodeToJsonString(fullAction, payload)
        } else {
            payload
        }

        if (!reg.inputType.isInstance(effectivePayload)) {
            throw IllegalArgumentException(
                "Type Mismatch for $fullAction: Expected ${reg.inputType.simpleName} but got ${effectivePayload::class.simpleName}"
            )
        }

        val result = reg.handler.invoke(context, effectivePayload)

        if (isJsonCall && expectedResultType == JsonCapabilityPayload::class) {
            @Suppress("UNCHECKED_CAST")
            return JsonCapabilityPayload(encodeJsonOutput(fullAction, reg, result)) as R
        }

        if (result == null) {
            @Suppress("UNCHECKED_CAST")
            return null as R
        }

        if (reg.outputType == String::class && expectedResultType != String::class && result is String) {
            val decoded = decodeJsonResult(fullAction, expectedResultType, result)
            @Suppress("UNCHECKED_CAST")
            return decoded as R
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

    @Suppress("UNCHECKED_CAST")
    private fun decodeJsonInput(fullAction: String, reg: CapabilityRegistration, rawJson: String): Any {
        return when {
            reg.inputType == String::class -> rawJson
            reg.inputType == Unit::class -> Unit
            reg.inputSerializer != null -> {
                val ser = reg.inputSerializer as KSerializer<Any>
                kernelJson.decodeFromString(ser, rawJson)
            }
            else -> throw IllegalArgumentException(
                "Capability $fullAction does not support JSON input (${reg.inputType.simpleName} is not serializable)"
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun encodeJsonOutput(fullAction: String, reg: CapabilityRegistration, result: Any?): String {
        if (result == null || result is Unit) return ""
        if (result is String) return result
        val ser = (reg.outputSerializer ?: BuiltInCapabilitySerializers.find<Any>(result::class)) as? KSerializer<Any>
            ?: throw IllegalArgumentException(
                "Capability $fullAction does not support JSON output (${result::class.simpleName} is not serializable)"
            )
        return kernelJson.encodeToString(ser, result)
    }

    private fun encodeToJsonString(fullAction: String, payload: Any): String {
        if (payload is Unit) return ""
        val ser = BuiltInCapabilitySerializers.find<Any>(payload::class)
            ?: throw IllegalArgumentException(
                "Cannot serialize ${payload::class.simpleName} to JSON for $fullAction"
            )
        return kernelJson.encodeToString(ser, payload)
    }

    private fun decodeJsonResult(fullAction: String, expectedType: KClass<*>, rawJson: String): Any {
        if (expectedType == Unit::class) return Unit
        val ser = BuiltInCapabilitySerializers.find<Any>(expectedType)
            ?: throw IllegalArgumentException(
                "Cannot deserialize JSON response from $fullAction into ${expectedType.simpleName}"
            )
        return kernelJson.decodeFromString(ser, rawJson)
    }

    suspend fun registerContractImplementation(
        contractId: String,
        namespace: String,
        priority: Int = 0
    ) {
        kernelMutex.withLock {
            val list = contracts.getOrPut(contractId) { mutableListOf() }
            val existingIdx = list.indexOfFirst { it.namespace == namespace }
            if (existingIdx >= 0) {
                list[existingIdx] = ContractRegistration(contractId, namespace, priority)
            } else {
                list.add(ContractRegistration(contractId, namespace, priority))
            }
        }
    }

    suspend fun setActiveContractProvider(contractId: String, namespace: String): Boolean {
        return kernelMutex.withLock {
            val registered = contracts[contractId]?.any { it.namespace == namespace } == true
            if (registered) {
                activeContractProviders[contractId] = namespace
            }
            registered
        }
    }

    suspend fun resolveContractProviders(contractId: String): List<String> {
        return kernelMutex.withLock {
            val providers = contracts[contractId]
                ?.sortedByDescending { it.priority }
                ?.map { it.namespace }
                ?: return@withLock emptyList()
            val active = activeContractProviders[contractId]
            if (active != null && active in providers) {
                listOf(active) + providers.filter { it != active }
            } else {
                providers
            }
        }
    }

    suspend fun snapshotContracts(): Pair<Map<String, List<String>>, Map<String, String>> {
        return kernelMutex.withLock {
            val map = contracts.mapValues { (_, list) ->
                list.sortedByDescending { it.priority }.map { it.namespace }
            }
            map to activeContractProviders.toMap()
        }
    }

    suspend fun unregisterContractsFor(namespace: String) {
        kernelMutex.withLock {
            contracts.values.forEach { list -> list.removeAll { it.namespace == namespace } }
            activeContractProviders.entries.removeAll { it.value == namespace }
        }
    }

    suspend fun unregisterCapabilitiesFor(namespace: String) {
        kernelMutex.withLock {
            capabilities.entries.removeAll { it.value.ownerNamespace == namespace }
        }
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
    internal suspend fun getRegistration(name: String): CapabilityRegistration? {
        return kernelMutex.withLock { capabilities[name] }
    }

    /**
     * Terminates the [kernelScope], effectively killing all event subscriptions
     * and background processes. Use during application exit.
     */
    fun shutdown() {
        kernelScope.cancel()
    }
}