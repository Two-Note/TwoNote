package org.twonote.kernel.logging

import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import okio.FileSystem
import okio.Path
import okio.use
import org.twonote.api.models.LogLevel

class FileLogger(
    private val fs: FileSystem,
    private val logFile: Path,
) : ILogger {
    var minLevel: LogLevel = LogLevel.INFO

    override fun log(level: LogLevel, message: String, context: String?, throwable: Throwable?) {
        if (level.ordinal < minLevel.ordinal) return
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        val timestamp = "${now.date} ${now.hour}:${now.minute}:${now.second}.${now.nanosecond / 1_000_000}"
        val contextPart = if (context != null) " [$context]" else ""
        val entry = buildString {
            append("[$timestamp] [$level]$contextPart $message\n")
            throwable?.let { append(it.stackTraceToString()).append("\n") }
        }
        try {
            fs.appendingSink(logFile).use { sink ->
                sink.write(okio.Buffer().writeUtf8(entry), entry.length.toLong())
            }
        } catch (_: UnsupportedOperationException) {
            // File system does not support sync writes on this platform (e.g. WASM). Silently skip.
        } catch (e: Exception) {
            println("FAILED TO WRITE TO LOG FILE: ${e.message}")
        }
    }
}
