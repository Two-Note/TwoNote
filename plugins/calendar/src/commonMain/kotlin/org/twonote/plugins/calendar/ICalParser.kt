package org.twonote.plugins.calendar

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Parses iCalendar (ICS) text content into [CalendarEvent] objects. */
object ICalParser {
    /**
     * Parses iCal text, extracting VEVENT entries. Skips malformed events.
     *
     * @return list of successfully parsed events; empty if no valid VEVENTs are found.
     */
    fun parse(icalContent: String): List<CalendarEvent> {
        val events = mutableListOf<CalendarEvent>()
        val lines = icalContent.lines()

        var currentEvent: MutableMap<String, String>? = null
        var currentKey = ""

        for (line in lines) {
            val rawLine = line.trimEnd('\r')
            val trimmedLine = rawLine.trim()

            when {
                trimmedLine == "BEGIN:VEVENT" -> {
                    currentEvent = mutableMapOf()
                    currentKey = ""
                }
                trimmedLine == "END:VEVENT" && currentEvent != null -> {
                    try {
                        val event = parseEvent(currentEvent)
                        if (event != null) {
                            events.add(event)
                        }
                    } catch (e: Exception) {
                        // Skip malformed events
                    }
                    currentEvent = null
                    currentKey = ""
                }
                currentEvent != null && rawLine.isNotEmpty() -> {
                    if (rawLine.startsWith(" ") || rawLine.startsWith("\t")) {
                        // RFC 5545 line folding: strip the single leading whitespace character
                        if (currentKey.isNotEmpty()) {
                            currentEvent[currentKey] = (currentEvent[currentKey] ?: "") + rawLine.drop(1)
                        }
                    } else {
                        val colonIndex = rawLine.indexOf(':')
                        if (colonIndex > 0) {
                            val key = rawLine.substring(0, colonIndex).split(';')[0].trim()
                            val value = rawLine.substring(colonIndex + 1)
                            currentEvent[key] = value
                            currentKey = key
                        }
                    }
                }
            }
        }

        return events
    }

    /**
     * Converts a single VEVENT property map into a [CalendarEvent].
     *
     * @return the event, or `null` if required fields (SUMMARY, DTSTART, DTEND) are missing.
     */
    private fun parseEvent(eventData: Map<String, String>): CalendarEvent? {
        val summary = eventData["SUMMARY"]?.let(::unescapeText) ?: return null
        val description = eventData["DESCRIPTION"]?.let(::unescapeText) ?: ""
        val location = eventData["LOCATION"]?.let(::unescapeText) ?: ""
        val dtStart = eventData["DTSTART"]?.trim() ?: return null
        val dtEnd = eventData["DTEND"]?.trim() ?: return null

        val startDateTime = parseDateTime(dtStart) ?: return null
        val endDateTime = parseDateTime(dtEnd) ?: return null

        return CalendarEvent(
            title = summary,
            description = description,
            location = location,
            startDateTime = startDateTime,
            endDateTime = endDateTime
        )
    }

    private fun unescapeText(value: String): String = buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n', 'N' -> append('\n')
                    '\\', ',', ';' -> append(next)
                    else -> {
                        append(ch)
                        append(next)
                    }
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }

    /**
     * Parses an iCal date-time (`YYYYMMDDTHHMMSS[Z]`) or date (`YYYYMMDD`) string into a [LocalDateTime].
     * UTC (`Z`) timestamps are converted to the system's current time zone.
     *
     * @return the parsed date-time, or `null` on parse failure.
     */
    private fun parseDateTime(dateTimeStr: String): LocalDateTime? {
        return try {
            val isUtc = dateTimeStr.endsWith("Z")
            val cleaned = dateTimeStr.removeSuffix("Z").replace("-", "").replace(":", "")

            if (cleaned.length == 8 && cleaned.all { it.isDigit() }) {
                val year = cleaned.substring(0, 4).toInt()
                val month = cleaned.substring(4, 6).toInt()
                val day = cleaned.substring(6, 8).toInt()
                return LocalDateTime(year, month, day, 0, 0, 0)
            }

            if (cleaned.length < 15) return null

            val year = cleaned.substring(0, 4).toInt()
            val month = cleaned.substring(4, 6).toInt()
            val day = cleaned.substring(6, 8).toInt()
            val hour = cleaned.substring(9, 11).toInt()
            val minute = cleaned.substring(11, 13).toInt()
            val second = cleaned.substring(13, 15).toInt()

            val parsed = LocalDateTime(year, month, day, hour, minute, second)
            if (isUtc) {
                parsed.toInstant(TimeZone.UTC).toLocalDateTime(TimeZone.currentSystemDefault())
            } else {
                parsed
            }
        } catch (e: Exception) {
            null
        }
    }
}
