package org.twonote.plugins.settings

import org.twonote.shared.TwoNoteKernel
import org.twonote.shared.sendRequest

suspend fun TwoNoteKernel.getSetting(key: String): Result<String> {
    return this.sendRequest<String>(
        targetNamespace = "org.twonote.settings",
        action = "get",
        payload = key
    )
}

suspend fun TwoNoteKernel.setSetting(key: String, value: Any) {
    this.sendRequest<Boolean>(
        targetNamespace = "org.twonote.settings",
        action = "set",
        payload = mapOf(
            "key" to key,
            "value" to value
        )
    )
}
