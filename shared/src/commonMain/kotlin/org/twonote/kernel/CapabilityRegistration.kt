package org.twonote.kernel

import org.twonote.shared.CapabilityVisibility
import org.twonote.shared.RequestContext
import kotlin.reflect.KClass

data class CapabilityRegistration(
    val handler: suspend RequestContext.(Any?) -> Any?,
    val visibility: CapabilityVisibility,
    val ownerNamespace: String,
    val inputType: KClass<*>,
    val outputType: KClass<*>
)
