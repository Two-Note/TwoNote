package org.twonote.plugins.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import kotlin.math.roundToInt

private class CursorPopupPositionProvider(
    private val cursorOffset: Offset,
    private val offsetX: Int = 16,
    private val offsetY: Int = 0,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = cursorOffset.x.roundToInt() + offsetX
        val y = cursorOffset.y.roundToInt() + offsetY
        return IntOffset(x, y)
    }
}

/**
 * Renders a calendar event block with a tooltip showing details.
 * Positions the tooltip near the cursor using [CursorPopupPositionProvider].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BasicEvent(
    event: CalendarEvent,
    modifier: Modifier = Modifier,
) {
    var cursorOffset by remember { mutableStateOf(Offset.Zero) }
    var windowOffset by remember { mutableStateOf(Offset.Zero) }

    val positionProvider = remember(cursorOffset) {
        CursorPopupPositionProvider(cursorOffset = cursorOffset)
    }

    val startTime = event.getStartHour()
    val endTime = event.getEndHour()

    TooltipBox(
        modifier = modifier,
        positionProvider = positionProvider,
        tooltip = {
            RichTooltip(
                title = { Text(event.title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
            ) {
                Column {
                    Text(
                        text = "${startTime.hour.toString().padStart(2, '0')}:${startTime.minute.toString().padStart(2, '0')} – " +
                            "${endTime.hour.toString().padStart(2, '0')}:${endTime.minute.toString().padStart(2, '0')}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    if (event.location.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = event.location,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    if (event.description.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = event.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        state = rememberTooltipState(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    windowOffset = coordinates.positionInWindow()
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val evt = awaitPointerEvent(PointerEventPass.Main)
                            when (evt.type) {
                                PointerEventType.Enter,
                                PointerEventType.Move -> {
                                    val change = evt.changes.firstOrNull() ?: continue
                                    cursorOffset = Offset(
                                        x = windowOffset.x + change.position.x,
                                        y = windowOffset.y + change.position.y,
                                    )
                                }
                                else -> { }
                            }
                        }
                    }
                }
                .padding(end = 2.dp, bottom = 2.dp)
                .background(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(size = 4.dp))
                .padding(all = 4.dp)
        ) {
            if (event.getDuration() >= 0.75) {
                Text(
                    text = "${startTime.hour.toString().padStart(2, '0')}:${startTime.minute.toString().padStart(2, '0')} - " +
                        "${endTime.hour.toString().padStart(2, '0')}:${endTime.minute.toString().padStart(2, '0')}",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            Text(
                text = event.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )

            if (event.location.isNotEmpty()) {
                Text(
                    text = event.location,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (event.description.isNotEmpty()) {
                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}
