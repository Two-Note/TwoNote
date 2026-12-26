package org.twonote.plugins.editor

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.twonote.plugins.editor.models.LayerContext
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayoutAnchor
import org.twonote.api.models.LayerType

/**
 * Render order for layer types: BACKGROUND first, then MAIN, then OVERLAY.
 * Layers of the same type preserve their registration (list insertion) order.
 */
private val layerRenderOrder = listOf(LayerType.BACKGROUND, LayerType.MAIN, LayerType.OVERLAY)

/**
 * Multi-layer editor composable that renders [EditorSession.layers] in
 * strict type order (BACKGROUND → MAIN → OVERLAY).
 *
 * Each layer is rendered inside a [Box] with a stable `key("layer-${instance.pluginId}")`
 * for identity preservation across recompositions.
 *
 * Focus is routed to the layer whose [LayerInstance.pluginId] matches the
 * prefix (everything before the last `:`) of the session's [EditorSession.activeModeId].
 *
 * A [LayerContext] implementation is created per layer, backed by session state
 * and a per-layer [FocusRequester]. The context exposes [LayerContext.filePath]
 * directly from [EditorSession.filePath] for resource path resolution. The session
 * lifecycle is owned by [EditorManager]; this composable only cleans up transient
 * local state.
 *
 * @param session The editor session providing layers, active mode, and zombie data.
 */
@Composable
fun EditorComposable(
    session: EditorSession,
) {
    val translations = rememberPluginTranslations()
    val layers = session.layers
    val activeModeId by session.activeModeId.collectAsState()

    // Stable keys derived from current layer identities — only changes when
    // layers are added or removed, not on unrelated recompositions.
    val layerKeys = remember(layers.size) {
        layers.map { it.pluginId }.toList()
    }

    // FocusRequesters and LayerContexts keyed by pluginId, recreated only
    // when the layer set changes.
    val focusRequesters = remember(layerKeys) {
        layers.associate { it.pluginId to FocusRequester() }.toMutableMap()
    }

    val layerContexts = remember(layerKeys) {
        layers.associate { instance ->
            instance.pluginId to object : LayerContext {
                override val instanceId: String = session.sessionId
                override val filePath: String get() = session.filePath
                override val activeModeId: StateFlow<String> = session.activeModeId.asStateFlow()
                override val isReadOnly: StateFlow<Boolean> = MutableStateFlow(false)
                override val scrollOffset: StateFlow<Int> = session.scrollOffset.asStateFlow()
                override val panOffsetX: StateFlow<Float> = session.panOffsetX.asStateFlow()
                override val zoomScale: StateFlow<Float> = session.zoomScale.asStateFlow()
                override val viewportHeight: StateFlow<Int> = session.viewportHeight.asStateFlow()
                override val anchors: StateFlow<Map<String, LayoutAnchor>> = session.anchors.asStateFlow()
                override fun requestFocus() {
                    focusRequesters[instance.pluginId]?.requestFocus()
                }
                override fun dispatchModeChange(newMode: String) {
                    session.activeModeId.value = newMode
                }
                override fun updateScrollOffset(offset: Int) {
                    session.setScrollOffset(offset)
                }
                override fun updatePanAndZoom(panX: Float, zoom: Float) {
                    session.setPanAndZoom(panX, zoom)
                }
                override fun reportAnchors(anchors: Map<String, LayoutAnchor>) {
                    session.setLayerAnchors(instance.pluginId, anchors)
                }
                override fun queryLayerState(globalLayerId: String): String? {
                    return session.zombieLayerData[globalLayerId]
                }
                override fun reportContentHeight(height: Int) {
                    session.layerContentHeights[instance.pluginId] = height
                    session.contentHeight.value = session.layerContentHeights.values.maxOrNull() ?: 0
                }
            }
        }.toMutableMap()
    }

    // Determine which layer plugin owns the active mode.
    // The activeModeId convention is "$pluginId:$modeId" (e.g., "org.twonote.editor:markdown:edit").
    // Extract the pluginId as everything before the last ':'.
    val focusedPluginId = remember(activeModeId) {
        val lastColon = activeModeId.lastIndexOf(':')
        if (lastColon > 0) activeModeId.substring(0, lastColon) else null
    }

    // Route focus to the layer matching the active mode's parent pluginId.
    LaunchedEffect(focusedPluginId) {
        if (focusedPluginId != null) {
            focusRequesters[focusedPluginId]?.requestFocus()
        }
    }

    val density = LocalDensity.current.density
    val coroutineScope = rememberCoroutineScope()
    var flingJob by remember { mutableStateOf<Job?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown &&
                    (keyEvent.isCtrlPressed || keyEvent.isMetaPressed)
                ) {
                    val focalX = session.viewportWidth.value / 2f
                    val focalY = session.viewportHeight.value / 2f
                    when (keyEvent.key) {
                        Key.Equals, Key.Plus, Key.NumPadAdd -> {
                            session.zoomAroundPoint(
                                targetZoom = session.zoomScale.value * 1.15f,
                                focalXPx = focalX,
                                focalYPx = focalY,
                                density = density,
                            )
                            true
                        }
                        Key.Minus, Key.NumPadSubtract -> {
                            session.zoomAroundPoint(
                                targetZoom = session.zoomScale.value / 1.15f,
                                focalXPx = focalX,
                                focalYPx = focalY,
                                density = density,
                            )
                            true
                        }
                        Key.Zero, Key.NumPad0 -> {
                            session.zoomAroundPoint(
                                targetZoom = 1.0f,
                                focalXPx = focalX,
                                focalYPx = focalY,
                                density = density,
                            )
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { size ->
                    session.viewportWidth.value = size.width
                    session.viewportHeight.value = size.height
                }
                // 2-finger pinch-to-zoom + 2-finger pan (Intercepted before children)
                .pointerInput(density) {
                    awaitEachGesture {
                        var isMultiTouch = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val touchChanges = event.changes.filter {
                                it.pressed && it.type == PointerType.Touch
                            }
                            if (touchChanges.size >= 2) {
                                isMultiTouch = true
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                if (centroid.isSpecified) {
                                    session.zoomAroundPoint(
                                        targetZoom = session.zoomScale.value * zoomChange,
                                        focalXPx = centroid.x,
                                        focalYPx = centroid.y,
                                        density = density,
                                        panDeltaXPx = panChange.x,
                                        panDeltaYPx = panChange.y,
                                    )
                                }
                                event.changes.forEach { it.consume() }
                            } else if (isMultiTouch && touchChanges.isEmpty()) {
                                isMultiTouch = false
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                // Desktop mouse-wheel / trackpad scroll
                .pointerInput(density) {
                    awaitPointerEventScope {
                        var wheelRemainderY = 0f
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Scroll) {
                                val change = event.changes.firstOrNull() ?: continue
                                val delta = change.scrollDelta
                                val stepPx = 180f * density
                                if (delta.x != 0f) {
                                    val zoom = session.zoomScale.value
                                    session.setPanAndZoom(
                                        panX = session.panOffsetX.value + (delta.x * stepPx / (density * zoom)),
                                        zoom = zoom,
                                    )
                                }
                                if (delta.y != 0f) {
                                    val totalDy = wheelRemainderY + delta.y * stepPx
                                    val stepY = totalDy.roundToInt()
                                    wheelRemainderY = totalDy - stepY
                                    if (stepY != 0) {
                                        session.setScrollOffset(session.scrollOffset.value + stepY)
                                    }
                                }
                                change.consume()
                            }
                        }
                    }
                }
                // 1-finger unconsumed touch pan/scroll with inertial fling
                .pointerInput(density, session) {
                    val decay = exponentialDecay<Offset>(frictionMultiplier = 0.9f)
                    awaitEachGesture {
                        val velocityTracker = VelocityTracker()
                        var trackedPointerId: Long? = null
                        var didDrag = false
                        var hadMultiTouch = false
                        var scrollRemainderY = 0f

                        do {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val activeTouches = event.changes.filter {
                                it.pressed && it.type == PointerType.Touch
                            }
                            if (activeTouches.isNotEmpty()) {
                                flingJob?.cancel()
                            }
                            if (activeTouches.size >= 2) {
                                hadMultiTouch = true
                            }
                            val touchChanges = activeTouches.filter { !it.isConsumed }
                            if (touchChanges.size == 1 && !hadMultiTouch) {
                                val change = touchChanges[0]
                                if (trackedPointerId == null || trackedPointerId != change.id.value) {
                                    trackedPointerId = change.id.value
                                    velocityTracker.resetTracking()
                                }
                                velocityTracker.addPointerInputChange(change)
                                val dx = change.position.x - change.previousPosition.x
                                val dy = change.position.y - change.previousPosition.y
                                if (dx != 0f || dy != 0f) {
                                    didDrag = true
                                    val zoom = session.zoomScale.value
                                    session.setPanAndZoom(
                                        panX = session.panOffsetX.value - (dx / (density * zoom)),
                                        zoom = zoom,
                                    )
                                    val totalDy = scrollRemainderY + dy
                                    val stepY = totalDy.roundToInt()
                                    scrollRemainderY = totalDy - stepY
                                    if (stepY != 0) {
                                        session.setScrollOffset(session.scrollOffset.value - stepY)
                                    }
                                    change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (didDrag && !hadMultiTouch) {
                            val maxV = viewConfiguration.maximumFlingVelocity
                            val minV = viewConfiguration.minimumFlingVelocity
                            val rawV = velocityTracker.calculateVelocity()
                            val vx = rawV.x.coerceIn(-maxV, maxV)
                            val vy = rawV.y.coerceIn(-maxV, maxV)
                            if (hypot(vx, vy) > minV) {
                                flingJob = coroutineScope.launch {
                                    var lastValue = Offset.Zero
                                    var flingRemainderY = 0f
                                    AnimationState(
                                        typeConverter = Offset.VectorConverter,
                                        initialValue = Offset.Zero,
                                        initialVelocity = Offset(vx, vy),
                                    ).animateDecay(decay) {
                                        val delta = value - lastValue
                                        lastValue = value
                                        val zoom = session.zoomScale.value
                                        if (delta.x != 0f) {
                                            session.setPanAndZoom(
                                                panX = session.panOffsetX.value - (delta.x / (density * zoom)),
                                                zoom = zoom,
                                            )
                                        }
                                        val totalDy = flingRemainderY + delta.y
                                        val stepY = totalDy.roundToInt()
                                        flingRemainderY = totalDy - stepY
                                        if (stepY != 0) {
                                            session.setScrollOffset(session.scrollOffset.value - stepY)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
        ) {
            if (layers.isNotEmpty()) {
                // Render layers in strict type order: BACKGROUND → MAIN → OVERLAY.
                // Within each type, layers preserve their registration (insertion) order.
                // Each layer handles scroll offset internally via context.scrollOffset.
                layerRenderOrder.forEach { layerType ->
                    layers.filter { it.layerType == layerType }.forEach { instance ->
                        key("layer-${instance.pluginId}") {
                            Box(
                                modifier = Modifier.fillMaxSize().then(
                                    if (instance.pluginId == focusedPluginId) {
                                        Modifier.focusRequester(
                                            focusRequesters[instance.pluginId]!!
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                            ) {
                                instance.Render()
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = translations[I18nKeys.waitingForLayerPlugins],
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // Flush save immediately when leaving the editor composable (e.g. tab switch or navigation away)
    DisposableEffect(session) {
        onDispose {
            session.manualSave()
        }
    }

    // Clamp scroll offset when content/viewport height shrinks
    LaunchedEffect(session) {
        combine(session.contentHeight, session.viewportHeight) { contentH, viewportH ->
            contentH to viewportH
        }.collect { (contentH, viewportH) ->
            val margin = (viewportH * 0.1f).toInt().coerceAtLeast(1)
            val maxScroll = maxOf(0, contentH - margin)
            if (session.scrollOffset.value > maxScroll) {
                session.scrollOffset.value = maxScroll
            }
        }
    }
}
