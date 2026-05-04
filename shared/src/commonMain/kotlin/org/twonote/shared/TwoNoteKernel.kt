package org.twonote.shared

import kotlin.reflect.KClass

typealias Topic = String
typealias CapabilityName = String

fun interface Subscription {
    fun cancel()
}

interface TwoNoteKernel {

    // --- Capability Routing (RPC) ---
    suspend fun registerCapabilityInternal(
        name: String,
        visibility: CapabilityVisibility,
        inputType: KClass<*>,
        outputType: KClass<*>,
        handler: suspend RequestContext.(Any?) -> Any?
    )

    suspend fun <R : Any> sendRequestInternal(
        targetNamespace: String,
        action: String,
        payload: Any,
        resultType: KClass<R>
    ): Result<R>

    // --- Event Bus (Pub/Sub) ---
    fun <T : Any> publishEvent(topic: Topic, payload: T)

    fun <T : Any> subscribe(
        topic: Topic,
        handler: (T) -> Unit
    ): Subscription
}
