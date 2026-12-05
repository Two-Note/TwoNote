package org.twonote.kernel

import kotlinx.serialization.KSerializer
import org.twonote.api.CapabilityVisibility
import org.twonote.api.RequestContext
import kotlin.reflect.KClass

/**
 * Internal representation of a registered capability within the [CoreTwoNoteKernel].
 *
 * This data class stores the runtime metadata and the execution logic required to
 * invoke a plugin's feature. It bridges the gap between the type-safe API and
 * the type-erased internal routing logic.
 *
 * @property handler The executable logic provided by the plugin.
 * @property visibility The access level defined at registration, used to determine
 * if a [RequestContext.callerNamespace] is permitted to invoke this handler.
 * @property ownerNamespace The [org.twonote.api.plugin.PluginMeta.namespace] of the plugin that registered
 * this capability. This is the "source of truth" for [CapabilityVisibility.PRIVATE] checks.
 * @property inputType The reflected class type of the expected input, used for
 * runtime validation and casting.
 * @property outputType The reflected class type of the expected result, used to
 * ensure the [handler] returns the correct data format.
 * @property inputSerializer Optional [KSerializer] for decoding JSON payloads from Wasm plugins.
 * @property outputSerializer Optional [KSerializer] for encoding responses to JSON for Wasm plugins.
 */
data class CapabilityRegistration(
    val handler: suspend RequestContext.(Any?) -> Any?,
    val visibility: CapabilityVisibility,
    val ownerNamespace: String,
    val inputType: KClass<*>,
    val outputType: KClass<*>,
    val inputSerializer: KSerializer<*>? = null,
    val outputSerializer: KSerializer<*>? = null,
)
