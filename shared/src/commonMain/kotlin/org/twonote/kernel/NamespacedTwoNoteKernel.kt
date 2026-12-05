package org.twonote.kernel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import org.twonote.api.*
import org.twonote.api.plugin.PluginMeta
import org.twonote.kernel.logging.logKernelRequest
import kotlin.reflect.KClass

/**
 * A security proxy that restricts a plugin's access to the [rootKernel].
 *
 * Every plugin is provided with its own unique instance of this class. It acts as an
 * identity-aware wrapper that enforces the permissions declared in the plugin's
 * [metadata].
 *
 * ### Key Security Features:
 * 1. **Automatic Namespacing**: Any capability registered is automatically prefixed
 *    with the plugin's namespace.
 * 2. **Identity Injection**: Automatically creates a [RequestContext] using the
 *    plugin's namespace for every outgoing request.
 * 3. **Permission Enforcement**: Validates that all event interactions (Pub/Sub)
 *    and RPC requests are authorized by the [PluginMeta].
 * 4. **Resource Tracking**: Keeps track of active subscriptions and capabilities
 *    to ensure a clean [teardown] when the plugin is unloaded.
 */
class NamespacedTwoNoteKernel(
    private val rootKernel: CoreTwoNoteKernel,
    val metadata: PluginMeta
) : TwoNoteKernel {
    override val localeFlow: StateFlow<String> get() = rootKernel.localeFlow
    /** Tracks subscriptions created by this specific plugin for automatic cleanup. */
    private val activeSubscriptions = MutableStateFlow(emptyList<Subscription>())

    /** Tracks capabilities registered by this specific plugin. */
    private val registeredCapabilities = MutableStateFlow(emptyList<String>())

    /**
     * Ensures a string is correctly prefixed with the plugin's namespace.
     * Prevents plugins from registering capabilities in the root or other namespaces.
     */
    private fun String.namespaced(): String {
        return if (this.startsWith(metadata.namespace)) this else "${metadata.namespace}.$this"
    }

    /**
     * Registers a capability, forcing it into the plugin's private namespace.
     *
     * Even if a plugin tries to register `"save"`, it will be stored in the root
     * kernel as `"com.plugin.namespace.save"`.
     */
    override suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        registerCapabilityWithSerializers(name, visibility, inputType, outputType, null, null, handler)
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
        val namespacedName = name.namespaced()

        rootKernel.registerCapabilityInternal(
            name = namespacedName,
            visibility = visibility,
            ownerNamespace = metadata.namespace,
            inputType = inputType,
            outputType = outputType,
            inputSerializer = inputSerializer,
            outputSerializer = outputSerializer,
            handler = handler
        )

        registeredCapabilities.update { it + namespacedName }
    }

    /**
     * Executes an RPC request after verifying visibility and metadata permissions.
     *
     * **Verification Logic:**
     * 1. **Public**: Always allowed.
     * 2. **Protected**: Allowed if calling itself OR if the target is in the caller's [PluginMeta.capabilities].
     * 3. **Private**: Only allowed if the caller's namespace matches the target owner's namespace.
     *
     * @throws SecurityException if any of the above checks fail.
     */
    override suspend fun <R : Any> sendRequestInternal(
        targetNamespace: String,
        action: String,
        payload: Any,
        resultType: KClass<R>
    ): Result<R> {
        val fullAction = "$targetNamespace.$action"
        val ctx = RequestContext(metadata.namespace)

        val result: Result<R> = runCatching {
            val registration = rootKernel.getRegistration(fullAction)
                ?: throw IllegalArgumentException("Capability not found: $fullAction")

            val isSelf = targetNamespace == metadata.namespace
            val isAllowedByMetadata = TopicMatcher.isAllowed(fullAction, metadata.capabilities)

            when (registration.visibility) {
                CapabilityVisibility.PUBLIC -> { /* Allowed */ }
                CapabilityVisibility.PROTECTED -> {
                    if (!isSelf && !isAllowedByMetadata) {
                        throw SecurityException(
                            "Access Denied: Plugin '${metadata.name}' requested PROTECTED capability " +
                                    "'$fullAction', but it's not in its metadata."
                        )
                    }
                }
                CapabilityVisibility.PRIVATE -> {
                    if (!isSelf) {
                        throw SecurityException(
                            "Access Denied: Capability '$fullAction' is PRIVATE to ${registration.ownerNamespace}."
                        )
                    }
                }
            }

            rootKernel.dispatchRequest<R>(targetNamespace, action, ctx, payload, resultType)
        }

        context(ctx) {
            logKernelRequest(fullAction, result, rootKernel.logger)
        }

        return result
    }

    override suspend fun sendRequestJson(
        targetNamespace: String,
        action: String,
        jsonPayload: String
    ): Result<String> {
        val fullAction = "$targetNamespace.$action"
        val ctx = RequestContext(metadata.namespace)

        val result = runCatching {
            val registration = rootKernel.getRegistration(fullAction)
                ?: throw IllegalArgumentException("Capability not found: $fullAction")

            val isSelf = targetNamespace == metadata.namespace
            val isAllowedByMetadata = TopicMatcher.isAllowed(fullAction, metadata.capabilities)

            when (registration.visibility) {
                CapabilityVisibility.PUBLIC -> {}
                CapabilityVisibility.PROTECTED -> {
                    if (!isSelf && !isAllowedByMetadata) {
                        throw SecurityException(
                            "Access Denied: Plugin '${metadata.name}' requested PROTECTED capability " +
                                    "'$fullAction', but it's not in its metadata."
                        )
                    }
                }
                CapabilityVisibility.PRIVATE -> {
                    if (!isSelf) {
                        throw SecurityException(
                            "Access Denied: Capability '$fullAction' is PRIVATE to ${registration.ownerNamespace}."
                        )
                    }
                }
            }

            rootKernel.dispatchRequest<JsonCapabilityPayload>(
                targetNamespace = targetNamespace,
                action = action,
                context = ctx,
                payload = JsonCapabilityPayload(jsonPayload),
                expectedResultType = JsonCapabilityPayload::class
            ).rawJson
        }

        context(ctx) {
            logKernelRequest(fullAction, result, rootKernel.logger)
        }

        return result
    }

    override suspend fun registerContract(contractId: String, priority: Int) {
        rootKernel.registerContractImplementation(contractId, metadata.namespace, priority)
    }

    override suspend fun resolveContract(contractId: String): List<String> {
        return rootKernel.resolveContractProviders(contractId)
    }

    /**
     * Publishes an event only if authorized.
     *
     * Authorization is granted if:
     * 1. The topic is within the plugin's own namespace.
     * 2. The topic matches a pattern in [PluginMeta.publishedEvents].
     *
     * @throws SecurityException if unauthorized.
     */
    override fun <T : Any> publishEvent(topic: String, payload: T) {
        val isOwnNamespace = topic.startsWith("${metadata.namespace}.")
        val isAllowedByMetadata = TopicMatcher.isAllowed(topic, metadata.publishedEvents)

        if (!isOwnNamespace && !isAllowedByMetadata) {
            throw SecurityException(
                "Event Violation: Plugin '${metadata.name}' attempted to publish '$topic', " +
                        "but it is not authorized by its 'publishedEvents' metadata."
            )
        }
        rootKernel.publishEvent(topic, payload)
    }

    /**
     * Subscribes to a topic only if authorized.
     *
     * Authorization is granted if:
     * 1. The topic is within the plugin's own namespace.
     * 2. The topic matches a pattern in [PluginMeta.subscribedEvents].
     *
     * @throws SecurityException if unauthorized.
     */
    override fun <T : Any> subscribe(topic: String, handler: (T) -> Unit): Subscription {
        val isOwnNamespace = topic.startsWith("${metadata.namespace}.")
        val isAllowedByMetadata = TopicMatcher.isAllowed(topic, metadata.subscribedEvents)

        if (!isOwnNamespace && !isAllowedByMetadata) {
            throw SecurityException(
                "Event Violation: Plugin '${metadata.name}' attempted to subscribe to '$topic', " +
                        "but it is not authorized by its 'subscribedEvents' metadata."
            )
        }

        val subscription = rootKernel.subscribe(topic, handler)
        activeSubscriptions.update { it + subscription }

        return Subscription {
            subscription.cancel()
            activeSubscriptions.update { it - subscription }
        }
    }

    /**
     * Invalidates all resources held by this proxy.
     *
     * This is called by the [PluginManager] when a plugin is unloaded. It
     * cancels all active subscriptions to prevent memory leaks and "ghost"
     * event processing.
     */
    suspend fun teardown() {
        val subsToCancel = activeSubscriptions.value
        activeSubscriptions.value = emptyList()
        subsToCancel.forEach { it.cancel() }

        registeredCapabilities.value = emptyList()
        rootKernel.unregisterCapabilitiesFor(metadata.namespace)
    }
}