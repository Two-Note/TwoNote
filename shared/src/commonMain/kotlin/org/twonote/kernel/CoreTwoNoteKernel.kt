package org.twonote.kernel

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.twonote.shared.*
import kotlin.reflect.KClass

class CoreTwoNoteKernel(
    val kernelScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) : TwoNoteKernel {
    private val kernelMutex = Mutex()
    private val capabilities = mutableMapOf<String, CapabilityRegistration>()
    private val events = MutableSharedFlow<Pair<String, Any>>(extraBufferCapacity = 64)

    // --- Capability Routing (RPC) ---

    override suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        registerInternal(name, visibility, "org.twonote.system", inputType, outputType, handler)
    }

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

    // --- Event Bus (Pub/Sub) ---

    override fun <T : Any> publishEvent(topic: String, payload: T) {
        events.tryEmit(topic to payload)
    }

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
                        println("Plugin Error: Event handler for pattern '$topic' crashed: ${e.message}")
                    }
                }
            }
        }
        return Subscription { job.cancel() }
    }

    internal fun getRegistration(name: String): CapabilityRegistration? {
        return capabilities[name]
    }

    fun shutdown() {
        kernelScope.cancel()
    }
}