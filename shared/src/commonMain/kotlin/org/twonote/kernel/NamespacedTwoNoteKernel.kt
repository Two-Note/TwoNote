package org.twonote.kernel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.twonote.shared.*
import kotlin.reflect.KClass

class NamespacedTwoNoteKernel(
    private val rootKernel: CoreTwoNoteKernel,
    val metadata: PluginMeta
) : TwoNoteKernel {

    private val activeSubscriptions = MutableStateFlow(emptyList<Subscription>())
    private val registeredCapabilities = MutableStateFlow(emptyList<String>())

    private fun String.namespaced(): String {
        return if (this.startsWith(metadata.namespace)) this else "${metadata.namespace}.$this"
    }

    // --- Capability Routing (RPC) ---

    override suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(Any?) -> Any?
    ) {
        val namespacedName = name.namespaced()

        rootKernel.registerInternal(
            name = namespacedName,
            visibility = visibility,
            ownerNamespace = metadata.namespace,
            inputType = inputType,
            outputType = outputType,
            handler = handler
        )

        registeredCapabilities.update { it + namespacedName }
    }

    override suspend fun <R : Any> sendRequestInternal(
        targetNamespace: String,
        action: String,
        payload: Any,
        resultType: KClass<R>
    ): Result<R> {
        return runCatching {
            val context = RequestContext(metadata.namespace)
            val fullAction = "$targetNamespace.$action"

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

            rootKernel.dispatchRequest(targetNamespace, action, context, payload, resultType)
        }
    }

    // --- Event Bus (Pub/Sub) ---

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

    fun teardown() {
        val subsToCancel = activeSubscriptions.value
        activeSubscriptions.value = emptyList()
        subsToCancel.forEach { it.cancel() }

        registeredCapabilities.value = emptyList()
    }
}