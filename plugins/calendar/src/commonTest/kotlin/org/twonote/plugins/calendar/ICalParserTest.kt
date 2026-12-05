package org.twonote.plugins.calendar

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class ICalParserTest {
    @Test
    fun parsesBasicEventAndUnescapesText() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            SUMMARY:Team\, Sync
            DESCRIPTION:Line 1\nLine 2\; done
            LOCATION:Room 101
            DTSTART:20261204T093000
            DTEND:20261204T103000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val events = ICalParser.parse(ics)
        assertEquals(1, events.size)
        val event = events.single()
        assertEquals("Team, Sync", event.title)
        assertEquals("Line 1\nLine 2; done", event.description)
        assertEquals("Room 101", event.location)
        assertEquals(LocalDateTime(2026, 12, 4, 9, 30, 0), event.startDateTime)
        assertEquals(LocalDateTime(2026, 12, 4, 10, 30, 0), event.endDateTime)
    }

    @Test
    fun unfoldsRfc5545ContinuationLines() {
        val ics =
            "BEGIN:VCALENDAR\r\n" +
                "BEGIN:VEVENT\r\n" +
                "SUMMARY:Long Event \r\n" +
                " Title\r\n" +
                "DESCRIPTION:Part A\r\n" +
                "\tPart B\r\n" +
                "DTSTART:20261204T140000\r\n" +
                "DTEND:20261204T150000\r\n" +
                "END:VEVENT\r\n" +
                "END:VCALENDAR"

        val events = ICalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals("Long Event Title", events.single().title)
        assertEquals("Part APart B", events.single().description)
    }

    @Test
    fun parsesAllDayDateOnlyEventsAndSkipsMalformed() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            SUMMARY:Missing End
            DTSTART:20261204T090000
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:All Day
            DTSTART;VALUE=DATE:20261205
            DTEND;VALUE=DATE:20261206
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val events = ICalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals("All Day", events.single().title)
        assertEquals(LocalDateTime(2026, 12, 5, 0, 0, 0), events.single().startDateTime)
        assertEquals(LocalDateTime(2026, 12, 6, 0, 0, 0), events.single().endDateTime)
    }

    @Test
    fun unescapesEscapedBackslashBeforeNWithoutCreatingNewline() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            SUMMARY:Path C:\\notes\\file\,1\;2
            DTSTART:20261205T090000
            DTEND:20261205T100000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val events = ICalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals("""Path C:\notes\file,1;2""", events.single().title)
    }
}
