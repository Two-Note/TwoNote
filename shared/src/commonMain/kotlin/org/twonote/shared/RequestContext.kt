package org.twonote.shared

import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class RequestContext @OptIn(ExperimentalUuidApi::class) constructor(
    val callerNamespace: String,
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
    val requestId: String = Uuid.random().toString()
)