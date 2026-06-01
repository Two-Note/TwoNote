package org.twonote.kernel.logging

import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.twonote.api.models.LogLevel

class ConsoleLogger : ILogger {
    var minLevel: LogLevel = LogLevel.INFO

    override fun log(level: LogLevel, message: String, context: String?, throwable: Throwable?) {
        if (level.ordinal < minLevel.ordinal) return
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        val timestamp = "${now.hour}:${now.minute}:${now.second}.${now.nanosecond / 1_000_000}"
        val contextPart = if (context != null) " [$context]" else ""
        println("[$timestamp] [$level]$contextPart $message")
        throwable?.printStackTrace()
    }
}
