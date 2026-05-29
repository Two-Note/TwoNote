package org.twonote.plugins.calendar

import kotlinx.datetime.LocalDateTime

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
            val trimmedLine = line.trim()
            
            when {
                trimmedLine == "BEGIN:VEVENT" -> {
                    currentEvent = mutableMapOf()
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
                }
                currentEvent != null && trimmedLine.isNotEmpty() -> {
                    if (trimmedLine.startsWith(" ") || trimmedLine.startsWith("\t")) {
                        // Continuation of previous line
                        currentEvent[currentKey] = currentEvent[currentKey] + trimmedLine.trim()
                    } else {
                        val colonIndex = trimmedLine.indexOf(':')
                        if (colonIndex > 0) {
                            val key = trimmedLine.substring(0, colonIndex).split(';')[0]
                            val value = trimmedLine.substring(colonIndex + 1)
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
        val summary = eventData["SUMMARY"] ?: return null
        val description = eventData["DESCRIPTION"] ?: ""
        val location = eventData["LOCATION"] ?: ""
        val dtStart = eventData["DTSTART"] ?: return null
        val dtEnd = eventData["DTEND"] ?: return null
        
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
    
    /**
     * Parses an iCal date-time string (format: `YYYYMMDDTHHMMSS[Z]`) into a [LocalDateTime].
     *
     * @return the parsed date-time, or `null` on parse failure.
     */
    private fun parseDateTime(dateTimeStr: String): LocalDateTime? {
        return try {
            // Format: 20241204T083000Z or 20241204T083000
            val cleaned = dateTimeStr.replace("Z", "").replace("-", "").replace(":", "")
            
            if (cleaned.length < 15) return null
            
            val year = cleaned.substring(0, 4).toInt()
            val month = cleaned.substring(4, 6).toInt()
            val day = cleaned.substring(6, 8).toInt()
            val hour = cleaned.substring(9, 11).toInt()
            val minute = cleaned.substring(11, 13).toInt()
            val second = cleaned.substring(13, 15).toInt()
            
            LocalDateTime(year, month, day, hour, minute, second)
        } catch (e: Exception) {
            null
        }
    }
}
