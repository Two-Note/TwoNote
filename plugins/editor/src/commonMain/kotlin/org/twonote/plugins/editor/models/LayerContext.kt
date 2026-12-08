package org.twonote.plugins.editor.models

import kotlinx.coroutines.flow.StateFlow

/**
 * Sandbox interface providing controlled access to editor services for a layer instance.
 *
 * Implemented by the editor framework and passed to [LayerInstance] at construction time.
 * Layer implementations interact with the editor exclusively through this interface.
 */
interface LayerContext {
    /** The unique identifier of this editor session instance. */
    val instanceId: String

    /**
     * Workspace-relative file path of the document being edited (e.g. `"notes/my-file.md"`).
     *
     * Used by layer implementations to resolve resource paths relative to the note's
     * parent directory within the workspace.
     */
    val filePath: String

    /** The currently active mode ID as a reactive [StateFlow]. */
    val activeModeId: StateFlow<String>

    /** Whether the document is currently read-only. */
    val isReadOnly: StateFlow<Boolean>

    /** Current scroll offset in pixels for coordinate synchronization across layers. */
    val scrollOffset: StateFlow<Int>

    /** Current horizontal pan offset in logical `dp` for 2D viewport navigation. */
    val panOffsetX: StateFlow<Float>

    /** Current viewport zoom scale (`1f` = 100%). */
    val zoomScale: StateFlow<Float>

    /** Current viewport height in pixels. Updated by the editor container. */
    val viewportHeight: StateFlow<Int>

    /** Merged spatial anchors published by `BACKGROUND` and `MAIN` layers. */
    val anchors: StateFlow<Map<String, LayoutAnchor>>

    /** Requests input focus for this layer. */
    fun requestFocus()

    /** Dispatches a mode change to the editor session. */
    fun dispatchModeChange(newMode: String)

    /** Updates the scroll offset (typically called by scrollable layers like markdown). */
    fun updateScrollOffset(offset: Int)

    /** Updates the horizontal pan (`dp`) and zoom scale. */
    fun updatePanAndZoom(panX: Float, zoom: Float)

    /**
     * Publishes this layer's spatial [anchors] (in logical `dp` document coordinates).
     * Merged across layers in [EditorSession].
     */
    fun reportAnchors(anchors: Map<String, LayoutAnchor>)

    /**
     * Reports this layer's content height in pixels.
     * The editor framework tracks the maximum across all layers for scroll bounds.
     */
    fun reportContentHeight(height: Int)

    /**
     * Queries the serialized state of another layer by its global layer ID.
     * Returns `null` if the layer is not found.
     */
    fun queryLayerState(globalLayerId: String): String?
}
