package org.twonote.plugins.editor

import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import androidx.compose.runtime.snapshotFlow
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import org.twonote.plugins.editor.models.LayerInstance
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
    val contentHeight: MutableStateFlow<Int> = MutableStateFlow(0),
    val viewportHeight: MutableStateFlow<Int> = MutableStateFlow(0),
    val layerContentHeights: MutableMap<String, Int> = mutableMapOf(),
    private val editorManager: EditorManager? = null,
    private val kernel: org.twonote.api.TwoNoteKernel? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private var pendingSaveJob: Job? = null

    /** Reorder a layer from [fromIndex] to [toIndex] within the list. */
    /** Clamp and update the scroll offset within valid bounds. */
    fun setScrollOffset(offset: Int) {
        val margin = (viewportHeight.value * 0.1f).toInt().coerceAtLeast(1)
        val maxScroll = maxOf(0, contentHeight.value - margin)
        scrollOffset.value = offset.coerceIn(0, maxScroll)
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
