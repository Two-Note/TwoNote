package org.twonote.plugins.calendar

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime

/**
 * Represents a single calendar event with title, description, location, and start/end times.
 */
data class CalendarEvent(
    val title: String,
    val description: String = "",
    val location: String = "",
    val startDateTime: LocalDateTime,
    val endDateTime: LocalDateTime
) {
    /**
     * Returns `true` if this event occurs on the given date.
     */
    fun isOnDate(date: LocalDate): Boolean {
        return startDateTime.date == date || endDateTime.date == date
    }
    
    /** Returns the start time of the event. */
    fun getStartHour(): LocalTime = startDateTime.time
    /** Returns the end time of the event. */
    fun getEndHour(): LocalTime = endDateTime.time
    /**
     * Returns the event duration in hours as a float.
     */
    fun getDuration(): Float {
        val startMinutes = startDateTime.hour * 60 + startDateTime.minute
        val endMinutes = endDateTime.hour * 60 + endDateTime.minute
        return (endMinutes - startMinutes) / 60f
    }
}
