package org.twonote.api.models

import kotlinx.serialization.Serializable

/** Log severity level, used when sending a log request via the kernel capability. */
@Serializable
enum class LogLevel { VERBOSE, DEBUG, INFO, WARN, ERROR }

/**
 * Request payload for the `org.twonote.system.log` capability.
 *
 * @property level The severity of the message.
 * @property message The log message body.
 */
@Serializable
data class LogRequest(
    val level: LogLevel,
    val message: String,
)
