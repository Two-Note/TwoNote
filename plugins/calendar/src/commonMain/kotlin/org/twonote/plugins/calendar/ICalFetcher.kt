package org.twonote.plugins.calendar

import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*

/** Fetches iCal (ICS) content from a URL and parses it into [CalendarEvent] objects. */
object ICalFetcher {
    private val client = HttpClient()

    /**
     * Downloads iCalendar data from the given URL and parses it.
     *
     * @return parsed events, or an empty list on failure.
     */
    suspend fun fetchEvents(url: String): List<CalendarEvent> {
        return try {
            val response: HttpResponse = client.get(url)
            val icalContent = response.bodyAsText()
            ICalParser.parse(icalContent)
        } catch (e: Exception) {
            emptyList()
        }
    }
}
