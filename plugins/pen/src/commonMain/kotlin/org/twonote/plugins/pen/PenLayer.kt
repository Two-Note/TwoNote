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
import androidx.compose.ui.input.pointer.pointerInput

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
    override val layerType: LayerType = LayerType.OVERLAY
    override val stateSerializer: KSerializer<*> = PenState.serializer()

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
            onEraseMoved = { position ->
                state = state.copy(strokes = eraseStrokeAt(state.strokes, position))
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
    onEraseMoved: (Offset) -> Unit,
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

                            val isHardwareEraser =
                                change.type == PointerType.Eraser ||
                                (change.type == PointerType.Stylus && pointerEvent.buttons.isPressed(0))
                            isHardwareEraserActive = isHardwareEraser
                            val effectiveEraser = isUiEraser || isHardwareEraser

                            if (effectiveEraser) {
                                eraserPosition = change.position
                                onEraseMoved(Offset(
                                    change.position.x,
                                    change.position.y + offsetY
                                ))
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = event.changes.firstOrNull { it.id == change.id }
                                    if (ch != null && ch.pressed) {
                                        eraserPosition = ch.position
                                        onEraseMoved(Offset(
                                            ch.position.x,
                                            ch.position.y + offsetY
                                        ))
                                        ch.consume()
                                    }
                                } while (ch != null && ch.pressed)
                                eraserPosition = null
                                isHardwareEraserActive = false
                                currentPoints = emptyList()
                            } else {
                                val pointsList = mutableListOf<PenPoint>()
                                pointsList.add(PenPoint(
                                    x = change.position.x,
                                    y = change.position.y + offsetY,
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
                                                event.buttons.isPressed(0))
                                        if (isEraserButton) {
                                            if (!wasPenButtonHeld) {
                                                pointsList.clear()
                                                currentPoints = emptyList()
                                            }
                                            eraserPosition = ch.position
                                            onEraseMoved(Offset(
                                                ch.position.x,
                                                ch.position.y + offsetY
                                            ))
                                            wasPenButtonHeld = true
                                        } else if (wasPenButtonHeld) {
                                            pointsList.clear()
                                            pointsList.add(PenPoint(
                                                x = ch.position.x,
                                                y = ch.position.y + offsetY,
                                                pressure = ch.pressure,
                                            ))
                                            currentPoints = pointsList.toList()
                                            eraserPosition = null
                                            wasPenButtonHeld = false
                                        } else {
                                            pointsList.add(PenPoint(
                                                x = ch.position.x,
                                                y = ch.position.y + offsetY,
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
        // Render stored strokes — offset Y by -scrollOffset
        for (stroke in strokes) {
            if (stroke.points.size < 2) continue
            for (i in 0 until stroke.points.size - 1) {
                val p1 = stroke.points[i]
                val p2 = stroke.points[i + 1]
                val strokeWidth = baseStrokeWidth * ((p1.pressure + p2.pressure) / 2f)

                drawLine(
                    color = Color(stroke.color),
                    start = Offset(p1.x, p1.y - offsetY),
                    end = Offset(p2.x, p2.y - offsetY),
                    strokeWidth = strokeWidth.coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )
            }
        }

        // Render active live-stroke
        if (currentPoints.size >= 2) {
            for (i in 0 until currentPoints.size - 1) {
                val p1 = currentPoints[i]
                val p2 = currentPoints[i + 1]
                val strokeWidth = baseStrokeWidth * ((p1.pressure + p2.pressure) / 2f)

                drawLine(
                    color = Color(strokeColor),
                    start = Offset(p1.x, p1.y - offsetY),
                    end = Offset(p2.x, p2.y - offsetY),
                    strokeWidth = strokeWidth.coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )
            }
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
     radius: Float = 20f
 ): List<PenStroke> {
     return strokes.filterNot { stroke ->
         stroke.points.any { point ->
             (Offset(point.x, point.y) - center).getDistance() <= radius
         }
     }
 }
