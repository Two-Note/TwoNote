package org.twonote.components

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import org.twonote.icons.IconSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Immutable data holder for Hue, Saturation, and Value color components in the HSV color space.
 *
 * @property h The hue component in the range of `0.0f` to `360.0f`.
 * @property s The saturation component in the range of `0.0f` (grayscale) to `1.0f` (full color).
 * @property v The value/brightness component in the range of `0.0f` (black) to `1.0f` (full brightness).
 */
@Immutable
internal data class HSV(val h: Float, val s: Float, val v: Float)

/**
 * Converts a Compose [Color] to its [HSV] representation.
 *
 * @return A new [HSV] instance containing the mathematically transformed color values.
 */
internal fun Color.toHSV(): HSV {
    val r = red
    val g = green
    val b = blue
    val max = max(a = r, b = max(a = g, b))
    val min = min(a = r, b = min(a = g, b))
    val delta = max - min
    val h = when {
        delta == 0f -> 0f
        max == r -> (60 * ((g - b) / delta) + 360) % 360
        max == g -> (60 * ((b - r) / delta) + 120) % 360
        else -> (60 * ((r - g) / delta) + 240) % 360
    }
    return HSV(h, s = if (max == 0f) 0f else delta / max, v = max)
}

/**
 * Encodes the [Color] into a hexadecimal string format (`#RRGGBB`).
 *
 * Alpha channels are ignored. The output is always uppercase.
 *
 * @return A standardized hex color string (e.g., "#FFFFFF").
 */
internal fun Color.toHex(): String {
    val r = (red * 255).toInt()
    val g = (green * 255).toInt()
    val b = (blue * 255).toInt()
    return "#${r.toString(radix = 16).padStart(length = 2, padChar = '0').uppercase()}${
        g.toString(radix = 16).padStart(length = 2, padChar = '0').uppercase()
    }${b.toString(radix = 16).padStart(length = 2, padChar = '0').uppercase()}"
}

/**
 * Parses a hexadecimal string into a Compose [Color].
 *
 * The `#` prefix is optional. The string must be exactly 6 hexadecimal characters long (RGB).
 * Returns `null` if the formatting or character set is invalid.
 *
 * @return The extracted [Color] or `null` if parsing fails.
 */
internal fun String.toColorOrNull(): Color? = try {
    val hex = this.removePrefix("#")
    if (hex.length != 6) null
    else {
        val r = hex.substring(0, 2).toInt(radix = 16)
        val g = hex.substring(2, 4).toInt(radix = 16)
        val b = hex.substring(4, 6).toInt(radix = 16)
        Color(red = r, green = g, blue = b)
    }
} catch (e: Exception) {
    null
}

/**
 * Main entry point for the color picker UI. Renders an interactive color preview indicator
 * (anchor button) that opens a modal popup when clicked.
 *
 * **Behavior and Layout Assurances:**
 * - **Independent Placement:** The popup opens centered over the button using `Alignment.Center`.
 * - **Screen Boundary Protection:** Thanks to `clippingEnabled = true`, the window system automatically
 *   keeps the popup within the visible display bounds, even if the anchor button sits at the edge of the screen.
 * - **Responsiveness:** Dynamically switches between a fixed compact height (landscape) and a wrapping
 *   dynamic height (portrait) based on the screen's aspect ratio using `LocalWindowInfo`.
 *
 * @param onColorSelected Callback triggered whenever a new color is selected or typed in the picker,
 * returning the updated [Color].
 */
@Composable
fun ColorPickerScreen(
    onColorSelected: (Color) -> Unit,
    actColor: Color,
    strokeWidth: Float? = null,
    onStrokeWidthChange: ((Float) -> Unit)? = null,
    strokeWidthRange: ClosedFloatingPointRange<Float> = 1f..24f,
) {
    var showPicker by rememberSaveable { mutableStateOf(value = false) }
    var pickedColorArgb by rememberSaveable { mutableStateOf(value = actColor.toArgb()) }
    val pickedColor = remember(key1 = pickedColorArgb) { Color(pickedColorArgb) }

    val windowInfo = LocalWindowInfo.current
    val isWideScreen = windowInfo.containerSize.width > windowInfo.containerSize.height

    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val imeBottomPx = imeInsets.getBottom(density)
    val imeVisible = imeBottomPx > 0


    BoxWithConstraints {
        val isCompact = maxWidth < 100.dp
        val circleSize = if (isCompact) IconSize.LARGE_MOBILE.value else IconSize.LARGE_DESKTOP.value
        Box(
            modifier = Modifier
                .size(circleSize)
                .shadow(elevation = 6.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(pickedColor)
                .border(width = 3.dp, color = MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .clickable { showPicker = !showPicker }
        )

        if (showPicker) {
            val horizontalOffset = with(receiver = density) { (circleSize + 8.dp).toPx().toInt() }
            val verticalOffset = if (imeVisible) {
                -(imeBottomPx + with(receiver = density) { 16.dp.toPx() }.toInt())
            } else {
                0
            }

            Popup(
                alignment = Alignment.Center,
                offset = IntOffset(x = horizontalOffset, y = verticalOffset),
                onDismissRequest = { showPicker = false },
                properties = PopupProperties(
                    focusable = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true,
                    clippingEnabled = true
                )
            ) {
                Surface(
                    modifier = Modifier
                        .width(if (isWideScreen) 520.dp else 300.dp)
                        .then(
                            other = if (isWideScreen && strokeWidth == null) Modifier.requiredHeight(180.dp)
                            else Modifier.wrapContentHeight()
                        ),
                    shape = RoundedCornerShape(size = 24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 6.dp,
                    shadowElevation = 10.dp,
                    border = BorderStroke(width = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    FullColorPicker(
                        selectedColor = pickedColor,
                        strokeWidth = strokeWidth,
                        onStrokeWidthChange = onStrokeWidthChange,
                        strokeWidthRange = strokeWidthRange,
                    ) { newColor ->
                        pickedColorArgb = newColor.toArgb()
                        onColorSelected(newColor)
                    }
                }
            }
        }
    }
}

/**
 * Internal content container for the popup that builds the controls for choosing colors.
 *
 * Synchronizes its internal HSV states with the externally provided color and manages responsive
 * layout shifts according to device orientation:
 * - **Landscape Mode (`isWideScreen = true`):** Arranges the color square, sliders/inputs, and preset palette
 *   horizontally within a [Row] to strictly confine the vertical height to `180.dp`.
 * - **Portrait Mode (`isWideScreen = false`):** Arranges elements vertically inside a [Column] to utilize the vertical space.
 *
 * @param selectedColor The currently active color to be displayed inside the picker inputs.
 * @param onColorChange Callback invoked with the modified [Color] whenever adjustments are made
 * via dragging gestures, text inputs, or preset selection.
 */
@Composable
internal fun FullColorPicker(
    selectedColor: Color,
    strokeWidth: Float? = null,
    onStrokeWidthChange: ((Float) -> Unit)? = null,
    strokeWidthRange: ClosedFloatingPointRange<Float> = 1f..24f,
    onColorChange: (Color) -> Unit,
) {
    val hsvState = remember(key1 = selectedColor) { selectedColor.toHSV() }
    var h by remember { mutableFloatStateOf(value = hsvState.h) }
    var s by remember { mutableFloatStateOf(value = hsvState.s) }
    var v by remember { mutableFloatStateOf(value = hsvState.v) }

    LaunchedEffect(key1 = selectedColor) {
        val currentHsv = selectedColor.toHSV()
        if (Color.hsv(hue = h, saturation = s, value = v).toArgb() != selectedColor.toArgb()) {
            h = currentHsv.h; s = currentHsv.s; v = currentHsv.v
        }
    }

    var textInput by remember(key1 = selectedColor) { mutableStateOf(value = selectedColor.toHex()) }

    val windowInfo = LocalWindowInfo.current
    val containerSize = windowInfo.containerSize
    val isWideScreen = containerSize.width > containerSize.height

    Box(
        modifier = Modifier
            .padding(all = 16.dp)
            .width(if (isWideScreen) 520.dp else 300.dp)
            .wrapContentHeight()
    ) {
        if (isWideScreen) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(140.dp)) {
                    ColorPickerSquare(hue = h, saturation = s, value = v) { ns, nv ->
                        s = ns; v = nv
                        onColorChange(Color.hsv(hue = h, saturation = s, value = v))
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .background(Color.hsv(hue = h, saturation = s, value = v), CircleShape)
                                .border(width = 2.dp, color = MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        )
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = {
                                textInput = it.uppercase()
                                it.toColorOrNull()?.let(block = onColorChange)
                            },
                            modifier = Modifier.weight(1f),
                            label = { Text("HEX") },
                            textStyle = MaterialTheme.typography.bodyMedium,
                            singleLine = true,
                            shape = RoundedCornerShape(size = 12.dp)
                        )
                    }
                    HueBar(h) {
                        h = it
                        onColorChange(Color.hsv(hue = h, saturation = s, value = v))
                    }
                    if (strokeWidth != null && onStrokeWidthChange != null) {
                        ThicknessSliderRow(
                            strokeWidth = strokeWidth,
                            onStrokeWidthChange = onStrokeWidthChange,
                            valueRange = strokeWidthRange,
                            previewColor = Color.hsv(hue = h, saturation = s, value = v),
                        )
                    }
                }

                VerticalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.height(140.dp)
                )

                Box(modifier = Modifier.width(120.dp)) {
                    PresetColors(onSelect = onColorChange)
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
            ) {
                Box(Modifier.fillMaxWidth().height(180.dp)) {
                    ColorPickerSquare(hue = h, saturation = s, value = v) { ns, nv ->
                        s = ns; v = nv
                        onColorChange(Color.hsv(hue = h, saturation = s, value = v))
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .background(Color.hsv(hue = h, saturation = s, value = v), CircleShape)
                            .border(width = 2.dp, color = MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    )
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = {
                            textInput = it.uppercase()
                            it.toColorOrNull()?.let(block = onColorChange)
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text("HEX") },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        singleLine = true,
                        shape = RoundedCornerShape(size = 12.dp)
                    )
                }

                HueBar(h) {
                    h = it
                    onColorChange(Color.hsv(hue = h, saturation = s, value = v))
                }

                if (strokeWidth != null && onStrokeWidthChange != null) {
                    ThicknessSliderRow(
                        strokeWidth = strokeWidth,
                        onStrokeWidthChange = onStrokeWidthChange,
                        valueRange = strokeWidthRange,
                        previewColor = Color.hsv(hue = h, saturation = s, value = v),
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                PresetColors(onSelect = onColorChange)
            }
        }
    }
}

@Composable
private fun ThicknessSliderRow(
    strokeWidth: Float,
    onStrokeWidthChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    previewColor: Color,
) {
    val clamped = strokeWidth.coerceIn(valueRange.start, valueRange.endInclusive)
    val roundedTenth = (clamped * 10f).roundToInt() / 10f
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size((clamped * 0.7f).coerceIn(2f, 18f).dp)
                        .background(previewColor, CircleShape)
                )
            }
            Text(
                text = "$roundedTenth",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Slider(
            value = clamped,
            onValueChange = onStrokeWidthChange,
            valueRange = valueRange,
            steps = 0,
            colors = SliderDefaults.colors(
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Draws a two-dimensional gradient area for selecting Saturation and Value components
 * based on a fixed Hue.
 *
 * **Rendering Details:**
 * - Employs a `drawWithCache` modifier to efficiently stack two gradients (Horizontal: White to Pure Hue,
 *   Vertical: Transparent to Black) without redundant recalculations.
 * - Draws a circular indicator target crosshair whose color dynamically adapts between Black and White
 *   depending on the underlying background brightness level (`value < 0.5f`) to ensure visibility.
 * - Captures touch inputs immediately, handling continuous dragging gestures alongside individual taps.
 *
 * @param hue The base hue angle deciding the dominant color gradient background.
 * @param saturation The selected saturation percentage coordinate mapped to the X-axis.
 * @param value The selected value/brightness coordinate mapped to the Y-axis (drawn inverted).
 * @param onPos Callback executing upon user pointer interaction, yielding normalized coordinates
 * (Saturation, Value) bound within `[0.0f .. 1.0f]`.
 */
@Composable
internal fun ColorPickerSquare(hue: Float, saturation: Float, value: Float, onPos: (Float, Float) -> Unit) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape = RoundedCornerShape(size = 12.dp))
            .drawWithCache {
                val satBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.White,
                        Color.hsv(hue = hue, saturation = 1f, value = 1f)
                    )
                )
                val valBrush = Brush.verticalGradient(colors = listOf(Color.Transparent, Color.Black))
                onDrawBehind {
                    drawRect(satBrush)
                    drawRect(valBrush)
                    drawCircle(
                        color = if (value < 0.5f) Color.White else Color.Black,
                        radius = 6.dp.toPx(),
                        center = Offset(x = saturation * size.width, y = (1f - value) * size.height),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
            .pointerInput(key1 = Unit) {
                detectDragGestures { change, _ ->
                    val x = change.position.x.coerceIn(0f, size.width.toFloat())
                    val y = change.position.y.coerceIn(0f, size.height.toFloat())
                    onPos(x / size.width, 1f - (y / size.height))
                }
            }
            .pointerInput(key1 = Unit) {
                detectTapGestures { pos ->
                    onPos(pos.x / size.width, 1f - (pos.y / size.height))
                }
            }
    ) { }
}

/**
 * Renders a horizontal rainbow slider bar representing the full Hue spectrum.
 *
 * Maps a continuous linear gradient scaling from `0°` through `360°`. A white slider handle
 * explicitly indicates the active position across the track. Pointer coordinates generated
 * from drag behaviors or taps translate directly back to degree angles.
 *
 * @param hue The current hue degree position ranging from `0.0f` up to `360.0f`.
 * @param onHueChange Callback emitting the freshly recalculated hue degree angle on interaction.
 */
@Composable
internal fun HueBar(hue: Float, onHueChange: (Float) -> Unit) {
    val rainbow = remember {
        Brush.horizontalGradient(
            colors = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .clip(CircleShape)
            .pointerInput(key1 = Unit) {
                detectDragGestures { change, _ ->
                    val x = change.position.x.coerceIn(0f, size.width.toFloat())
                    onHueChange((x / size.width) * 360f)
                }
            }
            .pointerInput(key1 = Unit) {
                detectTapGestures { pos ->
                    val x = pos.x.coerceIn(0f, size.width.toFloat())
                    onHueChange((x / size.width) * 360f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(brush = rainbow)
            drawCircle(
                Color.White,
                radius = size.height / 2,
                center = Offset(x = (hue / 360f) * size.width, y = size.height / 2),
                style = Stroke(width = 3.dp.toPx())
            )
        }
    }
}

/**
 * Displays a palette of 10 essential preset standard color circles for rapid selection.
 *
 * Utilizes a responsive [FlowRow] layout structure. The color circles remain at a uniform
 * size of `32.dp` regardless of the screen layout context, wrapping automatically
 * onto successive lines when horizontal space becomes exhausted.
 *
 * @param onSelect Callback passing back the explicitly clicked predefined [Color] item.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetColors(onSelect: (Color) -> Unit) {
    val colors = remember {
        listOf(
            Color(0xFFFFFFFF),
            Color(0xFFFFE500),
            Color(0xFFFF9F20),
            Color(0xFFFF3B30),
            Color(0xFF34C759),
            Color(0xFF007AFF),
            Color(0xFFAF52DE),
            Color(0xFF8E8E93),
            Color(0xFF1C1C1E)
        )
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        colors.forEach { color ->
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(width = 1.dp, Color.LightGray, CircleShape)
                    .clickable { onSelect(color) }
            )
        }
    }
}