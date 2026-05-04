package org.twonote.shared

suspend inline fun <reified I : Any, reified O> TwoNoteKernel.registerCapability(
    name: String,
    visibility: CapabilityVisibility,
    noinline handler: suspend RequestContext.(I) -> O
) {
    registerCapabilityInternal(name, visibility, I::class, O::class) { payload ->
        handler(this, payload as I)
    }
}

suspend inline fun <reified R : Any> TwoNoteKernel.sendRequest(
    targetNamespace: String,
    action: String,
    payload: Any
): Result<R> {
    return sendRequestInternal(targetNamespace, action, payload, R::class)
}