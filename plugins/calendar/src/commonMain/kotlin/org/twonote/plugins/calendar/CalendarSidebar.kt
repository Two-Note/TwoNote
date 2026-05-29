package org.twonote.plugins.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalTime

/**
 * Renders a time label (e.g., "09:00") for the schedule sidebar.
 */
@Composable
internal fun BasicSidebarLabel(
    time: LocalTime,
    modifier: Modifier = Modifier,
) {
    Text(
        text = "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}",
        modifier = modifier
            .fillMaxHeight()
            .padding(4.dp),
        fontSize = MaterialTheme.typography.bodySmall.fontSize
    )
}

/**
 * Renders a column of time labels from 00:00 to 23:00 with the given [hourHeight].
 *
 * @param label composable for each hour slot; defaults to [BasicSidebarLabel].
 */
@Composable
internal fun ScheduleSidebar(
    hourHeight: Dp,
    modifier: Modifier = Modifier,
    label: @Composable (time: LocalTime) -> Unit = { BasicSidebarLabel(time = it) },
) {
    Column(modifier = modifier) {
        val startTime = LocalTime(0, 0)
        repeat(24) { i ->
            Box(modifier = Modifier.height(hourHeight)) {
                label(LocalTime(i, 0))
            }
        }
    }
}
