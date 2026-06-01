package org.twonote.api.models

/** Log severity level, used when sending a log request via the kernel capability. */
enum class LogLevel { VERBOSE, DEBUG, INFO, WARN, ERROR }

/**
 * Request payload for the `org.twonote.system.log` capability.
 *
 * @property level The severity of the message.
 * @property message The log message body.
 */
data class LogRequest(
    val level: LogLevel,
    val message: String,
)
