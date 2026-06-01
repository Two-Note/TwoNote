package org.twonote.kernel.logging

import org.twonote.api.models.LogLevel

class CompositeLogger(val loggers: List<ILogger>) : ILogger {
    override fun log(level: LogLevel, message: String, context: String?, throwable: Throwable?) =
        loggers.forEach { it.log(level, message, context, throwable) }
}
