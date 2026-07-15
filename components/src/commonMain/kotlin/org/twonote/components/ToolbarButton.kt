package org.twonote.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

/**
 * A 40×40 dp toolbar button with rounded corners, an optional icon, and hover tooltip.
 *
 * The background is transparent by default. On hover a subtle `onSurface` overlay
 * (8 % alpha) is drawn; when [selected] the background uses `primaryContainer`.
 * On hover a tooltip [Popup] appears to the right of the button using a dark
 * surface with white text.
 *
 * @param onClick Called when the button is clicked.
 * @param modifier Modifier applied to the outer container.
 * @param tooltip Optional text shown in a popup on the right on hover.
 * @param iconName SVG file name (without extension) rendered via [AppSvgIcon] with desktop size and `onSurface` tint.
 * @param selected When `true`, uses `primaryContainer` as the background.
 * @param iconTint Optional color override for the icon tint. Defaults to `onSurface`.
 */
@Composable
fun ToolbarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tooltip: String? = null,
    iconName: String,
    selected: Boolean = false,
    iconTint: Color? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    var buttonSize by remember { mutableStateOf(IntSize.Zero) }

    val shape = RoundedCornerShape(8.dp)

    val backgroundColor = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        isHovered -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        else -> Color.Transparent
    }

    Box(
        modifier = modifier.onGloballyPositioned { coordinates ->
            buttonSize = coordinates.size
        }
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(shape)
                .background(backgroundColor)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
            ) {
                AppSvgIcon(
                    name = iconName,
                    size = IconSize.LARGE_DESKTOP,
                    tint = iconTint ?: MaterialTheme.colorScheme.onSurface
                )
            }

        if (isHovered && tooltip != null && buttonSize.height > 0) {
            val density = LocalDensity.current
            val gapPx = with(density) { 8.dp.toPx().toInt() }

            Popup(
                alignment = Alignment.CenterStart,
                offset = IntOffset(buttonSize.width + gapPx, 0),
                onDismissRequest = { },
                properties = PopupProperties(
                    focusable = false,
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                )
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color(0xFF2D2D2D),
                    tonalElevation = 0.dp,
                    shadowElevation = 2.dp
                ) {
                    Text(
                        text = tooltip,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
        }
    }
}
