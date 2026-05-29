package org.twonote.plugins.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import kotlin.math.roundToInt

/**
 * Assigns each event a (columnIndex, totalColumns) for side-by-side overlap rendering.
 *
 * Overlapping events are placed in separate columns; non-overlapping events reuse columns.
 */
private fun computeEventColumns(sortedEvents: List<CalendarEvent>): Map<CalendarEvent, Pair<Int, Int>> {
    if (sortedEvents.isEmpty()) return emptyMap()

    val columns = mutableListOf<MutableList<CalendarEvent>>()
    val eventColumnIndex = mutableMapOf<CalendarEvent, Int>()

    for (event in sortedEvents) {
        val startMin = event.getStartHour().hour * 60 + event.getStartHour().minute
        var placed = false
        for ((colIdx, column) in columns.withIndex()) {
            val lastEnd = column.last().let { it.getEndHour().hour * 60 + it.getEndHour().minute }
            if (lastEnd <= startMin) {
                column.add(event)
                eventColumnIndex[event] = colIdx
                placed = true
                break
            }
        }
        if (!placed) {
            columns.add(mutableListOf(event))
            eventColumnIndex[event] = columns.size - 1
        }
    }

    return sortedEvents.associateWith { event ->
        val startMin = event.getStartHour().hour * 60 + event.getStartHour().minute
        val endMin = event.getEndHour().hour * 60 + event.getEndHour().minute
        val maxColInGroup = sortedEvents
            .filter { other ->
                val oStart = other.getStartHour().hour * 60 + other.getStartHour().minute
                val oEnd = other.getEndHour().hour * 60 + other.getEndHour().minute
                oStart < endMin && oEnd > startMin
            }
            .maxOf { eventColumnIndex[it] ?: 0 }
        Pair(eventColumnIndex[event] ?: 0, maxColInGroup + 1)
    }
}

/**
 * Lays out events vertically by time with overlapping events placed side by side.
 * Each event's vertical position and height derive from [hourHeight] and the event duration.
 *
 * @param eventContent composable for rendering each event; defaults to [BasicEvent].
 */
@Composable
internal fun Schedule(
    events: List<CalendarEvent>,
    modifier: Modifier = Modifier,
    eventContent: @Composable (event: CalendarEvent) -> Unit = { BasicEvent(event = it) },
    hourHeight: Dp,
) {
    val sortedEvents = remember(events) { events.sortedBy { it.getStartHour() } }
    val eventColumns = remember(sortedEvents) { computeEventColumns(sortedEvents) }

    Layout(
        content = {
            sortedEvents.forEach { event ->
                Box(modifier = Modifier.eventData(event)) {
                    eventContent(event)
                }
            }
        },
        modifier = modifier,
    ) { measureables, constraints ->
        val height = hourHeight.roundToPx() * 24
        val placeablesWithEvents = measureables.map { measurable ->
            val event = measurable.parentData as CalendarEvent
            val (col, totalCols) = eventColumns[event] ?: Pair(0, 1)
            val eventHeight = (event.getDuration() * hourHeight.toPx()).roundToInt().coerceAtLeast(1)
            val eventWidth = constraints.maxWidth / totalCols
            val placeable = measurable.measure(
                constraints.copy(
                    minWidth = eventWidth,
                    maxWidth = eventWidth,
                    minHeight = eventHeight,
                    maxHeight = eventHeight
                )
            )
            Triple(placeable, event, col to totalCols)
        }
        layout(constraints.maxWidth, height) {
            placeablesWithEvents.forEach { (placeable, event, colInfo) ->
                val (col, totalCols) = colInfo
                val startMin = event.getStartHour().hour * 60 + event.getStartHour().minute
                val eventY = ((startMin / 60f) * hourHeight.toPx()).roundToInt()
                val eventX = col * (constraints.maxWidth / totalCols)
                placeable.place(eventX, eventY)
            }
        }
    }
}
