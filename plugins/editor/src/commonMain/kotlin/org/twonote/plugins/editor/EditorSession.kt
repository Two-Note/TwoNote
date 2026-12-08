package org.twonote.plugins.editor

import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import androidx.compose.runtime.snapshotFlow
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayoutAnchor
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import org.twonote.api.extensions.logE

/**
 * Per-editor-instance session, owning all layer instances and auto-save lifecycle.
 *
 * @param sessionId  Unique session identifier — uses [kotlin.uuid.Uuid.random].
 * @param filePath   Absolute path to the file being edited.
 * @param layers     Ordered list of [LayerInstance] for this session.
 * @param zombieLayerData  Preserved deserialized data for layers whose plugin
 *                         is missing at load time (see zombie data preservation).
 * @param activeModeId  Current active mode as a [MutableStateFlow]; layers observe
 *                      this via [LayerContext.activeModeId].
 * @param scope      CoroutineScope for auto-save and other session-internal jobs.
 *                   Cancelled when [close] is called.
 */
@OptIn(ExperimentalUuidApi::class)
class EditorSession(
    val sessionId: String = Uuid.random().toString(),
    var filePath: String,
    val layers: SnapshotStateList<LayerInstance<*>> = mutableStateListOf(),
    val zombieLayerData: MutableMap<String, String> = mutableMapOf(),
    val activeModeId: MutableStateFlow<String> = MutableStateFlow("org.twonote.markdown:markdown:edit"),
    val scrollOffset: MutableStateFlow<Int> = MutableStateFlow(0),
    val panOffsetX: MutableStateFlow<Float> = MutableStateFlow(0f),
    val zoomScale: MutableStateFlow<Float> = MutableStateFlow(1f),
    val contentHeight: MutableStateFlow<Int> = MutableStateFlow(0),
    val viewportWidth: MutableStateFlow<Int> = MutableStateFlow(0),
    val viewportHeight: MutableStateFlow<Int> = MutableStateFlow(0),
    val layerContentHeights: MutableMap<String, Int> = mutableMapOf(),
    val anchors: MutableStateFlow<Map<String, LayoutAnchor>> = MutableStateFlow(emptyMap()),
    private val layerAnchors: MutableMap<String, Map<String, LayoutAnchor>> = mutableMapOf(),
    private val editorManager: EditorManager? = null,
    private val kernel: org.twonote.api.TwoNoteKernel? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private var pendingSaveJob: Job? = null

    /** Clamp and update the scroll offset within valid bounds. */
    fun setScrollOffset(offset: Int) {
        val margin = (viewportHeight.value * 0.1f).toInt().coerceAtLeast(1)
        val maxScroll = maxOf(0, contentHeight.value - margin)
        scrollOffset.value = offset.coerceIn(0, maxScroll)
    }

    /** Clamp and update horizontal pan (`dp`) and zoom scale. */
    fun setPanAndZoom(panX: Float, zoom: Float) {
        zoomScale.value = zoom.coerceIn(0.4f, 3.0f)
        panOffsetX.value = panX.coerceIn(-200f, 3000f)
    }

    /**
     * Zooms to [targetZoom] (clamped to `0.4f..3.0f`) while keeping the document
     * point under screen coordinates ([focalXPx], [focalYPx]) stationary, and
     * optionally applying a screen-space pan ([panDeltaXPx], [panDeltaYPx]).
     */
    fun zoomAroundPoint(
        targetZoom: Float,
        focalXPx: Float,
        focalYPx: Float,
        density: Float,
        panDeltaXPx: Float = 0f,
        panDeltaYPx: Float = 0f,
    ) {
        val oldZoom = zoomScale.value
        val newZoom = targetZoom.coerceIn(0.4f, 3.0f)
        val safeDensity = density.coerceAtLeast(0.1f)
        val prevFocalX = focalXPx - panDeltaXPx
        val prevFocalY = focalYPx - panDeltaYPx
        val docX = panOffsetX.value + (prevFocalX / (safeDensity * oldZoom))
        val docYUnscaled = (prevFocalY + scrollOffset.value) / oldZoom
        val newPanX = docX - (focalXPx / (safeDensity * newZoom))
        val newScrollY = (docYUnscaled * newZoom - focalYPx).roundToInt()
        setPanAndZoom(panX = newPanX, zoom = newZoom)
        setScrollOffset(newScrollY)
    }

    /** Updates anchors for [layerKey] and merges all layer anchor maps into [anchors]. */
    fun setLayerAnchors(layerKey: String, newAnchors: Map<String, LayoutAnchor>) {
        if (newAnchors.isEmpty()) {
            layerAnchors.remove(layerKey)
        } else {
            layerAnchors[layerKey] = newAnchors
        }
        val merged = LinkedHashMap<String, LayoutAnchor>()
        layerAnchors.values.forEach { merged.putAll(it) }
        anchors.value = merged
    }

    fun moveLayer(fromIndex: Int, toIndex: Int) {
        val layer = layers.removeAt(fromIndex)
        layers.add(toIndex, layer)
    }

    /** Cancel auto-save scope and dispose all layers. */
    fun close() {
        scope.cancel()
        layers.forEach { instance ->
            runCatching { instance.onDispose() }
        }
    }

    /** Delegate to [EditorManager.saveDocument]; errors are caught and logged. */
    suspend fun performSave() {
        try {
            editorManager?.saveDocument(sessionId)
        } catch (e: Exception) {
            kernel?.logE("Auto-save failed for session $sessionId", e)
        }
    }

    /** Cancel pending auto-save and save immediately. */
    fun manualSave() {
        pendingSaveJob?.cancel()
        scope.launch { performSave() }
    }

    /** Set up reactive auto-save: debounce layer changes by 2s, then save. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun setupAutoSave() {
        scope.launch {
            snapshotFlow {
                layers.toList() to layers.map { it.state.hashCode() }
            }
                .debounce(2000.milliseconds)
                .collect {
                    pendingSaveJob?.cancel()
                    pendingSaveJob = scope.launch { performSave() }
                }
        }
    }
}
