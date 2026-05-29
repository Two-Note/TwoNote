package org.twonote.plugins.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.kizitonwose.calendar.compose.weekcalendar.WeekCalendarState

/**
 * Renders the week time grid with hour rows, day columns, and event blocks positioned by time.
 *
 * @param eventContent composable for rendering each event; defaults to [BasicEvent].
 */
@Composable
internal fun TimeGrid(
    state: WeekCalendarState,
    events: List<CalendarEvent>,
    eventContent: @Composable (event: CalendarEvent) -> Unit = { BasicEvent(event = it) },
) {
    val hours = (0..23).toList()
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
    ) {
        val hourHeight = 64.dp

        Row(modifier = Modifier.fillMaxWidth()) {
            ScheduleSidebar(
                hourHeight = hourHeight,
            )

            val currentWeekDays = state.firstVisibleWeek.days

            Box(modifier = Modifier.weight(1f)) {
                val dividerColor = MaterialTheme.colorScheme.outlineVariant
                Column {
                    hours.forEach { _ ->
                        Row(
                            modifier = Modifier
                                .height(hourHeight)
                                .drawBehind {
                                    drawLine(
                                        color = dividerColor,
                                        start = Offset(0f, size.height),
                                        end = Offset(size.width, size.height),
                                        strokeWidth = 1.dp.toPx()
                                    )
                                }
                        ) {
                            currentWeekDays.forEach { day ->
                                Box(modifier = Modifier.weight(1f).fillMaxHeight())
                                if (day != currentWeekDays.last()) {
                                    VerticalDivider(
                                        modifier = Modifier.fillMaxHeight(),
                                        color = dividerColor
                                    )
                                }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.matchParentSize()) {
                    currentWeekDays.forEach { weekDay ->
                        val dayEvents = events.filter { it.isOnDate(weekDay.date) }
                        Schedule(
                            events = dayEvents,
                            eventContent = eventContent,
                            hourHeight = hourHeight,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
