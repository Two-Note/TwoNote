package org.twonote.plugins.pen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.text.RegexOption

import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import okio.ByteString.Companion.toByteString
import okio.ByteString.Companion.decodeBase64
import com.benasher44.uuid.uuid4

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import org.twonote.api.TwoNoteKernel
import org.twonote.components.ColorPickerScreen
import org.twonote.api.extensions.sendRequest
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.plugins.editor.models.LayerContext
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayerPlugin
import org.twonote.api.models.LayerRegistrationResult
import org.twonote.api.models.LayerType
import org.twonote.plugins.editor.models.ModeDefinition

// ---------------------------------------------------------------------------
// LZW Compression Utility
// ---------------------------------------------------------------------------

object Lzw {
    fun compress(uncompressed: String): ByteArray {
        val dictionary = mutableMapOf<String, Int>()
        for (i in 0 until 256) {
            dictionary[i.toChar().toString()] = i
        }

        var w = ""
        val result = mutableListOf<Int>()
        for (c in uncompressed) {
            val wc = w + c
            if (dictionary.containsKey(wc)) {
                w = wc
            } else {
                result.add(dictionary[w]!!)
                dictionary[wc] = dictionary.size
                w = c.toString()
            }
        }

        if (w.isNotEmpty()) {
            result.add(dictionary[w]!!)
        }

        val bytes = ByteArray(result.size * 2)
        for (i in result.indices) {
            val code = result[i]
            bytes[i * 2] = (code shr 8).toByte()
            bytes[i * 2 + 1] = (code and 0xFF).toByte()
        }
        return bytes
    }

    fun decompress(compressed: ByteArray): String {
        val dictionary = mutableMapOf<Int, String>()
        for (i in 0 until 256) {
            dictionary[i] = i.toChar().toString()
        }

        val codes = IntArray(compressed.size / 2)
        for (i in codes.indices) {
            val high = compressed[i * 2].toInt() and 0xFF
            val low = compressed[i * 2 + 1].toInt() and 0xFF
            codes[i] = (high shl 8) or low
        }

        if (codes.isEmpty()) return ""

        var w = dictionary[codes[0]] ?: ""
        val result = StringBuilder(w)

        for (i in 1 until codes.size) {
            val k = codes[i]
            val entry = when {
                dictionary.containsKey(k) -> dictionary[k]!!
                k == dictionary.size -> w + w[0]
                else -> throw IllegalArgumentException("Bad compressed key: $k")
            }

            result.append(entry)
            dictionary[dictionary.size] = w + entry[0]
            w = entry
        }

        return result.toString()
    }
}

// ---------------------------------------------------------------------------
// Custom InkML Serializer
// ---------------------------------------------------------------------------

object PenStateInkMLSerializer : KSerializer<PenState> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("PenState", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: PenState) {
        val xml = StringBuilder()
        xml.append("<ink xmlns=\"http://www.w3.org/2003/InkML\">\n")
        xml.append("  <traceFormat>\n")
        xml.append("    <channel name=\"X\" type=\"decimal\"/>\n")
        xml.append("    <channel name=\"Y\" type=\"decimal\"/>\n")
        xml.append("    <channel name=\"F\" type=\"decimal\"/>\n")
        xml.append("  </traceFormat>\n")

        val colors = value.strokes.map { it.color }.distinct()
        xml.append("  <context>\n")
        // Always write a default brush to preserve strokeWidth
        xml.append("    <brush id=\"brush_default\">\n")
        xml.append("      <brushProperty name=\"width\" value=\"${value.strokeWidth}\" type=\"decimal\"/>\n")
        xml.append("    </brush>\n")
        colors.forEachIndexed { index, color ->
            val hex = color.toString(16).uppercase().padStart(8, '0')
            xml.append("    <brush id=\"brush_$index\">\n")
            xml.append("      <brushProperty name=\"color\" value=\"#$hex\" type=\"color\"/>\n")
            xml.append("      <brushProperty name=\"width\" value=\"${value.strokeWidth}\" type=\"decimal\"/>\n")
            xml.append("    </brush>\n")
        }
        xml.append("  </context>\n")

        value.strokes.forEach { stroke ->
            val brushIndex = colors.indexOf(stroke.color)
            val brushRef = "brush_$brushIndex"
            val hex = stroke.color.toString(16).uppercase().padStart(8, '0')
            xml.append("  <trace id=\"${stroke.id}\" brushRef=\"$brushRef\" color=\"#$hex\" width=\"${value.strokeWidth}\">")
            val pointsStr = stroke.points.joinToString(", ") { p ->
                "${p.x} ${p.y} ${p.pressure}"
            }
            xml.append(pointsStr)
            xml.append("</trace>\n")
        }
        xml.append("</ink>")

        // Encode to Base64 without compression
        val base64 = xml.toString().encodeToByteArray().toByteString().base64()
        encoder.encodeString(base64)
    }

    override fun deserialize(decoder: Decoder): PenState {
        val base64 = decoder.decodeString()
        val xmlBytes = base64.decodeBase64()?.toByteArray() ?: byteArrayOf()
        val xml = xmlBytes.decodeToString()

        val strokes = mutableListOf<PenStroke>()
        var strokeWidth = 4f

        val brushColors = mutableMapOf<String, Long>()
        val brushWidths = mutableMapOf<String, Float>()

        val brushRegex = "<brush\\s+id=\"([^\"]+)\">([\\s\\S]*?)</brush>".toRegex()
        val propertyRegex = "<brushProperty\\s+name=\"([^\"]+)\"\\s+value=\"([^\"]+)\"".toRegex()

        brushRegex.findAll(xml).forEach { matchResult ->
            val id = matchResult.groupValues[1]
            val content = matchResult.groupValues[2]
            propertyRegex.findAll(content).forEach { propMatch ->
                val name = propMatch.groupValues[1]
                val value = propMatch.groupValues[2]
                if (name == "color") {
                    val cleanColor = value.removePrefix("#")
                    val colorVal = cleanColor.toLongOrNull(16) ?: 0xFF000000L
                    brushColors[id] = colorVal
                } else if (name == "width") {
                    val w = value.toFloatOrNull() ?: 4f
                    brushWidths[id] = w
                    strokeWidth = w
                }
            }
        }

        fun extractAttr(attrs: String, name: String): String? {
            val pattern = Regex("""(?:^|\s)${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)')""")
            val match   = pattern.find(attrs) ?: return null
            return match.groupValues[1].ifEmpty { match.groupValues[2] }
        }

        val traceRegex = "<trace\\b([^>]*)>([^<]+)</trace>".toRegex()
        traceRegex.findAll(xml).forEach { matchResult ->
            val attrs = matchResult.groupValues[1]
            val coordsStr = matchResult.groupValues[2]
            val id = extractAttr(attrs, "id") ?: uuid4().toString()
            
            val colorAttr = extractAttr(attrs, "color")
            val widthAttr = extractAttr(attrs, "width")
            
            val color = if (colorAttr != null) {
                val cleanColor = colorAttr.removePrefix("#")
                cleanColor.toLongOrNull(16) ?: 0xFF000000L
            } else {
                val brushRef = extractAttr(attrs, "brushRef")
                if (brushRef != null) brushColors[brushRef] ?: 0xFF000000L else 0xFF000000L
            }

            if (widthAttr != null) {
                widthAttr.toFloatOrNull()?.let { strokeWidth = it }
            }

            val points = coordsStr.split(",").mapNotNull { ptStr ->
                val parts = ptStr.trim().split("\\s+".toRegex())
                if (parts.size >= 2) {
                    val x = parts[0].toFloatOrNull() ?: 0f
                    val y = parts[1].toFloatOrNull() ?: 0f
                    val pressure = if (parts.size >= 3) parts[2].toFloatOrNull() ?: 1.0f else 1.0f
                    PenPoint(x, y, pressure)
                } else {
                    null
                }
            }
            if (points.isNotEmpty()) {
                strokes.add(PenStroke(color, points, id))
            }
        }

        return PenState(strokeWidth = strokeWidth, strokes = strokes)
    }
}

// ---------------------------------------------------------------------------
// Data model
// ---------------------------------------------------------------------------

/**
 * A serializable 2D point used in [PenState] stroke data.
 * Upgraded to support hardware pressure from native styluses.
 */
@Serializable
data class PenPoint(
    val x: Float,
    val y: Float,
    val pressure: Float = 1.0f // Default to 1.0 for non-pressure devices (mouse/touch)
)

/**
 * A single stroke with its own color and list of points.
 */
@Serializable
data class PenStroke(
    val color: Long,
    val points: List<PenPoint>,
    val id: String = uuid4().toString(),
)

/**
 * Serializable state for the pen drawing layer.
 */
@Serializable
data class PenState(
    val strokeWidth: Float = 4f, // Base stroke width, scaled by pressure
    val strokes: List<PenStroke> = emptyList(),
)

// ---------------------------------------------------------------------------
// LayerPlugin — descriptor for the editor registry
// ---------------------------------------------------------------------------

class PenDrawLayerPlugin : LayerPlugin {

    override val localName: String = "pen"
    override val displayName: String = "Pen"
    override val localizedDisplayName = localized(I18nKeys.pluginName)
    override val layerType: LayerType = LayerType.OVERLAY
    override val stateSerializer: KSerializer<*> = PenStateInkMLSerializer

    override val modes: List<ModeDefinition> = listOf(
        ModeDefinition(id = "draw", displayName = "Draw", iconName = "pen"),
        ModeDefinition(id = "erase", displayName = "Erase", iconName = "eraser"),
    )

    override fun defaultState(): Any = PenState()

    override fun createInstance(instanceId: String, context: LayerContext): LayerInstance<*> =
        PenLayer(instanceId, context)
}

// ---------------------------------------------------------------------------
// AutoPlugin — kernel entry point
// ---------------------------------------------------------------------------

@AutoPlugin
class PenCodecPlugin : Plugin {

    override val metadata = PluginMeta(
        name = "Native Pen Codec",
        description = "Hardware-accelerated pressure sensitive pen layer",
        namespace = "org.twonote.pen",
        version = "2.0.0",
        capabilities = listOf("org.twonote.editor.registerLayer"),
        dependencies = listOf("org.twonote.editor@^1.0.0"),
        subscribedEvents = emptyList(),
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.sendRequest<LayerRegistrationResult>(
            targetNamespace = "org.twonote.editor",
            action = "registerLayer",
            payload = mapOf("plugin" to PenDrawLayerPlugin()),
        )
    }
}

// ---------------------------------------------------------------------------
// Per-instance layer — state, rendering, and contextual toolbar
// ---------------------------------------------------------------------------

class PenLayer(
    instanceId: String,
    context: LayerContext,
) : LayerInstance<PenState>(
    pluginId = "org.twonote.pen:pen",
    layerType = LayerType.OVERLAY,
    initialState = PenState(),
    context = context,
) {
    /** Current drawing color — only applies to new strokes. */
    private var currentColor by mutableStateOf(0xFF000000L)

    @Composable
    override fun Render() {
        val activeModeId by context.activeModeId.collectAsState()
        val scrollOffset by context.scrollOffset.collectAsState()
        val isUiEraser = activeModeId.endsWith(":erase")
        val isPenActive = activeModeId.endsWith(":draw") || isUiEraser

        // Report content height based on max stroke Y + viewport padding
        val penContentHeight = remember(state.strokes) {
            val maxY = state.strokes.flatMap { it.points }
                .maxOfOrNull { it.y }?.toInt() ?: 0
            maxY + 200 // allow scroll past last stroke
        }
        LaunchedEffect(penContentHeight) {
            context.reportContentHeight(penContentHeight)
        }

        DrawingCanvas(
            strokes = state.strokes,
            strokeColor = currentColor,
            baseStrokeWidth = state.strokeWidth,
            isUiEraser = isUiEraser,
            enabled = isPenActive,
            scrollOffset = scrollOffset,
            onStrokeComplete = { newPoints ->
                val stroke = PenStroke(color = currentColor, points = newPoints)
                state = state.copy(strokes = state.strokes + stroke)
            },
            onEraseMoved = { position, scaledRadius ->
                state = state.copy(strokes = eraseStrokeAt(state.strokes, position, scaledRadius))
            },
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clipToBounds(),
        )
    }

    @Composable
    override fun ContextualToolbarUI() {
        ColorPickerScreen(
            actColor = Color(currentColor),
            onColorSelected = { color ->
                currentColor = color.toArgb().toLong() and 0xFFFFFFFFL
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Drawing Canvas (Native Hardware Implementation)
// ---------------------------------------------------------------------------

/**
 * Advanced canvas capturing raw pointer events. Supports pressure sensitivity
 * and hardware eraser detection.
 *
 * Two modes controlled by [isUiEraser]:
 * - Erase tool: pen/stylus/mouse/finger erase strokes.
 * - Draw tool: pen/stylus/mouse/finger draw strokes.
 *
 * When the editor's move tool is active, this canvas is disabled (enabled=false)
 * and all pointer events are consumed at the editor framework level for panning.
 *
 * [scrollOffset] offsets visual rendering (Y -= scrollOffset) and pointer
 * capture (Y += scrollOffset) so strokes appear scrolled while stored in
 * document coordinates.
 */
@Composable
private fun DrawingCanvas(
    strokes: List<PenStroke>,
    strokeColor: Long,
    baseStrokeWidth: Float,
    isUiEraser: Boolean,
    enabled: Boolean,
    onStrokeComplete: (List<PenPoint>) -> Unit,
    onEraseMoved: (Offset, Float) -> Unit,
    scrollOffset: Int = 0,
    modifier: Modifier = Modifier,
) {
    var currentPoints by remember { mutableStateOf<List<PenPoint>>(emptyList()) }
    var eraserPosition by remember { mutableStateOf<Offset?>(null) }
    var isHardwareEraserActive by remember { mutableStateOf(false) }
    val eraserRadius = 20f
    val offsetY = scrollOffset.toFloat()

    Canvas(
        modifier = modifier
            .then(
                if (enabled) {
                    Modifier.pointerInput(isUiEraser) {
                        awaitEachGesture {
                            val pointerEvent = awaitPointerEvent(PointerEventPass.Initial)
                            val change = pointerEvent.changes.firstOrNull { it.pressed }
                                ?: return@awaitEachGesture
                            change.consume()

                            val canvasWidth = size.width.toFloat()
                            val scale = if (canvasWidth > 0f) canvasWidth / 1000f else 1f

                            val isHardwareEraser =
                                change.type == PointerType.Eraser ||
                                (change.type == PointerType.Stylus &&
                                    (pointerEvent.buttons.isPressed(0) || pointerEvent.buttons.isSecondaryPressed))
                            isHardwareEraserActive = isHardwareEraser
                            val effectiveEraser = isUiEraser || isHardwareEraser

                            if (effectiveEraser) {
                                eraserPosition = change.position
                                onEraseMoved(
                                    Offset(change.position.x / scale, (change.position.y + offsetY) / scale),
                                    eraserRadius / scale
                                )
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = event.changes.firstOrNull { it.id == change.id }
                                    if (ch != null && ch.pressed) {
                                        eraserPosition = ch.position
                                        onEraseMoved(
                                            Offset(ch.position.x / scale, (ch.position.y + offsetY) / scale),
                                            eraserRadius / scale
                                        )
                                        ch.consume()
                                    }
                                } while (ch != null && ch.pressed)
                                eraserPosition = null
                                isHardwareEraserActive = false
                                currentPoints = emptyList()
                            } else {
                                val pointsList = mutableListOf<PenPoint>()
                                pointsList.add(PenPoint(
                                    x = change.position.x / scale,
                                    y = (change.position.y + offsetY) / scale,
                                    pressure = change.pressure,
                                ))
                                currentPoints = pointsList.toList()
                                var wasPenButtonHeld = false

                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = event.changes.firstOrNull { it.id == change.id }
                                    if (ch != null && ch.pressed) {
                                        val isEraserButton =
                                            ch.type == PointerType.Eraser ||
                                            (ch.type == PointerType.Stylus &&
                                                (event.buttons.isPressed(0) || event.buttons.isSecondaryPressed))
                                        if (isEraserButton) {
                                            if (!wasPenButtonHeld) {
                                                pointsList.clear()
                                                currentPoints = emptyList()
                                            }
                                            eraserPosition = ch.position
                                            onEraseMoved(
                                                Offset(ch.position.x / scale, (ch.position.y + offsetY) / scale),
                                                eraserRadius / scale
                                            )
                                            wasPenButtonHeld = true
                                        } else if (wasPenButtonHeld) {
                                            pointsList.clear()
                                            pointsList.add(PenPoint(
                                                x = ch.position.x / scale,
                                                y = (ch.position.y + offsetY) / scale,
                                                pressure = ch.pressure,
                                            ))
                                            currentPoints = pointsList.toList()
                                            eraserPosition = null
                                            wasPenButtonHeld = false
                                        } else {
                                            pointsList.add(PenPoint(
                                                x = ch.position.x / scale,
                                                y = (ch.position.y + offsetY) / scale,
                                                pressure = ch.pressure,
                                            ))
                                            currentPoints = pointsList.toList()
                                        }
                                        ch.consume()
                                    }
                                } while (ch != null && ch.pressed)

                                eraserPosition = null
                                isHardwareEraserActive = false
                                if (!wasPenButtonHeld && pointsList.size >= 2) {
                                    onStrokeComplete(pointsList)
                                }
                                currentPoints = emptyList()
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        val canvasWidth = size.width
        val scale = if (canvasWidth > 0f) canvasWidth / 1000f else 1f
        val renderedStrokeWidth = baseStrokeWidth * scale

        // Helper to draw smoothed/interpolated strokes with pressure sensitivity
        fun drawSmoothedStroke(points: List<PenPoint>, color: Color, width: Float) {
            val pointsCount = points.size
            if (pointsCount < 2) return

            val scaledPoints = points.map { p ->
                Offset(p.x * scale, p.y * scale - offsetY)
            }

            if (pointsCount == 2) {
                val avgPressure = (points[0].pressure + points[1].pressure) / 2f
                drawLine(
                    color = color,
                    start = scaledPoints[0],
                    end = scaledPoints[1],
                    strokeWidth = (width * avgPressure).coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )
            } else {
                // First segment: from p0 to midpoint(p0, p1)
                val p0 = scaledPoints[0]
                val p1 = scaledPoints[1]
                val mid0 = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
                drawLine(
                    color = color,
                    start = p0,
                    end = mid0,
                    strokeWidth = (width * points[0].pressure).coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )

                // Middle segments: quadratic curves
                for (i in 1 until pointsCount - 1) {
                    val prev = scaledPoints[i - 1]
                    val curr = scaledPoints[i]
                    val next = scaledPoints[i + 1]
                    val start = Offset((prev.x + curr.x) / 2f, (prev.y + curr.y) / 2f)
                    val end = Offset((curr.x + next.x) / 2f, (curr.y + next.y) / 2f)

                    val segmentPath = Path().apply {
                        moveTo(start.x, start.y)
                        quadraticTo(curr.x, curr.y, end.x, end.y)
                    }

                    drawPath(
                        path = segmentPath,
                        color = color,
                        style = Stroke(
                            width = (width * points[i].pressure).coerceAtLeast(1f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // Last segment: from midpoint(last-1, last) to last
                val plastMinus1 = scaledPoints[pointsCount - 2]
                val plast = scaledPoints[pointsCount - 1]
                val midLast = Offset((plastMinus1.x + plast.x) / 2f, (plastMinus1.y + plast.y) / 2f)
                drawLine(
                    color = color,
                    start = midLast,
                    end = plast,
                    strokeWidth = (width * points[pointsCount - 1].pressure).coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )
            }
        }

        // Render stored strokes
        for (stroke in strokes) {
            drawSmoothedStroke(stroke.points, Color(stroke.color), renderedStrokeWidth)
        }

        // Render active live-stroke
        if (currentPoints.isNotEmpty()) {
            drawSmoothedStroke(currentPoints, Color(strokeColor), renderedStrokeWidth)
        }

        // Render eraser circle at viewport position
        val eraserPos = eraserPosition
        if (eraserPos != null) {
            drawCircle(
                color = Color(0x33FF5252),
                radius = eraserRadius,
                center = eraserPos,
            )
            drawCircle(
                color = Color(0xFFFF5252),
                radius = eraserRadius,
                center = eraserPos,
                style = Stroke(width = 2f),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Erasing
// ---------------------------------------------------------------------------

/**
 * Removes strokes whose points intersect the eraser circle at [center] within [radius].
 */
private fun eraseStrokeAt(
    strokes: List<PenStroke>,
    center: Offset,
    radius: Float
): List<PenStroke> {
    return strokes.filterNot { stroke ->
        stroke.points.any { point ->
            (Offset(point.x, point.y) - center).getDistance() <= radius
        }
    }
}
