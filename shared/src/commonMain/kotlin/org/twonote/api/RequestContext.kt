package org.twonote.api

import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Metadata describing the origin and identity of a kernel request.
 *
 * The [RequestContext] is automatically generated or propagated by the [TwoNoteKernel]
 * whenever a plugin invokes a capability or publishes an event. It serves as the
 * "passport" for the request, allowing the receiving plugin to verify the identity
 * of the caller and allowing the kernel to enforce [CapabilityVisibility] rules.
 *
 * @property callerNamespace The [org.twonote.api.plugin.PluginMeta.namespace] of the plugin that initiated
 * this request. If the request originated from the host application itself, this
 * may be a reserved system namespace.
 * @property timestamp The point in time (in epoch milliseconds) when this request
 * was created. Useful for debugging and performance monitoring.
 * @property requestId A unique identifier for this specific transaction. This ID
 * should be included in logs to trace a request as it moves through various plugins.
 */
data class RequestContext @OptIn(ExperimentalUuidApi::class) constructor(
    val callerNamespace: String,
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
    val requestId: String = Uuid.random().toString()
)