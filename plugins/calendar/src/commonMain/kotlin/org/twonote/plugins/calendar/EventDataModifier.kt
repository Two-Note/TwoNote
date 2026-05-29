package org.twonote.plugins.calendar

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.unit.Density

private class EventDataModifier(
    val event: CalendarEvent,
) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?) = event
}

/**
 * Attaches a [CalendarEvent] as parent data for use in custom layout measurements.
 */
internal fun Modifier.eventData(event: CalendarEvent) = this.then(EventDataModifier(event))