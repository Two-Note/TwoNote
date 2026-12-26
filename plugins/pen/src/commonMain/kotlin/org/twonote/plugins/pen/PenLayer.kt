package org.twonote.plugins.pen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.twonote.plugins.editor.models.LayoutAnchor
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
            val traceWidth = stroke.strokeWidth ?: value.strokeWidth
            xml.append("  <trace id=\"${stroke.id}\" brushRef=\"$brushRef\" color=\"#$hex\" width=\"$traceWidth\">")
            val pointsStr = stroke.points.joinToString(", ") { p ->
                "${p.x} ${p.y} ${p.pressure}"
            }
            xml.append(pointsStr)
            xml.append("</trace>\n")
        }

        value.groups.forEach { group ->
            val anchorAttr = group.anchorId?.let { " anchorId=\"$it\"" } ?: ""
            xml.append("  <traceGroup id=\"${group.id}\"$anchorAttr fallbackY=\"${group.fallbackTopY}\">\n")
            group.strokeIds.forEach { sid ->
                xml.append("    <traceView traceDataRef=\"$sid\"/>\n")
            }
            xml.append("  </traceGroup>\n")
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
            val brushRef = extractAttr(attrs, "brushRef")

            val color = if (colorAttr != null) {
                val cleanColor = colorAttr.removePrefix("#")
                cleanColor.toLongOrNull(16) ?: 0xFF000000L
            } else {
                if (brushRef != null) brushColors[brushRef] ?: 0xFF000000L else 0xFF000000L
            }

            val traceWidth = widthAttr?.toFloatOrNull() ?: brushRef?.let { brushWidths[it] }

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
                strokes.add(PenStroke(color, points, id, strokeWidth = traceWidth))
            }
        }

        val groups = mutableListOf<StrokeGroup>()
        val groupRegex = "<traceGroup\\b([^>]*)>([\\s\\S]*?)</traceGroup>".toRegex()
        val viewRegex = "<traceView\\b[^>]*?traceDataRef\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')".toRegex()
        groupRegex.findAll(xml).forEach { matchResult ->
            val attrs = matchResult.groupValues[1]
            val inner = matchResult.groupValues[2]
            val id = extractAttr(attrs, "id") ?: uuid4().toString()
            val anchorId = extractAttr(attrs, "anchorId")?.takeIf { it.isNotBlank() }
            val fallbackY = extractAttr(attrs, "fallbackY")?.toFloatOrNull() ?: 0f
            val strokeIds = viewRegex.findAll(inner).mapNotNull { m ->
                m.groupValues[1].ifEmpty { m.groupValues[2] }.takeIf { it.isNotEmpty() }
            }.toList()
            if (strokeIds.isNotEmpty()) {
                groups.add(
                    StrokeGroup(
                        id = id,
                        strokeIds = strokeIds,
                        anchorId = anchorId,
                        fallbackTopY = fallbackY,
                    )
                )
            }
        }

        return PenState(strokeWidth = strokeWidth, strokes = strokes, groups = groups)
    }
}

// ---------------------------------------------------------------------------
// Data model
// ---------------------------------------------------------------------------

/**
 * A serializable 2D point used in [PenState] stroke data (in logical `dp`).
 */
@Serializable
data class PenPoint(
    val x: Float,
    val y: Float,
    val pressure: Float = 1.0f,
)

/**
 * A single stroke with its own color and list of points.
 */
@Serializable
data class PenStroke(
    val color: Long,
    val points: List<PenPoint>,
    val id: String = uuid4().toString(),
    val strokeWidth: Float? = null,
)

/**
 * A spatial cluster of strokes sharing a single layout anchor.
 */
@Serializable
data class StrokeGroup(
    val id: String = uuid4().toString(),
    val strokeIds: List<String>,
    val anchorId: String? = null,
    val fallbackTopY: Float = 0f,
)

/**
 * Serializable state for the pen drawing layer.
 */
@Serializable
data class PenState(
    val strokeWidth: Float = 4f, // Base stroke width in dp, scaled by pressure
    val strokes: List<PenStroke> = emptyList(),
    val groups: List<StrokeGroup> = emptyList(),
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
        ModeDefinition(id = "lasso", displayName = "Lasso", iconName = "lasso"),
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

    /** Currently selected group IDs in Lasso mode. */
    private var selectedGroupIds by mutableStateOf<Set<String>>(emptySet())

    @Composable
    override fun Render() {
        val activeModeId by context.activeModeId.collectAsState()
        val scrollOffset by context.scrollOffset.collectAsState()
        val panOffsetX by context.panOffsetX.collectAsState()
        val zoomScale by context.zoomScale.collectAsState()
        val anchors by context.anchors.collectAsState()
        val density = LocalDensity.current.density

        val isUiEraser = activeModeId.endsWith(":erase")
        val isLassoMode = activeModeId.endsWith(":lasso")
        val isPenActive = activeModeId.endsWith(":draw") || isUiEraser || isLassoMode

        LaunchedEffect(isLassoMode) {
            if (!isLassoMode) {
                selectedGroupIds = emptySet()
            }
        }

        // Keep fallbackTopY synced to live anchor positions so unmapped/reopened notes stay accurate
        LaunchedEffect(anchors) {
            if (anchors.isNotEmpty() && state.groups.isNotEmpty()) {
                var changed = false
                val updatedGroups = state.groups.map { group ->
                    val anchor = group.anchorId?.let { anchors[it] }
                    if (anchor != null && kotlin.math.abs(anchor.topYDp - group.fallbackTopY) > 0.5f) {
                        changed = true
                        group.copy(fallbackTopY = anchor.topYDp)
                    } else {
                        group
                    }
                }
                if (changed) {
                    state = state.copy(groups = updatedGroups)
                }
            }
        }

        // Report content height based on max stroke document Y + padding
        val penContentHeight = remember(state.strokes, state.groups, anchors, density, zoomScale) {
            val strokeById = state.strokes.associateBy { it.id }
            val groupedIds = state.groups.flatMap { it.strokeIds }.toSet()
            var maxYDp = 0f
            for (group in state.groups) {
                val baseY = groupBaseYDp(group, anchors)
                for (sid in group.strokeIds) {
                    val s = strokeById[sid] ?: continue
                    val m = s.points.maxOfOrNull { it.y } ?: 0f
                    maxYDp = maxOf(maxYDp, baseY + m)
                }
            }
            for (s in state.strokes) {
                if (s.id !in groupedIds) {
                    maxYDp = maxOf(maxYDp, s.points.maxOfOrNull { it.y } ?: 0f)
                }
            }
            if (maxYDp > 0f) ((maxYDp + 200f) * density * zoomScale).toInt() else 0
        }
        LaunchedEffect(penContentHeight) {
            context.reportContentHeight(penContentHeight)
        }

        DrawingCanvas(
            strokes = state.strokes,
            groups = state.groups,
            anchors = anchors,
            selectedGroupIds = selectedGroupIds,
            strokeColor = currentColor,
            baseStrokeWidth = state.strokeWidth,
            isUiEraser = isUiEraser,
            isLassoMode = isLassoMode,
            enabled = isPenActive,
            scrollOffset = scrollOffset,
            panOffsetX = panOffsetX,
            zoomScale = zoomScale,
            onStrokeComplete = { docPoints ->
                state = addStrokeToState(state, currentColor, docPoints, anchors)
            },
            onEraseMoved = { docCenterDp, radiusDp ->
                val remaining = eraseStrokeAt(state, docCenterDp, radiusDp, anchors)
                state = remaining
            },
            onSelectionChange = { newSelection ->
                // Ensure any selected ungrouped strokes are wrapped in groups
                val (ensuredState, resolvedIds) = ensureGroupedSelection(state, newSelection)
                state = ensuredState
                selectedGroupIds = resolvedIds
            },
            onMoveSelectedGroups = { deltaDp ->
                if (selectedGroupIds.isNotEmpty()) {
                    state = moveStrokeGroups(state, selectedGroupIds, deltaDp, anchors)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clipToBounds(),
        )
    }

    @Composable
    override fun ContextualToolbarUI() {
        val activeModeId by context.activeModeId.collectAsState()
        if (activeModeId.endsWith(":lasso")) {
            val translations = rememberPluginTranslations()
            if (selectedGroupIds.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectedGroupIds.size > 1) {
                        TextButton(
                            onClick = {
                                val (mergedState, mergedId) = mergeSelectedGroups(
                                    state = state,
                                    selectedIds = selectedGroupIds,
                                    anchors = context.anchors.value,
                                )
                                state = mergedState
                                selectedGroupIds = if (mergedId != null) setOf(mergedId) else emptySet()
                            }
                        ) {
                            Text(translations[I18nKeys.mergeGroups])
                        }
                    }
                    TextButton(
                        onClick = {
                            state = deleteSelectedGroups(state, selectedGroupIds)
                            selectedGroupIds = emptySet()
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Text(translations[I18nKeys.deleteSelected])
                    }
                }
            }
        } else if (activeModeId.endsWith(":draw")) {
            ColorPickerScreen(
                actColor = Color(currentColor),
                onColorSelected = { color ->
                    currentColor = color.toArgb().toLong() and 0xFFFFFFFFL
                },
                strokeWidth = state.strokeWidth,
                onStrokeWidthChange = { width ->
                    state = state.copy(strokeWidth = width)
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Anchor & StrokeGroup Helpers
// ---------------------------------------------------------------------------

private const val GROUP_PROXIMITY_DP = 40f

private fun groupBaseYDp(
    group: StrokeGroup,
    anchors: Map<String, LayoutAnchor>,
): Float = group.anchorId?.let { anchors[it]?.topYDp } ?: group.fallbackTopY

/**
 * Resolves the best [LayoutAnchor] for [docYDp].
 *
 * When any fixed-page anchor (e.g., PDF page) is present, text anchors are ignored
 * so PDF annotations never attach to or shift with markdown text.
 */
internal fun resolveBestAnchor(
    docYDp: Float,
    anchors: Map<String, LayoutAnchor>,
): LayoutAnchor? {
    if (anchors.isEmpty()) return null
    val hasFixed = anchors.values.any { it.isFixedPage }
    val candidates = if (hasFixed) anchors.values.filter { it.isFixedPage } else anchors.values.toList()
    if (candidates.isEmpty()) return null

    // 1. Anchor whose [topYDp, topYDp + heightDp] contains docYDp
    candidates.firstOrNull { docYDp >= it.topYDp && docYDp <= it.topYDp + it.heightDp }
        ?.let { return it }

    // 2. Nearest anchor above docYDp, or the first anchor overall
    return candidates.filter { it.topYDp <= docYDp }.maxByOrNull { it.topYDp }
        ?: candidates.minByOrNull { it.topYDp }
}

private fun pointsBounds(points: List<PenPoint>): Rect? {
    if (points.isEmpty()) return null
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (p in points) {
        if (p.x < minX) minX = p.x
        if (p.y < minY) minY = p.y
        if (p.x > maxX) maxX = p.x
        if (p.y > maxY) maxY = p.y
    }
    return Rect(minX, minY, maxX, maxY)
}

private fun groupDocumentBounds(
    group: StrokeGroup,
    strokeById: Map<String, PenStroke>,
    anchors: Map<String, LayoutAnchor>,
): Rect? {
    val baseY = groupBaseYDp(group, anchors)
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var any = false
    for (sid in group.strokeIds) {
        val stroke = strokeById[sid] ?: continue
        for (p in stroke.points) {
            val dy = baseY + p.y
            if (p.x < minX) minX = p.x
            if (dy < minY) minY = dy
            if (p.x > maxX) maxX = p.x
            if (dy > maxY) maxY = dy
            any = true
        }
    }
    return if (any) Rect(minX, minY, maxX, maxY) else null
}

internal fun addStrokeToState(
    state: PenState,
    color: Long,
    docPoints: List<PenPoint>,
    anchors: Map<String, LayoutAnchor>,
): PenState {
    val newBounds = pointsBounds(docPoints) ?: return state
    val strokeById = state.strokes.associateBy { it.id }

    // Find an existing StrokeGroup within GROUP_PROXIMITY_DP
    val targetGroup = state.groups.firstOrNull { group ->
        val gBounds = groupDocumentBounds(group, strokeById, anchors) ?: return@firstOrNull false
        val expanded = Rect(
            left = gBounds.left - GROUP_PROXIMITY_DP,
            top = gBounds.top - GROUP_PROXIMITY_DP,
            right = gBounds.right + GROUP_PROXIMITY_DP,
            bottom = gBounds.bottom + GROUP_PROXIMITY_DP,
        )
        expanded.overlaps(newBounds)
    }

    return if (targetGroup != null) {
        val baseY = groupBaseYDp(targetGroup, anchors)
        val localPoints = docPoints.map { it.copy(y = it.y - baseY) }
        val stroke = PenStroke(color = color, points = localPoints, strokeWidth = state.strokeWidth)
        val updatedGroups = state.groups.map {
            if (it.id == targetGroup.id) it.copy(strokeIds = it.strokeIds + stroke.id) else it
        }
        state.copy(strokes = state.strokes + stroke, groups = updatedGroups)
    } else {
        val anchor = resolveBestAnchor(newBounds.top, anchors)
        val baseY = anchor?.topYDp ?: 0f
        val localPoints = docPoints.map { it.copy(y = it.y - baseY) }
        val stroke = PenStroke(color = color, points = localPoints, strokeWidth = state.strokeWidth)
        val group = StrokeGroup(
            strokeIds = listOf(stroke.id),
            anchorId = anchor?.id,
            fallbackTopY = baseY,
        )
        state.copy(strokes = state.strokes + stroke, groups = state.groups + group)
    }
}

private fun ensureGroupedSelection(
    state: PenState,
    selectedIds: Set<String>,
): Pair<PenState, Set<String>> {
    // selectedIds may contain groupIds or ungrouped strokeIds (prefixed with "stroke:")
    val newGroups = state.groups.toMutableList()
    val resolvedGroupIds = mutableSetOf<String>()
    for (id in selectedIds) {
        if (id.startsWith("stroke:")) {
            val sid = id.removePrefix("stroke:")
            val g = StrokeGroup(strokeIds = listOf(sid), anchorId = null, fallbackTopY = 0f)
            newGroups.add(g)
            resolvedGroupIds.add(g.id)
        } else {
            resolvedGroupIds.add(id)
        }
    }
    return state.copy(groups = newGroups) to resolvedGroupIds
}

internal fun moveStrokeGroups(
    state: PenState,
    groupIds: Set<String>,
    deltaDp: Offset,
    anchors: Map<String, LayoutAnchor>,
): PenState {
    val strokeById = state.strokes.associateBy { it.id }.toMutableMap()
    val updatedGroups = state.groups.map { group ->
        if (group.id !in groupIds) return@map group

        val oldBaseY = groupBaseYDp(group, anchors)
        // Compute new document topY after delta
        var minDocY = Float.POSITIVE_INFINITY
        for (sid in group.strokeIds) {
            val s = strokeById[sid] ?: continue
            for (p in s.points) {
                val dy = oldBaseY + p.y + deltaDp.y
                if (dy < minDocY) minDocY = dy
            }
        }
        val newAnchor = if (minDocY.isFinite()) resolveBestAnchor(minDocY, anchors) else null
        val newBaseY = newAnchor?.topYDp ?: (oldBaseY + deltaDp.y)

        for (sid in group.strokeIds) {
            val s = strokeById[sid] ?: continue
            strokeById[sid] = s.copy(
                points = s.points.map { p ->
                    p.copy(
                        x = p.x + deltaDp.x,
                        y = (oldBaseY + p.y + deltaDp.y) - newBaseY,
                    )
                }
            )
        }
        group.copy(anchorId = newAnchor?.id, fallbackTopY = newBaseY)
    }
    val updatedStrokes = state.strokes.map { strokeById[it.id] ?: it }
    return state.copy(strokes = updatedStrokes, groups = updatedGroups)
}

private fun deleteSelectedGroups(
    state: PenState,
    selectedIds: Set<String>,
): PenState {
    val strokeIdsToRemove = state.groups
        .filter { it.id in selectedIds }
        .flatMap { it.strokeIds }
        .toSet()
    return state.copy(
        strokes = state.strokes.filterNot { it.id in strokeIdsToRemove },
        groups = state.groups.filterNot { it.id in selectedIds },
    )
}

private fun mergeSelectedGroups(
    state: PenState,
    selectedIds: Set<String>,
    anchors: Map<String, LayoutAnchor>,
): Pair<PenState, String?> {
    val toMerge = state.groups.filter { it.id in selectedIds }
    if (toMerge.size <= 1) return state to toMerge.firstOrNull()?.id

    val strokeById = state.strokes.associateBy { it.id }.toMutableMap()
    val topGroup = toMerge.minByOrNull { groupBaseYDp(it, anchors) } ?: return state to null
    val targetBaseY = groupBaseYDp(topGroup, anchors)
    val mergedStrokeIds = mutableListOf<String>()

    for (g in toMerge) {
        val gBaseY = groupBaseYDp(g, anchors)
        for (sid in g.strokeIds) {
            val s = strokeById[sid] ?: continue
            if (g.id != topGroup.id) {
                strokeById[sid] = s.copy(
                    points = s.points.map { p -> p.copy(y = (gBaseY + p.y) - targetBaseY) }
                )
            }
            mergedStrokeIds.add(sid)
        }
    }

    val mergedGroup = topGroup.copy(strokeIds = mergedStrokeIds)
    val nextGroups = state.groups.filterNot { it.id in selectedIds } + mergedGroup
    val nextStrokes = state.strokes.map { strokeById[it.id] ?: it }
    return state.copy(strokes = nextStrokes, groups = nextGroups) to mergedGroup.id
}

// ---------------------------------------------------------------------------
// Drawing Canvas (Native Hardware Implementation)
// ---------------------------------------------------------------------------

/**
 * Advanced canvas capturing stylus/mouse pointer events in logical `dp` coordinates.
 *
 * `PointerType.Touch` (finger) is intentionally ignored so 1-finger panning and 2-finger
 * pinch-to-zoom pass through to the editor viewport. Only `Stylus`, `Eraser`, and `Mouse`
 * activate Draw, Erase, and Lasso tools.
 */
@Composable
private fun DrawingCanvas(
    strokes: List<PenStroke>,
    groups: List<StrokeGroup>,
    anchors: Map<String, LayoutAnchor>,
    selectedGroupIds: Set<String>,
    strokeColor: Long,
    baseStrokeWidth: Float,
    isUiEraser: Boolean,
    isLassoMode: Boolean,
    enabled: Boolean,
    onStrokeComplete: (List<PenPoint>) -> Unit,
    onEraseMoved: (Offset, Float) -> Unit,
    onSelectionChange: (Set<String>) -> Unit,
    onMoveSelectedGroups: (Offset) -> Unit,
    scrollOffset: Int = 0,
    panOffsetX: Float = 0f,
    zoomScale: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val pxPerDp = (density * zoomScale).coerceAtLeast(0.1f)
    val offsetY = scrollOffset.toFloat()

    var currentDocPoints by remember { mutableStateOf<List<PenPoint>>(emptyList()) }
    var eraserScreenPos by remember { mutableStateOf<Offset?>(null) }
    var lassoDocPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var dragDeltaDp by remember { mutableStateOf(Offset.Zero) }
    val eraserRadiusPx = 20f

    val strokeById = remember(strokes) { strokes.associateBy { it.id } }

    val selectionBoundsDp = remember(selectedGroupIds, groups, strokeById, anchors) {
        if (selectedGroupIds.isEmpty()) null
        else {
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var any = false
            for (g in groups) {
                if (g.id !in selectedGroupIds) continue
                val b = groupDocumentBounds(g, strokeById, anchors) ?: continue
                if (b.left < minX) minX = b.left
                if (b.top < minY) minY = b.top
                if (b.right > maxX) maxX = b.right
                if (b.bottom > maxY) maxY = b.bottom
                any = true
            }
            if (any) Rect(minX, minY, maxX, maxY) else null
        }
    }

    fun screenToDocDp(pos: Offset): Offset = Offset(
        x = pos.x / pxPerDp + panOffsetX,
        y = (pos.y + offsetY) / pxPerDp,
    )

    fun docToScreenPx(docX: Float, docY: Float): Offset = Offset(
        x = (docX - panOffsetX) * pxPerDp,
        y = docY * pxPerDp - offsetY,
    )

    Canvas(
        modifier = modifier
            .then(
                if (enabled) {
                    Modifier.pointerInput(isUiEraser, isLassoMode, pxPerDp, panOffsetX, offsetY, selectionBoundsDp) {
                        awaitEachGesture {
                            val pointerEvent = awaitPointerEvent(PointerEventPass.Initial)
                            // Only stylus, eraser, or mouse activate the tool; finger touch passes through for pan/zoom
                            val change = pointerEvent.changes.firstOrNull {
                                it.pressed && it.type != PointerType.Touch
                            } ?: return@awaitEachGesture
                            change.consume()

                            val startDoc = screenToDocDp(change.position)

                            if (isLassoMode) {
                                val selBounds = selectionBoundsDp
                                val paddedBounds = selBounds?.let {
                                    Rect(it.left - 12f, it.top - 12f, it.right + 12f, it.bottom + 12f)
                                }
                                if (paddedBounds != null && paddedBounds.contains(startDoc)) {
                                    // Drag selected groups
                                    dragDeltaDp = Offset.Zero
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val ch = event.changes.firstOrNull { it.id == change.id }
                                        if (ch != null && ch.pressed) {
                                            val currDoc = screenToDocDp(ch.position)
                                            dragDeltaDp = currDoc - startDoc
                                            ch.consume()
                                        }
                                    } while (ch != null && ch.pressed)
                                    val finalDelta = dragDeltaDp
                                    dragDeltaDp = Offset.Zero
                                    if (finalDelta.getDistance() > 0.5f) {
                                        onMoveSelectedGroups(finalDelta)
                                    }
                                } else {
                                    // Draw lasso loop
                                    val poly = mutableListOf(startDoc)
                                    lassoDocPoints = poly.toList()
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val ch = event.changes.firstOrNull { it.id == change.id }
                                        if (ch != null && ch.pressed) {
                                            poly.add(screenToDocDp(ch.position))
                                            lassoDocPoints = poly.toList()
                                            ch.consume()
                                        }
                                    } while (ch != null && ch.pressed)
                                    lassoDocPoints = emptyList()
                                    if (poly.size >= 3) {
                                        val hitIds = findHitsInPolygon(poly, strokes, groups, anchors)
                                        onSelectionChange(hitIds)
                                    } else {
                                        onSelectionChange(emptySet())
                                    }
                                }
                                return@awaitEachGesture
                            }

                            val isHardwareEraser =
                                change.type == PointerType.Eraser ||
                                (change.type == PointerType.Stylus &&
                                    (pointerEvent.buttons.isPressed(0) || pointerEvent.buttons.isSecondaryPressed))
                            val effectiveEraser = isUiEraser || isHardwareEraser

                            if (effectiveEraser) {
                                eraserScreenPos = change.position
                                onEraseMoved(startDoc, eraserRadiusPx / pxPerDp)
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = event.changes.firstOrNull { it.id == change.id }
                                    if (ch != null && ch.pressed) {
                                        eraserScreenPos = ch.position
                                        onEraseMoved(screenToDocDp(ch.position), eraserRadiusPx / pxPerDp)
                                        ch.consume()
                                    }
                                } while (ch != null && ch.pressed)
                                eraserScreenPos = null
                                currentDocPoints = emptyList()
                            } else {
                                val pointsList = mutableListOf(
                                    PenPoint(x = startDoc.x, y = startDoc.y, pressure = change.pressure)
                                )
                                currentDocPoints = pointsList.toList()
                                var wasPenButtonHeld = false

                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = event.changes.firstOrNull { it.id == change.id }
                                    if (ch != null && ch.pressed) {
                                        val docPt = screenToDocDp(ch.position)
                                        val isEraserButton =
                                            ch.type == PointerType.Eraser ||
                                            (ch.type == PointerType.Stylus &&
                                                (event.buttons.isPressed(0) || event.buttons.isSecondaryPressed))
                                        if (isEraserButton) {
                                            if (!wasPenButtonHeld) {
                                                pointsList.clear()
                                                currentDocPoints = emptyList()
                                            }
                                            eraserScreenPos = ch.position
                                            onEraseMoved(docPt, eraserRadiusPx / pxPerDp)
                                            wasPenButtonHeld = true
                                        } else if (wasPenButtonHeld) {
                                            pointsList.clear()
                                            pointsList.add(PenPoint(x = docPt.x, y = docPt.y, pressure = ch.pressure))
                                            currentDocPoints = pointsList.toList()
                                            eraserScreenPos = null
                                            wasPenButtonHeld = false
                                        } else {
                                            pointsList.add(PenPoint(x = docPt.x, y = docPt.y, pressure = ch.pressure))
                                            currentDocPoints = pointsList.toList()
                                        }
                                        ch.consume()
                                    }
                                } while (ch != null && ch.pressed)

                                eraserScreenPos = null
                                if (!wasPenButtonHeld && pointsList.size >= 2) {
                                    onStrokeComplete(pointsList)
                                }
                                currentDocPoints = emptyList()
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        val renderedStrokeWidth = baseStrokeWidth * zoomScale * density / 4f

        fun drawSmoothedStroke(points: List<PenPoint>, baseYDp: Float, extraOffsetDp: Offset, color: Color, width: Float) {
            val pointsCount = points.size
            if (pointsCount < 2) return

            val screenPoints = points.map { p ->
                docToScreenPx(p.x + extraOffsetDp.x, baseYDp + p.y + extraOffsetDp.y)
            }

            if (pointsCount == 2) {
                val avgPressure = (points[0].pressure + points[1].pressure) / 2f
                drawLine(
                    color = color,
                    start = screenPoints[0],
                    end = screenPoints[1],
                    strokeWidth = (width * avgPressure).coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )
            } else {
                val p0 = screenPoints[0]
                val p1 = screenPoints[1]
                val mid0 = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
                drawLine(
                    color = color,
                    start = p0,
                    end = mid0,
                    strokeWidth = (width * points[0].pressure).coerceAtLeast(1f),
                    cap = StrokeCap.Round
                )

                val segmentPath = Path()
                for (i in 1 until pointsCount - 1) {
                    val prev = screenPoints[i - 1]
                    val curr = screenPoints[i]
                    val next = screenPoints[i + 1]
                    val start = Offset((prev.x + curr.x) / 2f, (prev.y + curr.y) / 2f)
                    val end = Offset((curr.x + next.x) / 2f, (curr.y + next.y) / 2f)

                    segmentPath.reset()
                    segmentPath.moveTo(start.x, start.y)
                    segmentPath.quadraticTo(curr.x, curr.y, end.x, end.y)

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

                val plastMinus1 = screenPoints[pointsCount - 2]
                val plast = screenPoints[pointsCount - 1]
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

        // Render grouped strokes with viewport culling
        val groupedIds = HashSet<String>(strokes.size)
        for (group in groups) {
            val baseY = groupBaseYDp(group, anchors)
            val extra = if (group.id in selectedGroupIds) dragDeltaDp else Offset.Zero
            val bounds = groupDocumentBounds(group, strokeById, anchors)
            if (bounds != null) {
                val topLeft = docToScreenPx(bounds.left + extra.x, bounds.top + extra.y)
                val bottomRight = docToScreenPx(bounds.right + extra.x, bounds.bottom + extra.y)
                if (bottomRight.y < -20f || topLeft.y > size.height + 20f ||
                    bottomRight.x < -20f || topLeft.x > size.width + 20f
                ) {
                    groupedIds.addAll(group.strokeIds)
                    continue
                }
            }
            for (sid in group.strokeIds) {
                groupedIds.add(sid)
                val stroke = strokeById[sid] ?: continue
                val strokeWidthPx = (stroke.strokeWidth ?: baseStrokeWidth) * pxPerDp / 4f
                drawSmoothedStroke(stroke.points, baseY, extra, Color(stroke.color), strokeWidthPx)
            }
        }

        // Render any ungrouped strokes (e.g. legacy notes before first group/move)
        for (stroke in strokes) {
            if (stroke.id !in groupedIds) {
                val strokeWidthPx = (stroke.strokeWidth ?: baseStrokeWidth) * pxPerDp / 4f
                drawSmoothedStroke(stroke.points, 0f, Offset.Zero, Color(stroke.color), strokeWidthPx)
            }
        }

        // Render active live-stroke (points are in document dp)
        if (currentDocPoints.isNotEmpty()) {
            drawSmoothedStroke(currentDocPoints, 0f, Offset.Zero, Color(strokeColor), renderedStrokeWidth)
        }

        // Render lasso selection bounding box
        val selBounds = selectionBoundsDp
        if (selBounds != null) {
            val tl = docToScreenPx(selBounds.left + dragDeltaDp.x - 6f, selBounds.top + dragDeltaDp.y - 6f)
            val br = docToScreenPx(selBounds.right + dragDeltaDp.x + 6f, selBounds.bottom + dragDeltaDp.y + 6f)
            drawRect(
                color = Color(0xFF2563EB),
                topLeft = tl,
                size = Size((br.x - tl.x).coerceAtLeast(1f), (br.y - tl.y).coerceAtLeast(1f)),
                style = Stroke(
                    width = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                ),
            )
        }

        // Render active lasso loop
        if (lassoDocPoints.size >= 2) {
            val lassoPath = Path().apply {
                val first = docToScreenPx(lassoDocPoints[0].x, lassoDocPoints[0].y)
                moveTo(first.x, first.y)
                for (i in 1 until lassoDocPoints.size) {
                    val pt = docToScreenPx(lassoDocPoints[i].x, lassoDocPoints[i].y)
                    lineTo(pt.x, pt.y)
                }
            }
            drawPath(
                path = lassoPath,
                color = Color(0xFF2563EB),
                style = Stroke(
                    width = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                ),
            )
        }

        // Render eraser circle at viewport position
        val eraserPos = eraserScreenPos
        if (eraserPos != null) {
            drawCircle(
                color = Color(0x33FF5252),
                radius = eraserRadiusPx,
                center = eraserPos,
            )
            drawCircle(
                color = Color(0xFFFF5252),
                radius = eraserRadiusPx,
                center = eraserPos,
                style = Stroke(width = 2f),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Erasing & Lasso Hit-Testing
// ---------------------------------------------------------------------------

/**
 * Removes strokes whose points intersect the eraser circle at [docCenterDp] within [radiusDp],
 * and cleans up empty [StrokeGroup]s.
 */
private fun eraseStrokeAt(
    state: PenState,
    docCenterDp: Offset,
    radiusDp: Float,
    anchors: Map<String, LayoutAnchor>,
): PenState {
    val groupBaseByStrokeId = mutableMapOf<String, Float>()
    for (g in state.groups) {
        val baseY = groupBaseYDp(g, anchors)
        for (sid in g.strokeIds) {
            groupBaseByStrokeId[sid] = baseY
        }
    }

    val removedIds = mutableSetOf<String>()
    val remainingStrokes = state.strokes.filterNot { stroke ->
        val baseY = groupBaseByStrokeId[stroke.id] ?: 0f
        val hit = stroke.points.any { point ->
            (Offset(point.x, baseY + point.y) - docCenterDp).getDistance() <= radiusDp
        }
        if (hit) removedIds.add(stroke.id)
        hit
    }
    if (removedIds.isEmpty()) return state

    val remainingGroups = state.groups.mapNotNull { g ->
        val nextIds = g.strokeIds.filterNot { it in removedIds }
        if (nextIds.isEmpty()) null else g.copy(strokeIds = nextIds)
    }
    return state.copy(strokes = remainingStrokes, groups = remainingGroups)
}

internal fun findHitsInPolygon(
    polygon: List<Offset>,
    strokes: List<PenStroke>,
    groups: List<StrokeGroup>,
    anchors: Map<String, LayoutAnchor>,
): Set<String> {
    val groupByStrokeId = mutableMapOf<String, StrokeGroup>()
    for (g in groups) {
        for (sid in g.strokeIds) {
            groupByStrokeId[sid] = g
        }
    }

    val hits = mutableSetOf<String>()
    for (stroke in strokes) {
        val group = groupByStrokeId[stroke.id]
        val baseY = if (group != null) groupBaseYDp(group, anchors) else 0f
        val inside = stroke.points.any { p -> isPointInPolygon(Offset(p.x, baseY + p.y), polygon) }
        if (inside) {
            if (group != null) {
                hits.add(group.id)
            } else {
                hits.add("stroke:${stroke.id}")
            }
        }
    }
    return hits
}

internal fun isPointInPolygon(point: Offset, polygon: List<Offset>): Boolean {
    var inside = false
    var j = polygon.size - 1
    for (i in polygon.indices) {
        val pi = polygon[i]
        val pj = polygon[j]
        val intersects = ((pi.y > point.y) != (pj.y > point.y)) &&
            (point.x < (pj.x - pi.x) * (point.y - pi.y) / ((pj.y - pi.y).takeIf { it != 0f } ?: 1e-6f) + pi.x)
        if (intersects) inside = !inside
        j = i
    }
    return inside
}
