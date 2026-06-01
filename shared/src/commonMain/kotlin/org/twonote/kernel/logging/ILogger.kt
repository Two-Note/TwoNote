package org.twonote.kernel.logging

import org.twonote.api.models.LogLevel

interface ILogger {
    fun log(level: LogLevel, message: String, context: String? = null, throwable: Throwable? = null)

    fun v(message: String, context: String? = null) = log(LogLevel.VERBOSE, message, context)
    fun d(message: String, context: String? = null) = log(LogLevel.DEBUG, message, context)
    fun i(message: String, context: String? = null) = log(LogLevel.INFO, message, context)
    fun w(message: String, context: String? = null) = log(LogLevel.WARN, message, context)
    fun e(message: String, throwable: Throwable? = null, context: String? = null) =
        log(LogLevel.ERROR, message, context, throwable)
}
